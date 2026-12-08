package app.jskmusic.data

/**
 * Keeps the catalogue Indian.
 *
 * The upstream service also returns English and other international tracks, and
 * several shelves were literally built from English queries. Asking for "hindi
 * songs" is not enough on its own, because the ranking still mixes in whatever
 * else is popular, so results are filtered as well.
 *
 * The rule is deliberately generous: anything **from** an Indian film, album or
 * artist stays, whatever language it is in. Indian classical and devotional
 * recordings exist in several languages, and a Tamil song is obviously Indian
 * music. Only material that is clearly foreign is dropped.
 */
object IndianOnly {

    /** Languages the app treats as Indian. */
    val LANGUAGES = listOf("Hindi", "Punjabi", "Tamil", "Telugu", "Bhojpuri", "Kannada", "Malayalam")

    /** Language tags the upstream API uses for Indian material, lowercased. */
    private val INDIAN_TAGS = setOf(
        "hindi", "punjabi", "tamil", "telugu", "bhojpuri", "kannada", "malayalam",
        "marathi", "gujarati", "bengali", "assamese", "urdu", "odia", "oriya",
        "konkani", "kashmiri", "sindhi", "sanskrit", "rajasthani", "haryanvi",
        "chhattisgarhi", "tulu", "dogri", "maithili", "garhwali", "kumaoni"
    )

    /** Language tags that mean "not Indian". */
    private val FOREIGN_TAGS = setOf(
        "english", "spanish", "french", "german", "korean", "japanese", "chinese",
        "portuguese", "italian", "russian", "arabic", "turkish", "thai",
        "indonesian", "vietnamese", "dutch", "polish", "swedish", "greek",
        "hebrew", "persian", "ukrainian", "romanian", "hungarian", "czech",
        "filipino", "tagalog", "malay", "swahili", "afrikaans", "latin"
    )

    /**
     * Names that only appear on genuinely Indian material: film industries,
     * labels and composers. Used when a track has no language tag at all, which
     * is common for older film songs.
     */
    private val INDIAN_MARKERS = listOf(
        "bollywood", "tollywood", "kollywood", "sandalwood", "mollywood",
        "bhojpuri", "bhangra", "desi", "filmi", "indian", "india",
        "t-series", "tseries", "zee music", "saregama", "tips official", "yrf",
        "a. r. rahman", "ar rahman", "arijit singh", "shreya ghoshal",
        "diljit dosanjh", "pritam", "anirudh", "atif aslam", "sonu nigam",
        "neha kakkar", "karan aujla", "badshah", "guru randhawa",
        "vishal mishra", "sachet", "parampara", "jubin", "darshan raval",
        "armaan malik", "lata mangeshkar", "kishore kumar", "mohammed rafi",
        "asha bhosle", "kumar sanu", "udit narayan", "alka yagnik",
        "ilayaraja", "ilaiyaraaja", "keeravani", "devi sri prasad",
        "thaman", "gv prakash", "harris jayaraj", "vidya vox"
    )

    /** True when the track belongs in an Indian-only catalogue. */
    fun keeps(track: Track): Boolean = keeps(track.language, track.artists, track.album)

    fun keeps(language: String?, artists: String?, album: String?, title: String? = null): Boolean {
        val tag = language?.trim()?.lowercase().orEmpty()
        if (tag in INDIAN_TAGS) return true
        if (tag.isNotEmpty() && tag in FOREIGN_TAGS) {
            // Explicitly foreign... but an Indian film song can still be tagged
            // "English" if it is an English-language Indian track. Only trust
            // the tag when nothing else looks Indian.
            return looksIndian(artists, album, title)
        }
        // No usable tag: fall back to the credit line.
        return looksIndian(artists, album, title)
    }

    /**
     * Filtering a list. Kept as a helper so every entry point (home, search,
     * category, radio) applies exactly the same rule.
     */
    fun filter(tracks: List<Track>): List<Track> = tracks.filter { keeps(it) }

    /** Same normalisation as the haystack, so "T-Series" matches "t series". */
    private fun String.normalised(): String = lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun looksIndian(vararg fields: String?): Boolean {
        // Drop punctuation before matching: "A.R. Rahman" must still hit the
        // "ar rahman" marker, and credits arrive with every punctuation style.
        val haystack = fields.filterNotNull().joinToString(" ")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (haystack.isBlank()) return false
        return INDIAN_MARKERS.any { haystack.contains(it.normalised()) }
    }
}
