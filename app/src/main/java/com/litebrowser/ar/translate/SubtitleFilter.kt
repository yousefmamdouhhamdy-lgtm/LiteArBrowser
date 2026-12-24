package com.litebrowser.ar.translate

/**
 * Cleans raw video caption cues before translation:
 * - Strips HTML tags and extra whitespace
 * - Removes sound descriptions like [Music], (applause), ♪
 * - Rejects empty/numeric/punctuation-only noise
 * - Skips captions that are already predominantly Arabic
 */
object SubtitleFilter {

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val BRACKET_NOISE_REGEX = Regex("\\[[^\\]]{1,32}\\]|\\((?:music|applause|laughter|sighs?|cheering|inaudible|silence)[^)]*\\)", RegexOption.IGNORE_CASE)
    private val MUSIC_NOTE_REGEX = Regex("[♪♫♬🎵🎶]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val HAS_LETTER_REGEX = Regex("[A-Za-z]")

    fun cleanForTranslation(raw: String?): String? {
        if (raw.isNullOrBlank()) return null

        val stripped = raw
            .replace(HTML_TAG_REGEX, " ")
            .replace(BRACKET_NOISE_REGEX, " ")
            .replace(MUSIC_NOTE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        if (stripped.length < 2 || stripped.length > 320) return null
        if (isPredominantlyArabic(stripped)) return null
        if (!HAS_LETTER_REGEX.containsMatchIn(stripped)) return null

        return stripped
    }

    fun isPredominantlyArabic(text: String): Boolean {
        var arabicCount = 0
        var latinCount = 0
        for (ch in text) {
            when {
                ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' -> arabicCount++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
            }
        }
        return arabicCount > 0 && arabicCount >= latinCount
    }
}
