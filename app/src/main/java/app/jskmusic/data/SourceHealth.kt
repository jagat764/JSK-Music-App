package app.jskmusic.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A one-tap check of every external source the app uses.
 *
 * "The new APIs don't work" is impossible to act on from a screenshot: the
 * difference between *this network blocks archive.org*, *that host is down* and
 * *the app is parsing the response wrong* is invisible from the UI. This runs a
 * real request against each source and reports the actual outcome — including
 * the exception message — so a problem can be named instead of guessed at.
 */
class SourceHealth(private val api: MusicApi) {

    data class Result(
        val name: String,
        val detail: String,
        val status: Status
    ) {
        enum class Status { OK, FAILED, TIMED_OUT }
    }

    suspend fun checkAll(): List<Result> = withContext(Dispatchers.IO) {
        coroutineScope {
            // Explicitly suspend: the probes are all network calls.
            val checks: List<Pair<String, suspend () -> Int>> = listOf(
                "Openverse" to { api.openverse.probe() },
                "Internet Archive" to { api.archive.probe() },
                "Audius" to { api.audius.probe() },
                "LRCLIB (lyrics)" to { api.lyrics.probe() }
            )
            checks.map { (name, block) ->
                async { runOne(name, block) }
            }.map { it.await() }
        }
    }

    private suspend fun runOne(name: String, block: suspend () -> Int): Result {
        val outcome = withTimeoutOrNull(TIMEOUT_MS) {
            runCatching { block() }
        }

        return when {
            outcome == null -> Result(
                name,
                "No answer within ${TIMEOUT_MS / 1000}s. Usually a network or DNS block.",
                Result.Status.TIMED_OUT
            )

            outcome.isSuccess -> {
                val count = outcome.getOrDefault(0)
                Result(name, "Reachable — $count item${if (count == 1) "" else "s"} returned", Result.Status.OK)
            }

            else -> {
                val error = outcome.exceptionOrNull()
                Log.w("SourceHealth", "$name failed", error)
                Result(
                    name,
                    describe(error),
                    Result.Status.FAILED
                )
            }
        }
    }

    /** Turns an exception into something a person can act on. */
    private fun describe(error: Throwable?): String {
        val message = error?.message.orEmpty()
        return when {
            error == null -> "Unknown failure"
            message.contains("401") || message.contains("403") ->
                "Rejected by the server (${message.take(60)})."
            message.contains("404") -> "Endpoint not found (404) — the API may have moved."
            message.contains("429") -> "Rate limited for now. Try again in a minute."
            error is java.net.UnknownHostException ->
                "Cannot resolve the host. Check the connection or a DNS filter."
            error is java.net.SocketTimeoutException ->
                "Timed out. The source is slow or blocked on this network."
            error is javax.net.ssl.SSLException ->
                "TLS handshake failed — a proxy or filter is intercepting traffic."
            message.isNotBlank() -> message.take(120)
            else -> error::class.java.simpleName
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
