package br.com.robsonlisboa.robTV.data

import android.util.Xml
import br.com.robsonlisboa.robTV.model.Program
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Reads standard XMLTV programme entries.
 *
 * The parser only processes guide metadata. It does not fetch streams or
 * modify playlist URLs. XMLTV channel IDs are matched with M3U tvg-id values.
 */
object XmltvParser {

    fun parse(content: String): List<Program> {
        if (content.isBlank()) return emptyList()

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(content))

        val programs = mutableListOf<Program>()
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name.equals("programme", true)) {
                val channelId = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                val start = parseXmltvDate(parser.getAttributeValue(null, "start"))
                val stop = parseXmltvDate(parser.getAttributeValue(null, "stop"))

                var title: String? = null
                var description: String? = null
                var category: String? = null

                if (channelId.isNotBlank() && start != null && stop != null && stop > start) {
                    val depth = parser.depth
                    var inner = parser.next()
                    while (!(inner == XmlPullParser.END_TAG &&
                            parser.depth == depth && parser.name.equals("programme", true)) &&
                        inner != XmlPullParser.END_DOCUMENT) {
                        if (inner == XmlPullParser.START_TAG) {
                            val value = readTagText(parser)
                            when (parser.name?.lowercase(Locale.ROOT)) {
                                "title" -> if (title.isNullOrBlank()) title = value
                                "desc" -> if (description.isNullOrBlank()) description = value
                                "category" -> if (category.isNullOrBlank()) category = value
                            }
                        }
                        inner = parser.eventType
                        if (inner != XmlPullParser.END_TAG || parser.depth != depth) {
                            inner = parser.next()
                        }
                    }

                    if (!title.isNullOrBlank()) {
                        programs += Program(
                            channelId = channelId,
                            title = title!!.trim(),
                            startTimeMillis = start,
                            endTimeMillis = stop,
                            description = description?.trim()?.takeIf { it.isNotBlank() },
                            category = category?.trim()?.takeIf { it.isNotBlank() }
                        )
                    }
                } else {
                    skipTag(parser)
                }
            }
            event = parser.next()
        }

        return programs.sortedWith(compareBy<Program> { it.channelId }.thenBy { it.startTimeMillis })
    }

    private fun readTagText(parser: XmlPullParser): String {
        val depth = parser.depth
        val tagName = parser.name
        val value = StringBuilder()
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth && parser.name == tagName) &&
            event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
                value.append(parser.text)
            }
            event = parser.next()
        }
        return value.toString()
    }

    private fun skipTag(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) return
        val depth = parser.depth
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth) return
        }
    }

    private fun parseXmltvDate(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val formats = listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmm Z", "yyyyMMddHHmmss", "yyyyMMddHHmm")
        for (pattern in formats) {
            val format = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                if (!pattern.contains("Z")) timeZone = TimeZone.getDefault()
            }
            val position = ParsePosition(0)
            val parsed = format.parse(value.trim(), position)
            if (parsed != null && position.index == value.trim().length) return parsed.time
        }
        return null
    }
}
