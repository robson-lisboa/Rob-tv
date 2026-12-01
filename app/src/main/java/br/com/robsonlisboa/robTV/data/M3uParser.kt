package br.com.robsonlisboa.robTV.data

import br.com.robsonlisboa.robTV.model.Channel

/**
 * Converts a basic M3U playlist into RobTV channel entries.
 * Only load playlists from sources you are authorized to use.
 */
object M3uParser {

    fun parse(content: String): List<Channel> {
        val channels = mutableListOf<Channel>()
        var pendingName: String? = null
        var pendingLogo: String? = null
        var pendingGroup: String? = null
        var pendingTvgId: String? = null
        var pendingChannelNumber: String? = null

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = line.substringAfterLast(',')
                        .trim()
                        .ifBlank { "Canal sem nome" }
                    pendingLogo = attribute(line, "tvg-logo")
                    pendingGroup = attribute(line, "group-title")
                    pendingTvgId = attribute(line, "tvg-id")
                    pendingChannelNumber = attribute(line, "tvg-chno")
                }

                line.isNotEmpty() && !line.startsWith("#") -> {
                    val name = pendingName
                    if (name != null && isHttpUrl(line)) {
                        channels += Channel(
                            name = name,
                            streamUrl = line,
                            logoUrl = pendingLogo,
                            group = pendingGroup,
                            tvgId = pendingTvgId,
                            channelNumber = pendingChannelNumber
                        )
                    }
                    pendingName = null
                    pendingLogo = null
                    pendingGroup = null
                    pendingTvgId = null
                    pendingChannelNumber = null
                }
            }
        }
        return channels
    }

    private fun attribute(line: String, name: String): String? {
        val regex = Regex("""(?:^|\s)$name="([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.find(line)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)
}
