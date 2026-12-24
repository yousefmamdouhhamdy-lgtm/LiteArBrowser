package com.litebrowser.ar.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Bookmark(val title: String, val url: String)

class BrowserPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("lite_ar_browser_prefs", Context.MODE_PRIVATE)

    var dataSaverEnabled: Boolean
        get() = prefs.getBoolean(KEY_DATA_SAVER, true)
        set(value) = prefs.edit().putBoolean(KEY_DATA_SAVER, value).apply()

    var blockImages: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_IMAGES, false)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_IMAGES, value).apply()

    var blockAutoplay: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_AUTOPLAY, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_AUTOPLAY, value).apply()

    var subtitlesEnabled: Boolean
        get() = prefs.getBoolean(KEY_SUBTITLES_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SUBTITLES_ENABLED, value).apply()

    var showOriginalEnglish: Boolean
        get() = prefs.getBoolean(KEY_SHOW_ENGLISH, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_ENGLISH, value).apply()

    var subtitleFontSizeSp: Float
        get() = prefs.getFloat(KEY_FONT_SIZE, 16f)
        set(value) = prefs.edit().putFloat(KEY_FONT_SIZE, value.coerceIn(12f, 28f)).apply()

    fun getBookmarks(): List<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return DEFAULT_BOOKMARKS
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.optString("url")
                    if (url.isNotBlank()) {
                        add(Bookmark(obj.optString("title", url), url))
                    }
                }
            }
        } catch (_: Exception) {
            DEFAULT_BOOKMARKS
        }
    }

    fun addBookmark(title: String, url: String) {
        val current = getBookmarks().toMutableList()
        if (current.any { it.url == url }) return
        current.add(0, Bookmark(title.ifBlank { url }, url))
        saveBookmarks(current)
    }

    fun removeBookmark(url: String) {
        saveBookmarks(getBookmarks().filterNot { it.url == url })
    }

    private fun saveBookmarks(items: List<Bookmark>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("title", it.title).put("url", it.url))
        }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_DATA_SAVER = "data_saver_enabled"
        private const val KEY_BLOCK_IMAGES = "block_images"
        private const val KEY_BLOCK_AUTOPLAY = "block_autoplay"
        private const val KEY_SUBTITLES_ENABLED = "subtitles_enabled"
        private const val KEY_SHOW_ENGLISH = "show_original_english"
        private const val KEY_FONT_SIZE = "subtitle_font_size_sp"
        private const val KEY_BOOKMARKS = "bookmarks_json"

        val DEFAULT_BOOKMARKS = listOf(
            Bookmark("YouTube", "https://m.youtube.com"),
            Bookmark("TED Talks", "https://www.ted.com/talks"),
            Bookmark("Khan Academy", "https://www.khanacademy.org"),
            Bookmark("BBC Video", "https://www.bbc.com/news/video_and_audio/headlines"),
            Bookmark("Vimeo", "https://vimeo.com/watch"),
            Bookmark("Wikipedia", "https://en.m.wikipedia.org")
        )
    }
}
