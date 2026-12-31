package com.streambox.tv.data.repo

/** 64-bit FNV-1a hash rendered as hex; used to build stable keys for M3U entries across refreshes. */
object StableHash {
    fun of(text: String): String {
        var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return java.lang.Long.toHexString(hash)
    }
}

object NameNormalizer {
    private val bracketed = Regex("""[\[(].*?[])]""")
    private val qualitySuffix = Regex("""\b(fhd|uhd|hd|sd|4k|hevc|h265|1080p|720p)\b""")
    private val nonAlnum = Regex("""[^\p{L}\p{N}]+""")

    fun normalize(name: String): String =
        name.lowercase()
            .replace(bracketed, " ")
            .replace(qualitySuffix, " ")
            .replace(nonAlnum, "")
}
