package com.astral.ocr.data

import android.content.Context
import kr.pe.bab2min.Kiwi
import kr.pe.bab2min.KiwiBuilder

class KoreanSpacingPostProcessor(
    private val context: Context? = null,
    private val customSpacer: ((String) -> String)? = null
) {
    @Volatile
    private var kiwiInstance: Kiwi? = null

    @Volatile
    private var initFailed: Boolean = false

    private val lock = Any()

    fun correctSpacing(text: String, legendPrefixes: List<String> = emptyList()): String {
        if (text.isBlank()) return text
        val spacer = customSpacer ?: { segment ->
            val kiwi = getOrInitKiwi()
            if (kiwi != null) {
                kiwi.space(segment, false)
            } else {
                segment
            }
        }
        return correctMultilineKoreanSpacing(text, legendPrefixes, spacer)
    }

    private fun getOrInitKiwi(): Kiwi? {
        kiwiInstance?.let { return it }
        if (initFailed) return null
        val appContext = context?.applicationContext ?: return null

        synchronized(lock) {
            kiwiInstance?.let { return it }
            if (initFailed) return null
            return try {
                val streamProvider = KiwiBuilder.StreamProvider { filename ->
                    try {
                        appContext.assets.open("$MODEL_ASSET_DIR/$filename")
                    } catch (_: Exception) {
                        null
                    }
                }
                val builder = KiwiBuilder(streamProvider)
                try {
                    builder.build().also { kiwiInstance = it }
                } finally {
                    try {
                        builder.close()
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
                initFailed = true
                null
            }
        }
    }

    fun close() {
        synchronized(lock) {
            try {
                kiwiInstance?.close()
            } catch (_: Throwable) {
            } finally {
                kiwiInstance = null
            }
        }
    }

    companion object {
        private const val MODEL_ASSET_DIR = "kiwi_model"
        private val NUMBERED_PREFIX_REGEX = Regex("^(\\d+\\.\\s+)(.*)$")

        internal fun containsHangul(text: String): Boolean {
            return text.any { ch ->
                ch in '\uAC00'..'\uD7A3' || ch in '\u1100'..'\u11FF' || ch in '\u3130'..'\u318F'
            }
        }

        internal fun correctMultilineKoreanSpacing(
            text: String,
            legendPrefixes: List<String>,
            spacer: (String) -> String
        ): String {
            if (text.isBlank()) return text
            val validPrefixes = legendPrefixes.filter { it.isNotBlank() }

            return text.split('\n').joinToString(separator = "\n") { line ->
                if (line.isBlank()) return@joinToString line
                val (leading, content) = splitLeadingPrefix(line, validPrefixes)
                if (content.isBlank() || !containsHangul(content)) {
                    line
                } else {
                    val corrected = try {
                        spacer(content).trim()
                    } catch (_: Throwable) {
                        content
                    }
                    if (corrected.isBlank()) line else leading + corrected
                }
            }
        }

        private fun splitLeadingPrefix(line: String, prefixes: List<String>): Pair<String, String> {
            for (prefix in prefixes) {
                val withSpacedColon = "$prefix : "
                if (line.startsWith(withSpacedColon)) {
                    return withSpacedColon to line.removePrefix(withSpacedColon)
                }
                val withColon = "$prefix:"
                if (line.startsWith(withColon)) {
                    val rest = line.removePrefix(withColon)
                    val trimmedRest = rest.trimStart()
                    val spaces = rest.substring(0, rest.length - trimmedRest.length)
                    return "$withColon$spaces" to trimmedRest
                }
            }
            if (line.startsWith("- ")) {
                return "- " to line.removePrefix("- ")
            }
            val numberedMatch = NUMBERED_PREFIX_REGEX.matchEntire(line)
            if (numberedMatch != null) {
                return numberedMatch.groupValues[1] to numberedMatch.groupValues[2]
            }
            return "" to line
        }
    }
}
