package com.astral.ocr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KoreanSpacingPostProcessorTest {

    @Test
    fun testContainsHangul() {
        assertTrue(KoreanSpacingPostProcessor.containsHangul("안녕하세요"))
        assertTrue(KoreanSpacingPostProcessor.containsHangul("Hello 안녕"))
        assertFalse(KoreanSpacingPostProcessor.containsHangul("Hello world! 123"))
        assertFalse(KoreanSpacingPostProcessor.containsHangul("こんにちは"))
    }

    @Test
    fun testPreservesLegendPrefixesAndSkipsNonKoreanLines() {
        val calledWith = mutableListOf<String>()
        val processor = KoreanSpacingPostProcessor(
            context = null,
            customSpacer = { text ->
                calledWith.add(text)
                text.replace("안녕하세요반갑습니다", "안녕하세요 반갑습니다")
                    .replace("오늘날씨가좋네요", "오늘 날씨가 좋네요")
            }
        )

        val input = listOf(
            "() : 안녕하세요반갑습니다",
            "[] : Hello world",
            "- 오늘날씨가좋네요",
            "1. 안녕하세요반갑습니다",
            "// : *swoosh*"
        ).joinToString("\n")

        val output = processor.correctSpacing(input, listOf("()", "[]", "//", "''"))

        val expected = listOf(
            "() : 안녕하세요 반갑습니다",
            "[] : Hello world",
            "- 오늘 날씨가 좋네요",
            "1. 안녕하세요 반갑습니다",
            "// : *swoosh*"
        ).joinToString("\n")

        assertEquals(expected, output)
        assertEquals(listOf("안녕하세요반갑습니다", "오늘날씨가좋네요", "안녕하세요반갑습니다"), calledWith)
    }

    @Test
    fun testFallsBackGracefullyOnSpacerError() {
        val processor = KoreanSpacingPostProcessor(
            context = null,
            customSpacer = { throw RuntimeException("Native library unavailable") }
        )

        val input = "() : 안녕하세요반갑습니다"
        val output = processor.correctSpacing(input, listOf("()"))
        assertEquals(input, output)
    }
}
