package br.com.robsonlisboa.robTV.model

data class Program(
    val channelId: String,
    val title: String,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val description: String? = null,
    val category: String? = null
) {
    fun isOnAir(nowMillis: Long = System.currentTimeMillis()): Boolean =
        nowMillis >= startTimeMillis && nowMillis < endTimeMillis
}
