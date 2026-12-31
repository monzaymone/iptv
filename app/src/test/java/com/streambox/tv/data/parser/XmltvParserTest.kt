package com.streambox.tv.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class XmltvParserTest {

    private val xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="BBC1.uk">
            <display-name>BBC One</display-name>
            <display-name lang="en">BBC 1</display-name>
            <icon src="http://logo/bbc1.png"/>
          </channel>
          <channel id="other.ch"><display-name>Other</display-name></channel>
          <programme start="20250101120000 +0100" stop="20250101130000 +0100" channel="BBC1.uk">
            <title lang="en">News at Noon</title>
            <desc lang="en">The latest headlines &amp; weather.</desc>
            <category>News</category>
          </programme>
          <programme start="20250101130000 +0100" stop="20250101140000 +0100" channel="BBC1.uk">
            <title><![CDATA[Doctors]]></title>
          </programme>
          <programme start="20250101120000 +0000" stop="20250101130000 +0000" channel="other.ch">
            <title>Skipped</title>
          </programme>
          <programme start="20300101120000 +0000" stop="20300101130000 +0000" channel="BBC1.uk">
            <title>Out of window</title>
          </programme>
        </tv>
    """.trimIndent()

    private fun run(bytes: ByteArray): Pair<List<XmltvChannel>, List<XmltvProgram>> {
        val channels = mutableListOf<XmltvChannel>()
        val programs = mutableListOf<XmltvProgram>()
        val from = XmltvParser.parseTime("20250101000000 +0000")!!
        val to = XmltvParser.parseTime("20250102000000 +0000")!!
        XmltvParser(KXmlParser()).parse(
            input = bytes.inputStream(),
            from = from,
            to = to,
            onChannel = { channels += it },
            accept = { it.equals("bbc1.uk", ignoreCase = true) },
            onProgram = { programs += it },
        )
        return channels to programs
    }

    @Test
    fun parsesChannelsAndProgrammes() {
        val (channels, programs) = run(xml.toByteArray())
        assertEquals(2, channels.size)
        assertEquals(listOf("BBC One", "BBC 1"), channels[0].displayNames)
        assertEquals("http://logo/bbc1.png", channels[0].icon)

        assertEquals(2, programs.size)
        assertEquals("News at Noon", programs[0].title)
        assertEquals("The latest headlines & weather.", programs[0].description)
        assertEquals(XmltvParser.parseTime("20250101110000 +0000"), programs[0].start)
        assertEquals("Doctors", programs[1].title)
        assertNull(programs[1].description)
    }

    @Test
    fun readsGzip() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(xml.toByteArray()) }
        val (_, programs) = run(out.toByteArray())
        assertEquals(2, programs.size)
    }

    @Test
    fun parsesTimeFormats() {
        val utc = XmltvParser.parseTime("20250101120000 +0000")!!
        assertEquals(utc, XmltvParser.parseTime("20250101120000"))
        assertEquals(utc, XmltvParser.parseTime("20250101073000 -0430"))
        assertEquals(utc, XmltvParser.parseTime("202501011200 +0000"))
        assertNull(XmltvParser.parseTime("garbage"))
    }
}
