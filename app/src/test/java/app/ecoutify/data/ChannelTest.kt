package app.ecoutify.data

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ChannelTest {
    @Test
    fun subscriberCounts() {
        assertEquals("", formatSubscribers(-1))
        assertEquals("1 abonné", formatSubscribers(1))
        assertEquals("950 abonnés", formatSubscribers(950))
        assertEquals("12,3 k abonnés", formatSubscribers(12_345))
        assertEquals("123 k abonnés", formatSubscribers(123_456))
        assertEquals("1,2 M d'abonnés", formatSubscribers(1_250_000))
    }

    @Test
    fun durations() {
        assertEquals("3:21", formatDuration(201))
        assertEquals("1:02:03", formatDuration(3723))
    }

    /** Against the real YouTube; only in the "Check on emulator" workflow, so a YouTube hiccup never blocks a release. */
    @Test
    fun liveChannelSearch() {
        assumeTrue(System.getenv("ECOUTIFY_LIVE") == "1")
        val catalog = Catalog(OkHttpDownloader(OkHttpClient()))
        for (name in listOf("Hit the Road", "Farine de blé")) {
            val channels = catalog.searchChannels(name)
            println("LIVE channels for \"$name\":")
            channels.forEach { println("LIVE   ${it.name} | ${formatSubscribers(it.subscribers)} | ${it.url}") }
            assertTrue(channels.isNotEmpty())
            val first = catalog.channelVideos(channels.first())
            val second = first.next?.invoke()
            println("LIVE videos of ${channels.first().name}: ${first.videos.size}, then ${second?.videos?.size}")
            (first.videos + second?.videos.orEmpty()).forEach {
                println("LIVE   ${it.published} | ${formatDuration(it.track.durationSec)} | ${it.track.title}")
            }
            assertTrue(first.videos.isNotEmpty())
            assertTrue(channels.first().name.equals(name, ignoreCase = true))
            // In French: otherwise YouTube also translates the titles to English.
            assertTrue(first.videos.first().published.orEmpty().startsWith("il y a", ignoreCase = true))
        }
        val songs = catalog.search("Daft Punk One More Time")
        println("LIVE music: " + songs.take(3).joinToString { "${it.artist} - ${it.title}" })
        assertTrue(songs.isNotEmpty())
        // Reported only: YouTube often refuses audio to the servers of a CI, songs and videos alike.
        val video = catalog.channelVideos(catalog.searchChannels("Hit the Road").first()).videos.first().track
        for (track in listOf(songs.first(), video)) {
            println("LIVE audio of ${track.title}: " + runCatching { catalog.audioStream(track.url).second }.getOrElse { it.toString() })
        }
    }
}
