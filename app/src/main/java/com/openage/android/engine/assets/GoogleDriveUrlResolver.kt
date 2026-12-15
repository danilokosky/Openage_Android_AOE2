package com.openage.android.engine.assets

import java.net.URLEncoder

/**
 * Pure Kotlin URL resolver for Google Drive large-file downloads.
 * Converts Drive share links into direct usercontent download endpoints and extracts
 * virus-scan confirmation forms if Google Drive returns an interstitial HTML page.
 */
object GoogleDriveUrlResolver {

    private val FILE_D_REGEX = Regex("""drive\.google\.com/file/d/([a-zA-Z0-9_-]+)""")
    private val QUERY_ID_REGEX = Regex("""[?&]id=([a-zA-Z0-9_-]+)""")
    private val FORM_ACTION_REGEX = Regex("""<form[^>]*action="([^"]+)"[^>]*>""", RegexOption.IGNORE_CASE)
    private val INPUT_TAG_REGEX = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR_NAME_REGEX = Regex("""name="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val ATTR_VALUE_REGEX = Regex("""value="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val CONFIRM_HREF_REGEX = Regex("""href="(/uc\?export=download[^"]+)"""", RegexOption.IGNORE_CASE)

    fun extractDriveFileId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        FILE_D_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (trimmed.contains("drive.google.com") || trimmed.contains("drive.usercontent.google.com")) {
            QUERY_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }

    fun toDirectDownloadUrl(rawUrl: String): String {
        val id = extractDriveFileId(rawUrl) ?: return rawUrl.trim()
        return "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t"
    }

    /**
     * Parses a Google Drive virus-scan warning HTML page and builds the confirmed download URL.
     */
    fun extractConfirmedUrlFromHtml(html: String, fallbackFileId: String? = null): String? {
        val actionMatch = FORM_ACTION_REGEX.find(html)
        if (actionMatch != null) {
            val rawAction = actionMatch.groupValues[1].replace("&amp;", "&")
            val params = LinkedHashMap<String, String>()
            for (inputMatch in INPUT_TAG_REGEX.findAll(html)) {
                val tag = inputMatch.value
                val name = ATTR_NAME_REGEX.find(tag)?.groupValues?.getOrNull(1) ?: continue
                val value = ATTR_VALUE_REGEX.find(tag)?.groupValues?.getOrNull(1) ?: ""
                params[name] = value
            }
            if (params.isNotEmpty()) {
                val query = params.entries.joinToString("&") { (k, v) ->
                    "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
                }
                val separator = if (rawAction.contains("?")) "&" else "?"
                return "$rawAction$separator$query"
            }
        }

        val hrefMatch = CONFIRM_HREF_REGEX.find(html)
        if (hrefMatch != null) {
            val rel = hrefMatch.groupValues[1].replace("&amp;", "&")
            return "https://drive.google.com$rel"
        }

        if (!fallbackFileId.isNullOrBlank()) {
            return "https://drive.usercontent.google.com/download?id=$fallbackFileId&export=download&confirm=t"
        }
        return null
    }
}
