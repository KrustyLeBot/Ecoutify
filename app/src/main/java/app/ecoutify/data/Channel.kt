package app.ecoutify.data

/** A YouTube channel found by the channel search. */
data class Channel(
    val url: String,
    val name: String,
    val avatar: String?,
    /** Unknown when negative. */
    val subscribers: Long,
    val description: String,
    val verified: Boolean,
)

/** A video of a channel; [published] is YouTube's own wording, e.g. "il y a 3 jours". */
data class ChannelVideo(val track: Track, val published: String?)

/** Some videos of a channel, newest first; [next] fetches the following (older) ones, null at the end. Blocking. */
class ChannelPage(val videos: List<ChannelVideo>, val next: (() -> ChannelPage)?)

/** "950 abonnés", "12,3 k abonnés", "1,2 M d'abonnés"; empty when unknown. */
fun formatSubscribers(count: Long): String {
    fun short(unit: Long): String {
        val tenths = count / (unit / 10)
        return if (tenths >= 1_000 || tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
    }
    return when {
        count < 0 -> ""
        count < 2 -> "$count abonné"
        count < 1_000 -> "$count abonnés"
        count < 1_000_000 -> "${short(1_000)} k abonnés"
        else -> "${short(1_000_000)} M d'abonnés"
    }
}

/** "3:21", or "1:02:03" from one hour. */
fun formatDuration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
