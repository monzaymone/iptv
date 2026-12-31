package com.streambox.tv.data.parser

import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.GZIPInputStream

data class XmltvChannel(val id: String, val displayNames: List<String>, val icon: String?)

data class XmltvProgram(
    val channelId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val description: String?,
)

/**
 * Low-memory streaming XMLTV parser built on XmlPullParser. The caller supplies the parser
 * instance (android.util.Xml on device, kXML in JVM unit tests).
 */
class XmltvParser(private val parser: XmlPullParser) {

    /**
     * @param onChannel called for each `<channel>` (XMLTV lists them before programmes).
     * @param accept decides, per channel id, whether its programmes are wanted.
     * @param onProgram called for each accepted programme overlapping [from, to).
     */
    fun parse(
        input: InputStream,
        from: Long,
        to: Long,
        onChannel: (XmltvChannel) -> Unit,
        accept: (String) -> Boolean,
        onProgram: (XmltvProgram) -> Unit,
    ) {
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(maybeGunzip(input), null)

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> readChannel()?.let(onChannel)
                    "programme" -> {
                        val channel = parser.getAttributeValue(null, "channel")
                        val start = parseTime(parser.getAttributeValue(null, "start"))
                        val stop = parseTime(parser.getAttributeValue(null, "stop"))
                        if (channel != null && start != null && accept(channel)) {
                            val end = stop ?: (start + 60 * 60 * 1000)
                            if (end > from && start < to) {
                                readProgramme(channel, start, end)?.let(onProgram)
                            } else {
                                skip()
                            }
                        } else {
                            skip()
                        }
                    }
                }
            }
            event = parser.next()
        }
    }

    private fun readChannel(): XmltvChannel? {
        val id = parser.getAttributeValue(null, "id") ?: run { skip(); return null }
        val names = mutableListOf<String>()
        var icon: String? = null
        val depth = parser.depth
        while (true) {
            val e = parser.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && parser.depth == depth) break
            if (e == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "display-name" -> readText().takeIf { it.isNotBlank() }?.let { names += it.trim() }
                    "icon" -> icon = parser.getAttributeValue(null, "src")
                }
            }
        }
        return XmltvChannel(id, names, icon)
    }

    private fun readProgramme(channel: String, start: Long, stop: Long): XmltvProgram? {
        var title: String? = null
        var desc: String? = null
        val depth = parser.depth
        while (true) {
            val e = parser.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && parser.depth == depth) break
            if (e == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "title" -> if (title == null) title = readText().trim()
                    "desc" -> if (desc == null) desc = readText().trim()
                }
            }
        }
        return XmltvProgram(channel, start, stop, title?.takeIf { it.isNotEmpty() } ?: "No title", desc?.takeIf { it.isNotEmpty() })
    }

    /** Reads text content of the current element and leaves the parser on its END_TAG. */
    private fun readText(): String {
        val sb = StringBuilder()
        val depth = parser.depth
        while (true) {
            val e = parser.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.TEXT || e == XmlPullParser.CDSECT || e == XmlPullParser.ENTITY_REF) sb.append(parser.text ?: "")
            if (e == XmlPullParser.END_TAG && parser.depth == depth) break
        }
        return sb.toString()
    }

    private fun skip() {
        if (parser.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    companion object {
        /** Transparently decompresses gzip (.xml.gz) EPG files by sniffing the magic bytes. */
        fun maybeGunzip(input: InputStream): InputStream {
            val buffered = if (input.markSupported()) input else BufferedInputStream(input, 64 * 1024)
            buffered.mark(2)
            val b1 = buffered.read()
            val b2 = buffered.read()
            buffered.reset()
            return if (b1 == 0x1f && b2 == 0x8b) BufferedInputStream(GZIPInputStream(buffered, 64 * 1024), 64 * 1024) else buffered
        }

        /** Parses XMLTV times like `20241230120000 +0100` (offset optional, defaults to UTC). */
        fun parseTime(value: String?): Long? {
            if (value == null) return null
            val s = value.trim()
            if (s.length < 12) return null
            return try {
                val year = s.substring(0, 4).toInt()
                val month = s.substring(4, 6).toInt()
                val day = s.substring(6, 8).toInt()
                val hour = s.substring(8, 10).toInt()
                val minute = s.substring(10, 12).toInt()
                val second = if (s.length >= 14 && s[12].isDigit()) s.substring(12, 14).toInt() else 0
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                cal.clear()
                cal.set(year, month - 1, day, hour, minute, second)
                var millis = cal.timeInMillis
                val tz = s.substring(if (s.length >= 14 && s[12].isDigit()) 14 else 12).trim()
                if (tz.length >= 5 && (tz[0] == '+' || tz[0] == '-')) {
                    val sign = if (tz[0] == '-') -1 else 1
                    val offH = tz.substring(1, 3).toInt()
                    val offM = tz.substring(3, 5).toInt()
                    millis -= sign * (offH * 3_600_000L + offM * 60_000L)
                }
                millis
            } catch (e: Exception) {
                null
            }
        }
    }
}
