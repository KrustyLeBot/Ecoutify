package app.ecoutify.data

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabExtractor
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.concurrent.ConcurrentHashMap

/** Access to the YouTube / YouTube Music catalog through NewPipeExtractor. Blocking calls: run off the UI thread. */
class Catalog(downloader: OkHttpDownloader) {

    init {
        NewPipe.init(downloader, FRENCH, ContentCountry("FR"))
    }

    private val youtube = ServiceList.YouTube
    private val urlCache = ConcurrentHashMap<String, Pair<Long, Pair<String, String>>>()

    /** Search restricted to songs (the "YouTube Music – Songs" filter); a video link gives that one video. */
    fun search(query: String): List<Track> {
        findVideoLink(query)?.let { return listOf(video(it)) }
        val extractor = youtube.getSearchExtractor(
            query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), ""
        )
        extractor.fetchPage()
        return extractor.initialPage.items.filterIsInstance<StreamInfoItem>().map(::toTrack)
    }

    /** Channels of YouTube itself (any kind: podcasts, shows, music...): the exact name first, then YouTube's order. */
    fun searchChannels(query: String): List<Channel> {
        val extractor = youtube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.CHANNELS), "")
        extractor.fetchPage()
        return extractor.initialPage.items.filterIsInstance<ChannelInfoItem>().map {
            Channel(
                url = it.url,
                name = it.name,
                avatar = bestThumbnail(it.thumbnails),
                subscribers = it.subscriberCount,
                description = it.description.orEmpty().trim(),
                verified = it.isVerified,
            )
        }.distinctBy { it.url }.sortedByDescending { it.name.trim().equals(query.trim(), ignoreCase = true) }
    }

    /**
     * The newest videos of [channel], without shorts: its "Videos" tab, which YouTube sorts from newest to oldest
     * and keeps apart from shorts. A channel that only streams has its past streams listed instead.
     */
    fun channelVideos(channel: Channel): ChannelPage {
        // Extractors ask YouTube in English by default, and YouTube then translates the titles. The channel page
        // needs French too: the videos tab takes its first videos from it.
        val channelExtractor = youtube.getChannelExtractor(channel.url)
        channelExtractor.forceLocalization(FRENCH)
        channelExtractor.fetchPage()
        val tabs = channelExtractor.tabs
        fun open(name: String): ChannelPage? {
            val tab = tabs.firstOrNull { name in it.contentFilters } ?: return null
            val extractor = youtube.getChannelTabExtractor(tab)
            extractor.forceLocalization(FRENCH)
            extractor.fetchPage()
            return channelPage(channel, extractor, extractor.initialPage)
        }
        return open(ChannelTabs.VIDEOS)?.takeIf { it.videos.isNotEmpty() || it.next != null }
            ?: open(ChannelTabs.LIVESTREAMS)
            ?: ChannelPage(emptyList(), null)
    }

    private fun channelPage(channel: Channel, extractor: ChannelTabExtractor, page: InfoItemsPage<InfoItem>): ChannelPage =
        ChannelPage(
            page.items.filterIsInstance<StreamInfoItem>().filter(::isWatchable).map {
                ChannelVideo(toTrack(it).copy(artist = channel.name), it.textualUploadDate?.takeIf(String::isNotBlank))
            },
            if (page.hasNextPage()) ({ channelPage(channel, extractor, extractor.getPage(page.nextPage)) }) else null,
        )

    /** Not a short, not running live or scheduled, not reserved to paying members. */
    private fun isWatchable(i: StreamInfoItem): Boolean =
        !i.isShortFormContent &&
            i.streamType != StreamType.LIVE_STREAM && i.streamType != StreamType.AUDIO_LIVE_STREAM &&
            i.contentAvailability != ContentAvailability.MEMBERSHIP &&
            i.contentAvailability != ContentAvailability.PAID &&
            i.contentAvailability != ContentAvailability.UPCOMING

    /** Any YouTube video (not only songs) as a track. */
    private fun video(watchUrl: String): Track {
        val info = StreamInfo.getInfo(youtube, watchUrl)
        return Track(
            url = watchUrl,
            title = cleanTitle(info.name),
            artist = cleanArtist(info.uploaderName),
            durationSec = info.duration,
            thumbnail = bestThumbnail(info.thumbnails),
        )
    }

    /**
     * Music similar to [url]: the YouTube Music "radio" of the track (a mix made of songs), falling back to
     * YouTube's "up next" list; either way non-music videos are filtered out and official audio comes first.
     */
    fun similar(url: String): List<Track> {
        val id = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1) ?: return emptyList()
        val radio = runCatching {
            PlaylistInfo.getInfo(youtube, "https://www.youtube.com/watch?v=$id&list=RDAMVM$id").relatedItems
        }.getOrDefault(emptyList())
        val items = radio.ifEmpty { StreamInfo.getInfo(youtube, url).relatedItems }
        return items.filterIsInstance<StreamInfoItem>()
            .filter { normalizeUrl(it.url) != normalizeUrl(url) && looksLikeMusic(it) }
            .sortedByDescending(::musicScore) // stable: keeps YouTube's order within a score
            .map(::toTrack)
    }

    private val notMusic = Regex(
        "podcast|interview|reaction|r[ée]action|trailer|tutorial|how to|review|vlog|news|gameplay|karaoke|" +
            "full album|compilation|playlist|live ?stream|episode|[0-9]+ ?(hours?|heures?)|megamix|non-?stop|" +
            "best of|top [0-9]+|explained|documentary|documentaire|behind the scenes|making of|teaser|asmr",
        RegexOption.IGNORE_CASE,
    )

    /** Songs are 1.5 to 8 minutes long; shorts, live streams, long mixes and talk content are dropped. */
    private fun looksLikeMusic(i: StreamInfoItem): Boolean =
        i.duration in 90..480 && !i.isShortFormContent && !notMusic.containsMatchIn(i.name)

    /** Auto-generated "- Topic" channels and VEVO are official music; verified channels are a weaker hint. */
    private fun musicScore(i: StreamInfoItem): Int {
        val uploader = i.uploaderName.orEmpty()
        return when {
            uploader.endsWith(" - Topic") -> 3
            uploader.endsWith("VEVO", ignoreCase = true) -> 2
            i.isUploaderVerified -> 1
            else -> 0
        }
    }

    /** The smallest thumbnail that is at least 300 px tall, else the largest one. */
    private fun bestThumbnail(images: List<Image>): String? {
        val sized = images.filter { it.height > 0 }
        return (sized.filter { it.height >= 300 }.minByOrNull { it.height }
            ?: sized.maxByOrNull { it.height }
            ?: images.lastOrNull())?.url
    }

    /**
     * Reads a YouTube / YouTube Music playlist link: its name and its tracks (at most [MAX_IMPORT]).
     * Entries without a duration (deleted / private videos) are skipped.
     */
    fun playlist(link: String): Pair<String, List<Track>> {
        val id = Regex("[?&]list=([A-Za-z0-9_-]+)").find(link)?.groupValues?.get(1) ?: error("Lien de playlist invalide")
        val url = "https://www.youtube.com/playlist?list=$id"
        val info = PlaylistInfo.getInfo(youtube, url)
        val tracks = mutableListOf<Track>()
        fun add(items: List<StreamInfoItem>) = items.filter { it.duration > 0 }.forEach { tracks += toTrack(it) }
        add(info.relatedItems)
        var page = info.nextPage
        while (page != null && tracks.size < MAX_IMPORT) {
            val next = PlaylistInfo.getMoreItems(youtube, url, page)
            add(next.items)
            page = if (next.hasNextPage()) next.nextPage else null
        }
        return info.name to tracks.distinctBy { it.url }.take(MAX_IMPORT)
    }

    /** Direct URL of the best audio stream (M4A preferred), cached ~2 h (URLs expire). */
    fun audioUrl(watchUrl: String): String = audioStream(watchUrl).first

    /** (url, extension) of the best audio stream. */
    fun audioStream(watchUrl: String): Pair<String, String> {
        urlCache[watchUrl]?.let { (expires, value) -> if (expires > System.currentTimeMillis()) return value }
        val info = StreamInfo.getInfo(youtube, watchUrl)
        val candidates = info.audioStreams.filter { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
        val best = candidates.filter { it.format == MediaFormat.M4A }.maxByOrNull { it.averageBitrate }
            ?: candidates.maxByOrNull { it.averageBitrate }
            ?: error("Aucun flux audio disponible")
        val value = best.content to (best.format?.suffix ?: "m4a")
        urlCache[watchUrl] = System.currentTimeMillis() + 2 * 3600_000L to value
        return value
    }

    private fun toTrack(i: StreamInfoItem) = Track(
        url = normalizeUrl(i.url),
        title = cleanTitle(i.name),
        artist = cleanArtist(i.uploaderName),
        durationSec = i.duration,
        thumbnail = bestThumbnail(i.thumbnails),
    )

    private fun cleanArtist(uploader: String?): String =
        uploader.orEmpty().removeSuffix(" - Topic").removeSuffix("VEVO").trim()

    /** Strips "(Official Video)", "[Lyrics]"… from YouTube titles. */
    private fun cleanTitle(raw: String): String {
        val noise = Regex("\\s*[\\(\\[][^\\)\\]]*(official|video|audio|lyrics?|clip|visuali[sz]er|4k|hd)[^\\)\\]]*[\\)\\]]", RegexOption.IGNORE_CASE)
        return raw.replace(noise, "").trim().ifEmpty { raw }
    }

    private companion object {
        const val MAX_IMPORT = 300
        val FRENCH = Localization("fr", "FR")
    }
}
