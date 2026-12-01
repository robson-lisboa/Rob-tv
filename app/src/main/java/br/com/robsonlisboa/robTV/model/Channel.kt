package br.com.robsonlisboa.robTV.model

data class Channel(
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String? = null,
    val tvgId: String? = null,
    val channelNumber: String? = null
)
