package com.openage.android.engine.assets

import java.io.File

/**
 * Pure Kotlin parser for AoE2:DE `key-value-strings-utf8.txt` localization tables.
 * Loads PT-BR (`resources/br/strings/key-value/key-value-strings-utf8.txt`) with EN fallback.
 */
class LocalizationStore {
    private val stringsById = HashMap<Int, String>(4096)

    val loadedCount: Int
        get() = stringsById.size

    fun clear() {
        stringsById.clear()
    }

    fun loadFromAssetsRoot(assetsRootDir: File): Int {
        stringsById.clear()
        val enFile = File(assetsRootDir, "resources/en/strings/key-value/key-value-strings-utf8.txt")
        if (enFile.isFile) {
            parseText(enFile.readText(Charsets.UTF_8))
        }
        val brFile = File(assetsRootDir, "resources/br/strings/key-value/key-value-strings-utf8.txt")
        if (brFile.isFile) {
            parseText(brFile.readText(Charsets.UTF_8))
        }
        return stringsById.size
    }

    fun parseText(content: String): Int {
        var added = 0
        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("//")) return@forEach
            val firstQuote = line.indexOf('"')
            if (firstQuote <= 0) return@forEach
            val idStr = line.substring(0, firstQuote).trim()
            val id = idStr.toIntOrNull() ?: return@forEach
            val lastQuote = line.lastIndexOf('"')
            if (lastQuote <= firstQuote) return@forEach
            val value = line.substring(firstQuote + 1, lastQuote)
                .replace("\\n", "\n")
                .replace("\\\"", "\"")
            stringsById[id] = value
            added++
        }
        return added
    }

    fun get(id: Int, fallback: String): String = stringsById[id] ?: fallback

    fun getOrNull(id: Int): String? = stringsById[id]
}
