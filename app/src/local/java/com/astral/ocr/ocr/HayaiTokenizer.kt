package com.astral.ocr.ocr

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Byte-level BPE decoder for Hayai OCR (hayai-ocr-tokenizer.json).
 */
class HayaiTokenizer private constructor(
    private val idToToken: Map<Int, String>,
    private val specialTokenIds: Set<Int>
) {
    companion object {
        const val BOS_TOKEN_ID = 16001
        const val EOS_TOKEN_ID = 16002
        private val DEFAULT_SPECIAL_IDS = setOf(0, 1, 2, 3, 16000, 16001, 16002, 16003)

        private val unicodeToByte: Map<Char, Byte> by lazy { buildUnicodeToByteMap() }

        private fun buildUnicodeToByteMap(): Map<Char, Byte> {
            val bs = mutableListOf<Int>()
            for (i in '!'.code..'~'.code) bs.add(i)
            for (i in 0xA1..0xAC) bs.add(i)
            for (i in 0xAE..0xFF) bs.add(i)

            val cs = bs.toMutableList()
            var n = 0
            for (b in 0..255) {
                if (!bs.contains(b)) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }

            val map = HashMap<Char, Byte>(256)
            for (i in bs.indices) {
                map[cs[i].toChar()] = bs[i].toByte()
            }
            return map
        }

        fun load(file: File): HayaiTokenizer {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val idToToken = HashMap<Int, String>(16384)
            val specialIds = HashSet<Int>(DEFAULT_SPECIAL_IDS)

            val modelObj = root.optJSONObject("model")
            val vocabObj = modelObj?.optJSONObject("vocab")
            if (vocabObj != null) {
                val keys = vocabObj.keys()
                while (keys.hasNext()) {
                    val token = keys.next()
                    val id = vocabObj.getInt(token)
                    idToToken[id] = token
                }
            }

            val addedTokens = root.optJSONArray("added_tokens")
            if (addedTokens != null) {
                for (i in 0 until addedTokens.length()) {
                    val obj = addedTokens.getJSONObject(i)
                    val id = obj.getInt("id")
                    val content = obj.getString("content")
                    idToToken[id] = content
                    if (obj.optBoolean("special", false)) {
                        specialIds.add(id)
                    }
                }
            }

            return HayaiTokenizer(idToToken, specialIds)
        }
    }

    fun isEos(tokenId: Int): Boolean {
        return tokenId == EOS_TOKEN_ID || tokenId == 3
    }

    fun decode(tokenIds: List<Int>): String {
        if (tokenIds.isEmpty()) return ""
        val out = ByteArrayOutputStream()
        for (id in tokenIds) {
            if (specialTokenIds.contains(id)) continue
            val token = idToToken[id] ?: continue
            for (ch in token) {
                val b = unicodeToByte[ch]
                if (b != null) {
                    out.write(b.toInt() and 0xFF)
                } else {
                    out.write(ch.toString().toByteArray(Charsets.UTF_8))
                }
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
