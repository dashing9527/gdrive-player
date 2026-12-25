package com.jackma.driveplayer.data.playback

import com.jackma.driveplayer.data.model.DriveFile

/**
 * Natural chapter-aware sorting for audiobook / novel episodes.
 * Handles patterns like:
 * - "第12章 决战.mp3" vs "第2章 初遇.mp3"
 * - "第十二章.mp3" vs "第二章.mp3"
 * - "ch051.mp3", "EP12.m4a", "001_序章.mp3"
 */
object ChapterUtils {
    private val TOKEN_REGEX = Regex("(\\d+|[零一二两三四五六七八九十百千万]+|\\D+)")
    private val CHAPTER_HINT_REGEX = Regex("(第\\s*[\\d零一二两三四五六七八九十百千万]+\\s*[章集回节话部卷]|(?:ch|ep|chapter|episode)[\\s._-]*\\d+)", RegexOption.IGNORE_CASE)

    fun sortNaturally(files: List<DriveFile>): List<DriveFile> {
        return files.sortedWith { a, b ->
            if (a.isFolder != b.isFolder) {
                return@sortedWith if (a.isFolder) -1 else 1
            }
            naturalCompare(a.name, b.name)
        }
    }

    fun naturalCompare(a: String, b: String): Int {
        val tokensA = tokenize(a.lowercase())
        val tokensB = tokenize(b.lowercase())
        val len = minOf(tokensA.size, tokensB.size)
        for (i in 0 until len) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val na = parseNumberToken(ta)
            val nb = parseNumberToken(tb)
            val cmp = if (na != null && nb != null) {
                na.compareTo(nb)
            } else {
                ta.compareTo(tb)
            }
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
    }

    fun extractChapterHint(name: String): String {
        val stem = name.substringBeforeLast('.', name)
        return CHAPTER_HINT_REGEX.find(stem)?.value?.trim() ?: stem
    }

    private fun tokenize(input: String): List<String> {
        return TOKEN_REGEX.findAll(input).map { it.value }.toList()
    }

    private fun parseNumberToken(token: String): Long? {
        token.toLongOrNull()?.let { return it }
        return parseChineseNumeral(token)
    }

    private fun parseChineseNumeral(raw: String): Long? {
        if (raw.isEmpty()) return null
        val digits = mapOf(
            '零' to 0L, '一' to 1L, '二' to 2L, '两' to 2L, '三' to 3L,
            '四' to 4L, '五' to 5L, '六' to 6L, '七' to 7L, '八' to 8L, '九' to 9L
        )
        val units = mapOf('十' to 10L, '百' to 100L, '千' to 1000L, '万' to 10000L)
        if (raw.any { it !in digits && it !in units }) return null

        var total = 0L
        var section = 0L
        var number = 0L
        for (ch in raw) {
            val d = digits[ch]
            if (d != null) {
                number = d
            } else {
                val u = units[ch] ?: return null
                if (u == 10000L) {
                    section = (section + number) * u
                    total += section
                    section = 0L
                    number = 0L
                } else {
                    if (number == 0L && u == 10L) {
                        number = 1L
                    }
                    section += number * u
                    number = 0L
                }
            }
        }
        return total + section + number
    }
}
