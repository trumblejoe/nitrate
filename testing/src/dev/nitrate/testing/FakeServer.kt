package dev.nitrate.testing

import dev.nitrate.core.LibrarySort
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.DiscoveredServer
import dev.nitrate.core.model.ImageKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.QuickConnectRequest
import dev.nitrate.core.model.ServerAddress
import dev.nitrate.core.model.ServerUser
import dev.nitrate.core.model.SessionState
import dev.nitrate.core.model.UserState
import dev.nitrate.core.playback.ChannelClip
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** A small, believable library for rendering screens without a server. */
class FakeServer : MediaServer {
    override val userId = "user-1"
    override val serverUrl = "http://192.168.1.20:8096"

    private val movies = MediaItem("lib-movies", "Movies", ItemKind.LIBRARY, collection = CollectionKind.MOVIES)
    private val shows = MediaItem("lib-shows", "Shows", ItemKind.LIBRARY, collection = CollectionKind.TV_SHOWS)

    /**
     * Descriptions as long as a real library's (several sentences, as Jellyfin's metadata gives them),
     * for checking pages lay out with Plot overviews on. Off: one short line each.
     */
    var longOverviews = false

    private fun movie(id: String, name: String, year: Int, pct: Double? = null) = MediaItem(
        id, name, ItemKind.MOVIE, productionYear = year, officialRating = "PG-13", runtimeMs = 6_960_000, communityRating = 7.8f,
        genres = listOf("Drama", "Mystery"), overview = if (longOverviews) LONG_FILM else "A projectionist discovers a reel that shouldn't exist.",
        user = UserState(playedPercentage = pct, positionMs = if (pct != null) 2_100_000 else 0),
    )

    /** The film most pages are tried on: with its cast and crew, studio, both ratings, a tagline and chapters (the details looks draw them). */
    private val nitrate get() = movie("m1", "Nitrate", 2023, 34.0).copy(
        criticRating = 92f, tagline = "Some reels were never meant to be screened.", studios = listOf("Lumen Pictures"),
        people = listOf(
            Person("a1", "Ada Moreno", "Projectionist", type = "Actor"), Person("a2", "Theo Lark", "Ellis", type = "Actor"),
            Person("a3", "June Okafor", "The usher", type = "Actor"), Person("a4", "Sam Reyes", "Mr. Hale", type = "Actor"),
            Person("d2", "Iris Vance", null, type = "Director"), Person("w2", "Paul Brandt", null, type = "Writer"),
        ),
        chapters = listOf("Last night" to 0L, "The marquee" to 580_000L, "Reel 7" to 1_275_000L, "The booth" to 2_000_000L, "Projection" to 2_885_000L, "Static" to 3_750_000L, "Audience" to 4_750_000L, "Credits" to 6_240_000L)
            .mapIndexed { i, (n, at) -> dev.nitrate.core.model.Chapter(at, n, imageTag = "c$i") },
    )

    val series get() = MediaItem(
        "series-1", "The Night Reel", ItemKind.SERIES, productionYear = 2021, endYear = 2024, officialRating = "TV-14",
        communityRating = 8.4f, genres = listOf("Thriller"), overview = if (longOverviews) LONG_SHOW else "Three seasons inside a cinema that never closes.", tags = listOf("haunted", "mystery"),
        people = listOf(Person("p1", "Maya Ortiz", "Iris Vale", type = "Actor"), Person("p2", "Sam Reel", "The Projectionist", type = "Actor"), Person("p3", "Ana Bell", "Director", type = "Director"), Person("p4", "Lena Frame", null, type = "Creator")),
        studios = listOf("Nitrate Pictures"), airing = dev.nitrate.core.model.Airing("Continuing", listOf("Sunday"), "21:00"),
    )

    private fun episode(season: Int, n: Int, played: Boolean) = MediaItem(
        "s${season}e$n", "Episode title $n", ItemKind.EPISODE, seriesId = series.id, seriesName = series.name, seasonId = "season-$season", seasonNumber = season,
        indexNumber = n, runtimeMs = 2_700_000, overview = if (longOverviews) LONG_EPISODE.replace("#", "$n") else "Something flickers in booth $n.", user = UserState(played = played),
        // A week apart from 3 Jan 2021, each with its own rating.
        premiereDateMs = 1_609_632_000_000L + ((season - 1) * 6 + n - 1) * 604_800_000L, communityRating = 7.4f + n * 0.2f,
        // Its own still and its show's poster, as Jellyfin sends them.
        images = dev.nitrate.core.model.ItemImages(primary = "still", seriesPrimary = "poster"),
    )

    /** A special that aired before season 2 (where viewing order puts it), already watched. */
    private val special = MediaItem(
        "s0e1", "The Lost Reel", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel", seasonId = "season-0", seasonNumber = 0, indexNumber = 1,
        runtimeMs = 1_500_000, airsBeforeSeason = 2, premiereDateMs = 1_612_656_000_000L, user = UserState(played = true),
    )

    // Six episodes each, as episodes() gives them: season 1 watched, season 2 three in, season 3 not started.
    private val seasonList get() = (1..3).map {
        val left = when (it) { 1 -> 0; 2 -> 3; else -> 6 }
        MediaItem("season-$it", "Season $it", ItemKind.SEASON, seriesId = series.id, seasonNumber = it, indexNumber = it, childCount = 6,
            overview = if (longOverviews) LONG_SEASON else null, user = UserState(played = left == 0, unplayedCount = left))
    }
    private val films get() = listOf(nitrate, movie("m2", "Silver Screen", 2019), movie("m3", "Gate Weave", 2024), movie("m4", "Persistence", 2020))

    override suspend fun restoreSession() = SessionState.VALID
    override suspend fun checkSession() = SessionState.VALID
    override suspend fun findServer(input: String) = ServerAddress(serverUrl, "Home")
    override fun discoverServers(): Flow<DiscoveredServer> = flowOf(DiscoveredServer("1", "Living room", serverUrl))
    override suspend fun publicUsers(serverUrl: String) = listOf(ServerUser("u1", "Joe", true, null), ServerUser("u2", "Guest", false, null))
    override suspend fun login(serverUrl: String, username: String, password: String) = Unit
    override suspend fun quickConnectEnabled(serverUrl: String) = true
    override suspend fun startQuickConnect(serverUrl: String) = QuickConnectRequest("482913", "s")
    override suspend fun quickConnectApproved(secret: String) = false
    override suspend fun finishQuickConnect(serverUrl: String, secret: String) = Unit
    override suspend fun ssoProvider(serverUrl: String) = dev.nitrate.core.model.SsoProvider("Home ID")
    override suspend fun startSso(serverUrl: String) =
        dev.nitrate.core.model.SsoRequest("K4Q8-RUT2", "s", "http://192.168.1.20:8096/Nitrate/Sso/Login/K4Q8RUT2", 600_000)
    override suspend fun pollSso(serverUrl: String, request: dev.nitrate.core.model.SsoRequest) = dev.nitrate.core.model.SsoStatus.Waiting
    override suspend fun logout() = Unit
    /** Per-user storage, kept in memory: display-preferences id → its custom prefs. */
    val customPrefs = mutableMapOf<String, Map<String, String>>()
    override suspend fun loadCustomPrefs(prefsId: String, fresh: Boolean) = customPrefs[prefsId].orEmpty()
    override suspend fun saveCustomPrefs(prefs: Map<String, String>, prefsId: String) { customPrefs[prefsId] = prefs }
    override suspend fun views() = listOf(movies, shows)
    override fun castPlay(play: dev.nitrate.core.cast.CastPlay) = "play ${play.items.getOrNull(play.startIndex)?.id} at ${play.startMs}"
    override fun castCommand(command: dev.nitrate.core.cast.CastCommand, value: Long?) = "${command.name.lowercase()}${value?.let { " $it" } ?: ""}"
    override suspend fun appRow(key: String, libraryId: String?): MediaRow? {
        val homeKey = if (key == dev.nitrate.core.rows.AppRows.LATEST) "home/latest/$libraryId" else "home/$key"
        return homeRows().firstOrNull { it.key == homeKey }
    }

    override suspend fun householdQueries() = listOf(
        dev.nitrate.core.diagnostics.HouseholdQuery("/Items/{id}/Similar?limit&userid", 14, 3, 21_000, 1_200, 2_900, 3_400),
        dev.nitrate.core.diagnostics.HouseholdQuery("/Nitrate/Home?because&latest&limit&nextup&resume", 40, 4, 4_800, 110, 190, 260),
    )

    /** A few requests as the analyzer would have seen them. */
    override val queryLog: dev.nitrate.core.diagnostics.QueryLog = dev.nitrate.core.diagnostics.QueryLog().also { log ->
        fun add(endpoint: String, params: Map<String, String>, origin: String, ms: Long, outcome: dev.nitrate.core.diagnostics.QueryOutcome) {
            val (id, tag) = log.nextTag()
            log.add(
                dev.nitrate.core.diagnostics.QueryRecord(
                    id, tag, 1_700_000_000_000 + id * 1_000, "GET", endpoint, dev.nitrate.core.diagnostics.QueryLog.shapeOf(endpoint, params), origin, ms, outcome,
                    status = 200, bytes = 40_000, serverMs = if (outcome == dev.nitrate.core.diagnostics.QueryOutcome.FETCHED) ms - 40 else null,
                    hints = if (outcome == dev.nitrate.core.diagnostics.QueryOutcome.FETCHED) dev.nitrate.core.diagnostics.QueryHints.of(endpoint, params, ms, 40_000) else emptyList(),
                ),
            )
        }
        val similar = mapOf("limit" to "16")
        val played = mapOf("sortBy" to "DatePlayed", "recursive" to "true", "limit" to "8")
        add("/Items", played, "Home › Because you watched", 1_850, dev.nitrate.core.diagnostics.QueryOutcome.FETCHED)
        add("/Items/{id}/Similar", similar, "Home › Because you watched", 2_400, dev.nitrate.core.diagnostics.QueryOutcome.FETCHED)
        add("/Shows/NextUp", mapOf("limit" to "24"), "Home › Next Up", 120, dev.nitrate.core.diagnostics.QueryOutcome.FETCHED)
        add("/Shows/NextUp", mapOf("limit" to "24"), "Custom page Evenings › Next Up", 2, dev.nitrate.core.diagnostics.QueryOutcome.KEPT)
        add("/Items/{id}/Similar", similar, "Details", 3, dev.nitrate.core.diagnostics.QueryOutcome.JOINED)
    }

    override suspend fun homeRows() = listOf(
        MediaRow("home/continue_watching", dev.nitrate.core.words.Words.plain("Continue Watching"), listOf(films[0], episode(2, 4, false).copy(user = UserState(playedPercentage = 60.0))), RowDisplay(RowStyle.WIDE, showTitles = true)),
        MediaRow("home/next_up", dev.nitrate.core.words.Words.plain("Next Up"), listOf(episode(2, 5, false)), RowDisplay(RowStyle.WIDE, showTitles = true)),
        MediaRow("home/latest/lib-movies", dev.nitrate.core.words.Words.plain("Latest in Movies"), films, RowDisplay(), dev.nitrate.core.rows.RowMore(listOf("latest"), mapOf("parentId" to "lib-movies"))),
        MediaRow("home/latest/lib-shows", dev.nitrate.core.words.Words.plain("Latest in Shows"), listOf(series), RowDisplay()),
    )
    override suspend fun libraryRows(library: MediaItem) = homeRows().drop(2)
    /** More of "Latest in Movies": the films again under new ids, 20 titles in all. */
    override suspend fun moreOfRow(more: dev.nitrate.core.rows.RowMore, startIndex: Int, limit: Int): List<MediaItem> =
        (startIndex until minOf(startIndex + limit, 20)).map { i -> films[i % films.size].copy(id = "${films[i % films.size].id}-more$i") }
    override suspend fun libraryPage(library: MediaItem, sort: LibrarySort, startIndex: Int, limit: Int, includeTags: Boolean) =
        (if (startIndex == 0) films + films.map { it.copy(id = it.id + "b") } else emptyList()) to films.size * 2
    val album = MediaItem("al1", "Second Reel", ItemKind.MUSIC_ALBUM, productionYear = 2022, albumArtist = "The Projectionists", albumArtistId = "ar1", genres = listOf("Rock"),
        overview = "Songs written in the booth between changeovers.")
    private val tracks = listOf("Changeover", "Cue Dots", "Lamp House", "Take-up Reel", "House Lights").mapIndexed { i, n ->
        MediaItem("t$i", n, ItemKind.AUDIO, mediaKind = dev.nitrate.core.model.MediaKind.AUDIO, indexNumber = i + 1, runtimeMs = 180_000L + i * 17_000, album = album.name, albumId = album.id,
            artists = if (i == 3) listOf("The Projectionists", "Maya Ortiz") else listOf("The Projectionists"), albumArtist = "The Projectionists")
    }
    private val channels = listOf("Reel One" to "1", "Cartoon Booth" to "2", "Night Matinee" to "3", "Newsreel" to "4").mapIndexed { i, (n, num) ->
        MediaItem("ch$i", n, ItemKind.TV_CHANNEL, mediaKind = dev.nitrate.core.model.MediaKind.VIDEO)  to num
    }
    private val programmeTitles = listOf("Morning Matinee", "The Projectionist Hour", "Silent Classics", "Double Bill", "Behind the Screen", "Late Feature", "Credits Roll", "Overnight Reels")
    private fun programmes(): List<dev.nitrate.core.livetv.TvProgram> {
        val slot = 30 * 60_000L
        val base = System.currentTimeMillis().let { it - it % slot } - slot
        return channels.flatMapIndexed { c, (ch, _) ->
            var t = base - c * 10 * 60_000L
            (0 until 8).map { i ->
                val length = slot * (1 + (i + c) % 3)
                dev.nitrate.core.livetv.TvProgram("p$c-$i", ch.id, programmeTitles[(i + c * 3) % programmeTitles.size], t, t + length, overview = "Tonight on ${ch.name}.", timerId = if (c == 0 && i == 3) "timer" else null).also { t += length }
            }
        }
    }
    override suspend fun liveTvAvailable() = true
    override suspend fun liveChannels() = programmes().let { all ->
        channels.map { (ch, num) -> dev.nitrate.core.livetv.LiveChannel(ch, num, all.firstOrNull { it.channelId == ch.id && it.isAiring(System.currentTimeMillis()) }) }
    }
    override suspend fun guide(channelIds: List<String>, fromMs: Long, toMs: Long) = programmes().filter { it.channelId in channelIds && it.endMs > fromMs && it.startMs < toMs }
    override suspend fun recordings() = listOf(films[1].copy(id = "rec1", name = "Silent Classics"))
    override suspend fun albumTracks(albumId: String) = tracks
    override suspend fun instantMix(itemId: String) = tracks.shuffled()
    override suspend fun getItem(id: String) = when (id) {
        "p1" -> MediaItem("p1", "Rainy day", ItemKind.PLAYLIST)
        "c1" -> MediaItem("c1", "Reel Classics", ItemKind.BOX_SET, overview = "Three films about the projection booth.")
        album.id -> album
        series.id -> series
        movies.id -> movies
        shows.id -> shows
        else -> Regex("s(\\d)e(\\d)").matchEntire(id)?.let { m ->
            // An episode, with chapters (as a whole item carries them).
            episode(m.groupValues[1].toInt(), m.groupValues[2].toInt(), false).copy(
                chapters = listOf("Cold open" to 0L, "The booth" to 420_000L, "Reel change" to 1_260_000L, "Projection" to 2_100_000L)
                    .map { (n, at) -> dev.nitrate.core.model.Chapter(at, n) },
                // Its own credits and what the file holds, as a single lookup gives them.
                people = listOf(Person("d1", "Ana Bell", null, type = "Director"), Person("w1", "Lena Frame", null, type = "Writer"), Person("g1", "Theo Grain", "The Usher", type = "GuestStar")),
                facts = dev.nitrate.core.model.MediaFacts(
                    container = "mkv", sizeBytes = 4_200_000_000, bitrate = 12_000_000,
                    video = dev.nitrate.core.model.VideoFacts("hevc", 3840, 2160, "HDR10", null, 10, 23.976f),
                    audio = listOf(dev.nitrate.core.model.AudioFacts("eac3", "Dolby Digital Plus + Dolby Atmos", null, 6, "eng", isDefault = true)),
                    subtitles = listOf("eng", "spa"),
                ),
            )
        } ?: films.firstOrNull { it.id == id } ?: films[0]
    }.let { item -> originalLanguages[item.id]?.let { item.copy(originalLanguage = it) } ?: item }

    /** Original languages given to titles (ways of watching): none unless a test sets one. */
    var originalLanguages: Map<String, String> = emptyMap()

    /** This person's Jellyfin playback settings: English audio and subtitles, Jellyfin's defaults otherwise (tests set others). */
    var accountLanguagesAnswer = dev.nitrate.core.playback.AccountLanguages("eng", "eng")
    override suspend fun accountLanguages() = accountLanguagesAnswer
    /** Changes made to files through the track fixes (Companion `trackfixes`): a made track that is a copy of its full track (flagged), one tags fix, and one made track undone. */
    val trackFixesMade = mutableListOf(
        dev.nitrate.core.diagnostics.TrackFix("fx0", 1_765_000_050_000L, "joe", "h-e6", dev.nitrate.core.diagnostics.TrackFixes.FOREIGN,
            madeFile = "Harbour Lights S02E06.eng.Nitrate foreign lines.forced.srt", lines = 410, sourceLines = 420, problems = listOf("copy")),
        dev.nitrate.core.diagnostics.TrackFix("fx1", 1_765_000_000_000L, "joe", "h-e5", "tags", listOf(dev.nitrate.core.diagnostics.TagChangeMade(3, false, true, false, false))),
        dev.nitrate.core.diagnostics.TrackFix("fx2", 1_765_000_100_000L, "joe", "m1", dev.nitrate.core.diagnostics.TrackFixes.SIGNS, madeFile = "Harbour Lights.eng.Signs and songs.forced.ass", lines = 42, undone = true),
    )
    override suspend fun trackFixes() = trackFixesMade.toList()
    override suspend fun fixTags(itemId: String, changes: List<dev.nitrate.core.diagnostics.TagChange>) =
        dev.nitrate.core.diagnostics.TrackFix("fx${trackFixesMade.size + 1}", 1_765_000_200_000L, "joe", itemId, "tags",
            changes.map { dev.nitrate.core.diagnostics.TagChangeMade(it.index, true, true, it.default ?: true, it.forced ?: true) }).also { trackFixesMade.add(0, it) }
    /** The audio and the lines left out that the last track was made with. */
    var madeWith: Pair<Int?, List<Int>>? = null
    override suspend fun makeTrack(itemId: String, kind: String, sourceIndex: Int, previewId: String?, audioIndex: Int?, leaveOut: List<Int>) =
        dev.nitrate.core.diagnostics.TrackFix("fx${trackFixesMade.size + 1}", 1_765_000_300_000L, "joe", itemId, kind, lines = 37 - leaveOut.size)
            .also { trackFixesMade.add(0, it); madeWith = audioIndex to leaveOut }
    /** A forced-track preview: a sign, a song and three lines in another language; one line the hearing-impaired track leaves untranslated was left out. */
    var trackPreview = dev.nitrate.core.diagnostics.TrackPreview(
        "pv1",
        listOf(
            dev.nitrate.core.diagnostics.TrackPreviewLine(41_000, 43_000, "Harbour Master", listOf(dev.nitrate.core.companion.SaidDto("pick_sign_style", "sign style")), "sign"),
            dev.nitrate.core.diagnostics.TrackPreviewLine(95_000, 99_500, "The tide will carry us home", listOf(dev.nitrate.core.companion.SaidDto("pick_song", "song")), "song"),
            dev.nitrate.core.diagnostics.TrackPreviewLine(312_000, 315_500, "We ride at dawn. Tell no one.", listOf(dev.nitrate.core.companion.SaidDto("pick_heard_foreign", "heard as another language")), "foreign"),
            dev.nitrate.core.diagnostics.TrackPreviewLine(1_204_000, 1_207_000, "The horses are ready.", listOf(dev.nitrate.core.companion.SaidDto("pick_marked_as", "marked as Dothraki in the hearing-impaired track", listOf("Dothraki"))), "foreign"),
            dev.nitrate.core.diagnostics.TrackPreviewLine(2_610_000, 2_612_500, "Leave him. He is not one of us.", listOf(dev.nitrate.core.companion.SaidDto("pick_heard_foreign", "heard as another language")), "foreign"),
        ),
        mapOf("sign style" to 1, "song" to 1, "heard as another language" to 2, "marked as Dothraki in the hearing-impaired track" to 1),
        listOf(dev.nitrate.core.companion.SaidDto("pick_note_sdh_left_out_one", "1 line in another language was left out: the hearing-impaired track leaves it untranslated, so the audience is not meant to follow it.")),
    )
    /** The audio the last preview was asked for. */
    var previewAudio: Int? = null
    override suspend fun previewTrack(itemId: String, kind: String, sourceIndex: Int, audioIndex: Int?) = trackPreview.also { previewAudio = audioIndex }
    /** Foreign-language stretches per title, for smart subtitle styling. */
    var smartLineSets = mapOf<String, dev.nitrate.core.playback.SmartLines>()
    override suspend fun smartLines(itemId: String, index: Int) = smartLineSets[itemId] ?: dev.nitrate.core.playback.SmartLines.NONE
    override suspend fun saveStyledTrack(itemId: String, sourceIndex: Int, script: String) =
        dev.nitrate.core.diagnostics.TrackFix("fx${trackFixesMade.size + 1}", 1_765_000_400_000L, "joe", itemId, "styled", madeFile = "Styled.ass",
            lines = script.lines().count { it.startsWith("Dialogue:") }).also { trackFixesMade.add(0, it) }
    /** The last batch started: every title but the first made, the first refused. */
    var lastBatch: dev.nitrate.core.diagnostics.TrackBatch? = null
    override suspend fun startTrackBatch(itemIds: List<String>, kind: String, language: String?) =
        dev.nitrate.core.diagnostics.TrackBatch(
            running = false, kind = kind, language = language, total = itemIds.size, done = itemIds.size, made = (itemIds.size - 1).coerceAtLeast(0),
            refused = itemIds.take(1).map { dev.nitrate.core.diagnostics.BatchRefusal(it, "It has no full text subtitle track in that language.") },
        ).also { lastBatch = it }
    override suspend fun trackBatch() = lastBatch
    override suspend fun undoTrackFix(id: String) = trackFixesMade.first { it.id == id }.copy(undone = true).also { u -> trackFixesMade.replaceAll { if (it.id == id) u else it } }


    /** What [mediaSource]'s subtitles hold: track 3 every line, track 4 the signs and songs. */
    override suspend fun trackFacts(itemId: String, read: Boolean) = dev.nitrate.core.playback.TrackFacts(itemId, 24 * 60_000L, listOf(
        dev.nitrate.core.playback.SubtitleFacts(3, 320, 9 * 60_000L, 1f),
        dev.nitrate.core.playback.SubtitleFacts(4, 40, 90_000L, 0.3f),
    )).takeIf { dev.nitrate.core.playback.TrackKinds.FEATURE in companionFeatures }
    override suspend fun trackFacts(itemIds: List<String>) = if (dev.nitrate.core.playback.TrackKinds.FEATURE !in companionFeatures) emptyList() else itemIds.map { id ->
        // The health scan's anime episodes: track 3 tagged forced yet holding every line.
        dev.nitrate.core.playback.TrackFacts(id, 24 * 60_000L, listOf(
            dev.nitrate.core.playback.SubtitleFacts(3, 320, 9 * 60_000L, 1f),
            dev.nitrate.core.playback.SubtitleFacts(4, 40, 90_000L, 0.3f),
        ))
    }
    override suspend fun seasons(seriesId: String) = seasonList
    override suspend fun episodes(seriesId: String, seasonId: String) = (seasonId.removePrefix("season-").toIntOrNull() ?: 2).let { s -> (1..6).map { episode(s, it, s < 2 || (s == 2 && it < 4)) } }
    override suspend fun allEpisodes(seriesId: String) = (1..3).flatMap { s -> (1..6).map { episode(s, it, s < 2 || (s == 2 && it < 4)) } }.map { e ->
        if (catchUpPictures && e.user.played) e.copy(runtimeMs = 45 * 60_000L, user = e.user.copy(lastPlayedMs = System.currentTimeMillis() - (60 - (e.seasonNumber!! * 6 + e.indexNumber!!)) * 86_400_000L)) else e
    } + special
    /** The next new episode: S3:E7, on 4 Jan 2030. */
    override suspend fun nextAiring(seriesId: String) = episode(3, 7, false).copy(premiereDateMs = 1_893_715_200_000L, isMissing = true)
    /** Maya from the start; Sam first turns up in S2:E4, the first episode not watched yet. */
    override suspend fun episodePeople(seriesId: String) = (1..3).flatMap { s -> (1..6).map { s to it } }.associate { (s, e) ->
        "s${s}e$e" to if (s == 1 || (s == 2 && e < 4)) listOf(series.people[0]) else listOf(series.people[0], series.people[1])
    }
    override suspend fun nextUpFor(seriesId: String) = episode(2, 4, false)
    override suspend fun similar(itemId: String) = films
    /** "Rainy day" is a video playlist in watch order: a film, a few episodes, another film, then the rest of the show. */
    override suspend fun playlistItems(playlistId: String) =
        if (playlistId == "p1") listOf(films[0], episode(1, 1, true), episode(1, 2, true), films[1], episode(1, 3, false), episode(2, 1, false)) else films
    /** What marking watched answers with (null: done); a test can make the server refuse. */
    var setPlayedRefusal: String? = null
    override suspend fun setPlayed(itemId: String, played: Boolean) { setPlayedRefusal?.let { error(it) } }
    override suspend fun setFavorite(itemId: String, favorite: Boolean) = Unit
    /** Generated abstract artwork (tools/generate-sample-art.py) as local files. */
    private fun art(name: String): String? = javaClass.getResource("/art/$name.jpg")?.let { java.io.File(it.toURI()).path }

    private fun artKey(item: MediaItem) = if (item.kind == ItemKind.EPISODE) item.seriesId ?: item.id else item.id.removeSuffix("b")

    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int): String? = when {
        kind == ImageKind.BACKDROP -> backdropUrl(item)
        // An episode pictured by its show (no picture of its own asked for): the show's poster, and no thumb (wide cards take the show's backdrop).
        item.kind == ItemKind.EPISODE && item.images.primary == null && item.images.seriesPrimary != null -> if (kind == ImageKind.PRIMARY) art("${artKey(item)}-poster") else null
        item.kind == ItemKind.EPISODE -> art("episode-${(item.indexNumber ?: 1).coerceIn(1, 6)}")
        item.kind == ItemKind.LIBRARY -> art(if (item.collection == CollectionKind.MOVIES) "m2-backdrop" else "series-1-backdrop")
        else -> art("${artKey(item)}-poster")
    }
    override suspend fun servers() = listOf(
        dev.nitrate.core.model.SavedServer(
            url = "http://192.168.1.20:8096", name = "Home", local = "http://192.168.1.20:8096", vpn = "http://100.64.0.7:8096", remote = "https://media.example.net",
            primary = true, accounts = savedAccounts().filter { it.serverUrl.contains("192.168") }, active = "http://192.168.1.20:8096",
        ),
        dev.nitrate.core.model.SavedServer(
            url = "https://cabin.example.net", name = "Cabin", local = null, vpn = null, remote = "https://cabin.example.net",
            primary = false, accounts = savedAccounts().filter { it.serverUrl.contains("cabin") }, active = null,
        ),
    )
    override suspend fun testAddress(input: String, serverUrl: String?): dev.nitrate.core.model.AddressCheck =
        if (input.contains("192.168")) dev.nitrate.core.model.AddressCheck.Reached("http://192.168.1.20:8096", "Home", 18, sameServer = true)
        else dev.nitrate.core.model.AddressCheck.Failed(dev.nitrate.core.words.words("address_no_server", input))

    override fun backdropUrl(item: MediaItem): String? = art("${artKey(item)}-backdrop")
    override fun backdropUrls(item: MediaItem) = listOfNotNull(backdropUrl(item))
    override suspend fun search(query: String, areas: Set<dev.nitrate.core.search.SearchArea>) = dev.nitrate.core.model.SearchResults(
        movies = films.filter { it.name.contains(query, ignoreCase = true) || query.length < 3 },
        shows = listOf(series),
        episodes = (1..3).map { episode(1, it, false) },
        people = series.people,
    )
    override fun trickplaySheetUrl(itemId: String, info: dev.nitrate.core.model.TrickplayInfo, sheet: Int) = art("trickplay-0")!!
    override suspend fun queryItems(query: dev.nitrate.core.pages.ItemQuery) = films.reversed()

    /** A longer list for browsing screens: the films plus more, in name order. */
    private val shelf = (films + listOf("Arclight", "Booth Nine", "Cue Marks", "Dissolve", "Emulsion", "Frame Line", "Iris Out", "Leader Tape", "Matte Box", "Optical Sound", "Reel Change", "Splice")
        .mapIndexed { i, n -> movie("x$i", n, 1980 + i * 3).copy(genres = listOf(listOf("Drama", "Comedy", "Horror", "Sci-Fi")[i % 4], listOf("Mystery", "Romance", "Thriller")[i % 3])) }).sortedBy { it.name }
    /** Directors and writers for Collage's lines: a few names shared round the shelf. */
    override suspend fun crewOf(ids: List<String>) = ids.associateWith { id ->
        val n = id.hashCode().let { if (it < 0) -it else it }
        listOf(Person("d${n % 3}", listOf("Ana Bell", "Rafe Moreau", "Kit Osei")[n % 3], type = "Director"), Person("w${n % 4}", listOf("June Park", "Theo Lund", "Ines Gray", "Ola Weir")[n % 4], type = "Writer"))
    }
    override suspend fun queryPage(query: dev.nitrate.core.pages.ItemQuery, startIndex: Int, limit: Int) =
        shelf.drop(startIndex).take(limit) to shelf.size
    override suspend fun collectionItems(collectionId: String) = films.take(3)
    /** The first films are a saga (a collection), so a film's page shows "The collection". */
    override suspend fun collectionsOf(itemId: String) =
        if (films.take(3).any { it.id == itemId }) listOf(MediaItem("saga-1", "The Nitrate Collection", ItemKind.BOX_SET)) else emptyList()
    override suspend fun genres(libraryId: String?) = listOf("Action", "Comedy", "Drama", "Horror", "Mystery", "Sci-Fi", "Thriller")
    override suspend fun collections() = listOf(MediaItem("c1", "Reel Classics", ItemKind.BOX_SET), MediaItem("c2", "Midnight Movies", ItemKind.BOX_SET))
    /** A check from far away: a slow round trip and a slow library search, the rest fine. */
    override suspend fun speedCheck(onStep: (dev.nitrate.core.diagnostics.SpeedStep) -> Unit): List<dev.nitrate.core.diagnostics.SpeedStep> {
        val S = dev.nitrate.core.diagnostics.SpeedCheck
        return listOf(
            dev.nitrate.core.diagnostics.SpeedStep(S.PING, dev.nitrate.core.words.Words.plain("Round trip"), dev.nitrate.core.words.Words.plain("Time to reach the server and back, with no work for it to do"), listOf(210, 190, 230, 205, 198)),
            dev.nitrate.core.diagnostics.SpeedStep(S.SIGNED_IN, dev.nitrate.core.words.Words.plain("Signed-in call"), dev.nitrate.core.words.Words.plain("A small request that checks your sign-in (your account)"), listOf(260, 240, 250)),
            dev.nitrate.core.diagnostics.SpeedStep(S.LIBRARIES, dev.nitrate.core.words.Words.plain("Library list"), dev.nitrate.core.words.Words.plain("Your libraries, as the menu shows them"), listOf(320, 300, 310)),
            dev.nitrate.core.diagnostics.SpeedStep(S.SEARCH, dev.nitrate.core.words.Words.plain("Library search"), dev.nitrate.core.words.Words.plain("Searching the whole library for 100 titles with details: the server's database at work"), listOf(1800, 1650, 1700), extra = dev.nitrate.core.words.Words.plain("18,402 items in the library")),
            dev.nitrate.core.diagnostics.SpeedStep(S.HOME, dev.nitrate.core.words.Words.plain("Home page"), dev.nitrate.core.words.Words.plain("Loading every row of Home, all at once as Nitrate does; each part is timed on its own"), listOf(4100, 3900), extra = dev.nitrate.core.words.Words.plain("9 rows"), parts = listOf(dev.nitrate.core.words.Words.plain("Because you watched") to 3800L, dev.nitrate.core.words.Words.plain("Next Up") to 900L, dev.nitrate.core.words.Words.plain("Latest in each library") to 650L, dev.nitrate.core.words.Words.plain("Continue Watching") to 420L)),
            dev.nitrate.core.diagnostics.SpeedStep(S.DOWNLOAD, dev.nitrate.core.words.Words.plain("Download speed"), dev.nitrate.core.words.Words.plain("Downloading 2 MB from the server"), listOf(700, 650), mbps = 24.6),
            dev.nitrate.core.diagnostics.SpeedStep(S.PARSE, dev.nitrate.core.words.Words.plain("Reading on this device"), dev.nitrate.core.words.Words.plain("Turning the library search's answer (184 KB) into titles, here on this device"), listOf(120, 110, 115)),
        ).onEach(onStep)
    }

    override suspend fun playlists() = listOf(MediaItem("p1", "Rainy day", ItemKind.PLAYLIST), MediaItem("p2", "Road trip", ItemKind.PLAYLIST))
    override suspend fun extras(itemId: String) =
        if (itemId == "m1") listOf(MediaItem("m1-trailer", "Trailer", ItemKind.VIDEO, extraType = "Trailer")) else emptyList()
    /** The signed-in account: an admin unless a test makes it a metadata editor ([signInAsEditor]). */
    var accountInfo = dev.nitrate.core.admin.AccountInfo("user-1", "Joe", isAdmin = true)

    /** The Companion's watch-change timing, as the server would have it (null: none yet). */
    var watchTiming: dev.nitrate.core.diagnostics.WatchTimingReport? = null

    /** Titles' mixes as the Companion would measure them (feature `mix`); none to begin with. */
    var mixReports: Map<String, dev.nitrate.core.playback.MixReport> = emptyMap()

    override suspend fun mixReport(itemId: String): dev.nitrate.core.playback.MixReport? = mixReports[itemId]
    /** The watched marks log (feature `watchlog`), oldest first. */
    var watchLogLines: List<dev.nitrate.core.diagnostics.WatchLogEntry> = emptyList()
    override suspend fun watchLog(days: Int, limit: Int) = watchLogLines.takeLast(limit)

    override suspend fun watchTimingReport() = watchTiming
    override suspend fun startWatchTiming(minutes: Int) =
        dev.nitrate.core.diagnostics.WatchTimingReport(true, true, 1, emptyList(), emptyList(), emptyList()).also { watchTiming = it }
    override suspend fun stopWatchTiming() { watchTiming = watchTiming?.copy(running = false) }
    override suspend fun account() = accountInfo

    /** Makes the account a metadata editor (Companion feature `metadata`) in the Movies library, not an admin. */
    fun signInAsEditor() {
        companionFeatures = companionFeatures + dev.nitrate.core.admin.MetadataEditors.FEATURE
        accountInfo = dev.nitrate.core.admin.AccountInfo(
            "user-1", "Joe", isAdmin = false,
            metadataEditor = dev.nitrate.core.admin.MetadataEditorScope(true, allLibraries = false, libraryIds = listOf("lib-movies")),
        )
    }

    /** Titles a metadata editor may edit (the Companion's Access answer): the films. */
    var editableIds: Set<String> = setOf("m1", "m2", "m3", "m4")
    override suspend fun canEditMetadata(itemId: String) =
        accountInfo.isAdmin || (accountInfo.metadataEditor.isEditor && dev.nitrate.core.admin.MetadataEditors.FEATURE in companionFeatures && itemId in editableIds)

    /** Set: saving metadata is refused with this reason (as the Companion's 403/429). */
    var metadataRefusal: String? = null
    val savedMetadata = mutableListOf<dev.nitrate.core.admin.ItemMetadata>()
    override suspend fun saveMetadata(metadata: dev.nitrate.core.admin.ItemMetadata) {
        metadataRefusal?.let { throw dev.nitrate.core.admin.MetadataEditRefused(dev.nitrate.core.words.Words.plain(it), 403) }
        savedMetadata += metadata
    }

    /** Metadata editors (admins' Users page): Sam in Movies. */
    val metadataEditorList = mutableListOf(dev.nitrate.core.admin.MetadataEditor("user-2", "Sam", allLibraries = false, libraryIds = listOf("lib-movies")))
    override suspend fun metadataEditors() = metadataEditorList.toList()
    override suspend fun setMetadataEditor(userId: String, scope: dev.nitrate.core.admin.MetadataEditorScope) {
        metadataEditorList.removeAll { it.userId == userId }
        if (scope.isEditor) metadataEditorList += dev.nitrate.core.admin.MetadataEditor(userId, users().firstOrNull { it.id == userId }?.name.orEmpty(), scope.allLibraries, scope.libraryIds)
    }

    /** The log of editors' changes, newest first, timed from now so "ago" reads the same every day. */
    val metadataEditLog: MutableList<dev.nitrate.core.admin.MetadataEdit> by lazy {
        val now = System.currentTimeMillis()
        mutableListOf(
            dev.nitrate.core.admin.MetadataEdit("e4", now - 5 * 60_000L, "user-2", "Sam", "m1", "Nitrate", dev.nitrate.core.admin.MetadataEditKind.DETAILS, "Overview, Genres", canUndo = true),
            dev.nitrate.core.admin.MetadataEdit("e3", now - 2 * 3_600_000L, "user-2", "Sam", "m2", "Silver Screen", dev.nitrate.core.admin.MetadataEditKind.IMAGE, "New poster from TheMovieDb", canUndo = false),
            dev.nitrate.core.admin.MetadataEdit("e2", now - 26 * 3_600_000L, "user-2", "Sam", "m3", "Gate Weave", dev.nitrate.core.admin.MetadataEditKind.MATCH, "Identified as Gate Weave (2024)", canUndo = false),
            dev.nitrate.core.admin.MetadataEdit("e1", now - 3 * 86_400_000L, "user-2", "Sam", "m4", "Persistence", dev.nitrate.core.admin.MetadataEditKind.DETAILS, "Title, Locked fields", canUndo = true),
        )
    }
    override suspend fun metadataEdits(limit: Int, before: String?) = metadataEditLog.take(limit)

    /** Set: undoing is refused with this reason. */
    var undoRefusal: String? = null
    override suspend fun undoMetadataEdit(editId: String) {
        undoRefusal?.let { throw dev.nitrate.core.admin.MetadataEditRefused(dev.nitrate.core.words.Words.plain(it), 409) }
        metadataEditLog.removeAll { it.id == editId }
    }
    override suspend fun libraryMetadataSettings() = listOf(
        dev.nitrate.core.admin.LibraryMetadataSettings(
            "lib-movies", "Movies", "movies", "en", "US", saveLocal = false, nfo = true, refreshDays = 30,
            types = listOf(dev.nitrate.core.admin.LibraryTypeSettings("Movie", listOf(dev.nitrate.core.admin.LibraryFetcher("TheMovieDb", true)), listOf(dev.nitrate.core.admin.LibraryFetcher("Fanart", false)))),
        ),
    )
    override suspend fun metadataLanguages() = listOf("en" to "English", "fr" to "French", "ja" to "Japanese").map { (code, name) -> dev.nitrate.core.admin.MetadataPlace(code, name) }
    override suspend fun metadataCountries() = listOf("JP" to "Japan", "US" to "United States").map { (code, name) -> dev.nitrate.core.admin.MetadataPlace(code, name) }
    override suspend fun metadata(itemId: String) = getItem(itemId).let { i ->
        dev.nitrate.core.admin.ItemMetadata(
            id = i.id, name = i.name, overview = i.overview, productionYear = i.productionYear, officialRating = i.officialRating,
            communityRating = i.communityRating, genres = i.genres, tags = listOf("cult"), studios = listOf("Reel House"),
            people = i.people.map { dev.nitrate.core.admin.PersonCredit(it.name, it.role) }, premiereDate = "2023-10-13",
            providerIds = mapOf("Tmdb" to "12345", "Imdb" to "tt0000001"), lockedFields = listOf("Overview"),
            path = "/media/Movies/${i.name} (${i.productionYear})/${i.name} (${i.productionYear}) - Bluray-1080p.mkv",
        )
    }
    /** Set: the Nitrate Metadata DB plugin is on the server and every title matches an entry, agreeing on some values and not others. */
    var metadataDbMatched = false
    override suspend fun databaseValues(itemId: String): dev.nitrate.core.admin.DatabaseValues {
        if (!metadataDbMatched) return dev.nitrate.core.admin.DatabaseValues.NONE
        val m = metadata(itemId)

        return dev.nitrate.core.admin.DatabaseValues(
            entryId = "mv-8f2h4j6k",
            values = mapOf(dev.nitrate.core.admin.DbField.NAME to m.name, dev.nitrate.core.admin.DbField.YEAR to m.productionYear.toString(), dev.nitrate.core.admin.DbField.PREMIERE_DATE to "2023-10-20", dev.nitrate.core.admin.DbField.OVERVIEW to "A projectionist finds a reel that should not exist, and the cinema it came from.", dev.nitrate.core.admin.DbField.ORIGINAL_TITLE to m.name, dev.nitrate.core.admin.DbField.ORIGINAL_LANGUAGE to "ja"),
            lists = mapOf(dev.nitrate.core.admin.DbField.GENRES to m.genres, dev.nitrate.core.admin.DbField.TAGS to listOf("cult", "Film archive")),
            sources = mapOf(
                dev.nitrate.core.admin.DbField.NAME to dev.nitrate.core.admin.FieldSource("wikidata"),
                dev.nitrate.core.admin.DbField.YEAR to dev.nitrate.core.admin.FieldSource("wikidata"),
                dev.nitrate.core.admin.DbField.GENRES to dev.nitrate.core.admin.FieldSource("contributor"),
                dev.nitrate.core.admin.DbField.ORIGINAL_TITLE to dev.nitrate.core.admin.FieldSource("wikipedia:en", aiGenerated = true),
            ),
        )
    }
    /** The titles asked to be refreshed, in turn. */
    val refreshedItems = mutableListOf<String>()
    override suspend fun refreshItem(itemId: String, mode: dev.nitrate.core.admin.RefreshMode, replaceImages: Boolean, regenerateTrickplay: Boolean) { refreshedItems += itemId }
    /** The versions of a show the database has (with [metadataDbMatched]). */
    var episodeVersions: List<dev.nitrate.core.admin.EpisodeVersion> = emptyList()
    /** A show broadcast in long episodes, re-cut by a streaming service, and once more by a fan. */
    val recutVersions = listOf(
        dev.nitrate.core.admin.EpisodeVersion("aired", "aired", true, seasons = listOf(1 to 9, 2 to 6, 3 to 8, 4 to 8, 5 to 10)),
        dev.nitrate.core.admin.EpisodeVersion(
            "netflix", "digital", true, mapOf("en" to "Netflix version (re-cut)"), mapOf("en" to "The first two parts, re-cut from 15 long episodes into 22 shorter ones."),
            seasons = listOf(1 to 13, 2 to 9, 3 to 8, 4 to 8, 5 to 10),
        ),
        dev.nitrate.core.admin.EpisodeVersion("fan-film", "fan", false, mapOf("en" to "The heist as one film"), madeBy = listOf("A fan"), seasons = listOf(1 to 1)),
    )
    override suspend fun episodeVersions(entryId: String) = episodeVersions
    override suspend fun remoteSearch(item: MediaItem, name: String, year: Int?, providerIds: Map<String, String>) = listOf(
        dev.nitrate.core.admin.RemoteMatch("Nitrate", 2023, "A projectionist discovers a reel that shouldn't exist.", art("m1-poster"), "TheMovieDb", mapOf("Tmdb" to "12345"), "{}"),
        dev.nitrate.core.admin.RemoteMatch("Nitrate (Director's Cut)", 2024, null, art("m3-poster"), "TheMovieDb", mapOf("Tmdb" to "67890"), "{}"),
    )
    override suspend fun itemImages(itemId: String) = listOfNotNull(
        art("m1-poster")?.let { dev.nitrate.core.admin.ItemImage(dev.nitrate.core.admin.ImageType.PRIMARY, null, 1000, 1500, it) },
        art("m1-backdrop")?.let { dev.nitrate.core.admin.ItemImage(dev.nitrate.core.admin.ImageType.BACKDROP, 0, 1920, 1080, it) },
        art("m2-backdrop")?.let { dev.nitrate.core.admin.ItemImage(dev.nitrate.core.admin.ImageType.BACKDROP, 1, 1920, 1080, it) },
    )
    override suspend fun externalIdFields(itemId: String) = listOf(
        dev.nitrate.core.admin.ExternalIdField("Tmdb", "TheMovieDb", "Movie"),
        dev.nitrate.core.admin.ExternalIdField("Imdb", "IMDb", "Movie"),
    )
    override suspend fun imageProviders(itemId: String) = listOf(
        dev.nitrate.core.admin.ImageProvider("TheMovieDb", setOf(dev.nitrate.core.admin.ImageType.PRIMARY, dev.nitrate.core.admin.ImageType.BACKDROP, dev.nitrate.core.admin.ImageType.LOGO)),
        dev.nitrate.core.admin.ImageProvider("Fanart", setOf(dev.nitrate.core.admin.ImageType.BACKDROP, dev.nitrate.core.admin.ImageType.LOGO, dev.nitrate.core.admin.ImageType.ART)),
    )
    override suspend fun remoteImages(itemId: String, type: dev.nitrate.core.admin.ImageType, provider: String?, allLanguages: Boolean) =
        listOf("m1", "m2", "m3", "m4", "series-1").mapNotNull { k -> art("$k-poster")?.let { dev.nitrate.core.admin.RemoteImage(it, it, "TheMovieDb", 1000, 1500, "en", 7.2) } }
    var serverTasks = listOf(
        dev.nitrate.core.admin.ServerTask("t1", "Scan media library", "Library", "Scans your libraries for new files", dev.nitrate.core.admin.TaskState.RUNNING, 42.0, "Completed", null, "2026-11-11T08:00:00Z"),
        dev.nitrate.core.admin.ServerTask("t2", "Generate trickplay images", "Library", "Creates scrubbing thumbnails", dev.nitrate.core.admin.TaskState.IDLE, null, "Failed", "ffmpeg exited with code 1", "2026-11-10T03:00:00Z"),
        dev.nitrate.core.admin.ServerTask("t3", "Clean cache directory", "Maintenance", null, dev.nitrate.core.admin.TaskState.IDLE, null, "Completed", null, "2026-11-11T02:00:00Z"),
        dev.nitrate.core.admin.ServerTask("t4", "Check for unwanted tracks", "Nitrate Companion", "Lists the audio and subtitle tracks that \"Remove unwanted tracks\" would remove from the libraries chosen. It does not change any files.", dev.nitrate.core.admin.TaskState.IDLE, null, "Completed", null, "2026-11-11T02:00:00Z",
            dev.nitrate.core.admin.TrackTasks.CHECK, listOf(dev.nitrate.core.admin.TaskTrigger(dev.nitrate.core.admin.TriggerKind.DAILY, 2 * 60 + 40))),
        dev.nitrate.core.admin.ServerTask("t5", "Remove unwanted tracks", "Nitrate Companion", "Permanently changes your video files: removes the audio and subtitle tracks that the last check listed. It does nothing unless \"Allow Nitrate to modify media files\" is on.", dev.nitrate.core.admin.TaskState.IDLE, null, null, null, null, dev.nitrate.core.admin.TrackTasks.REMOVE),
    )
    override suspend fun tasks() = serverTasks
    override suspend fun setTaskTriggers(taskId: String, triggers: List<dev.nitrate.core.admin.TaskTrigger>) {
        serverTasks = serverTasks.map { if (it.id == taskId) it.copy(triggers = triggers) else it }
    }
    /** Tasks started, by id; the two for unwanted tracks finish at once. */
    val tasksStarted = mutableListOf<String>()
    override suspend fun startTask(taskId: String) {
        tasksStarted += taskId
        when (serverTasks.first { it.id == taskId }.key) {
            dev.nitrate.core.admin.TrackTasks.CHECK -> checkUnwanted()
            dev.nitrate.core.admin.TrackTasks.REMOVE -> if (unwantedTasks.allowed) removeUnwanted()
        }
        serverTasks = serverTasks.map { if (it.id == taskId) it.copy(lastResult = "Completed", lastRunEnded = "2026-11-12T09:30:00Z") else it }
    }
    override suspend fun activity(limit: Int) = listOf(
        dev.nitrate.core.admin.ActivityEntry(3, "Joe is playing Nitrate on Living room TV", null, "VideoPlayback", "2026-11-11T20:14:00Z", "Information"),
        dev.nitrate.core.admin.ActivityEntry(2, "Sam successfully authenticated", null, "AuthenticationSucceeded", "2026-11-11T19:02:00Z", "Information"),
        dev.nitrate.core.admin.ActivityEntry(1, "Generate trickplay images failed", "ffmpeg exited with code 1", "ScheduledTaskFailed", "2026-11-10T03:00:00Z", "Error"),
    )
    override suspend fun sessions() = listOf(
        dev.nitrate.core.admin.ServerSession("s1", "Joe", "Nitrate TV", "Living room TV", "d1", films[0], 2_100_000, false, "DirectPlay", "192.168.1.30", null, true, true),
        dev.nitrate.core.admin.ServerSession("s2", "Sam", "Jellyfin Web", "Firefox", "d2", null, null, false, null, "192.168.1.44", null, true, false),
    )
    /** The user's own controllable devices: the living-room TV, playing a film. */
    override suspend fun controllableSessions() = listOf(
        dev.nitrate.core.admin.ServerSession("s1", "Joe", "Nitrate TV", "Living room TV", "d1", films[0], 2_100_000, false, "DirectPlay", "192.168.1.30", null, true, true, userId = userId, audioIndex = 1, subtitleIndex = -1, volume = 60,
            supportedCommands = dev.nitrate.core.admin.GeneralCommand.NAVIGATION.map { it.wire } + dev.nitrate.core.admin.GeneralCommand.CHOOSING),
        dev.nitrate.core.admin.ServerSession("s3", "Joe", "Nitrate TV", "Bedroom TV", "d3", null, null, false, null, "192.168.1.31", null, true, true, userId = userId),
    )
    /** What the phone opened and typed on other devices, as "session:itemId" and "session:text". */
    val shownOn = mutableListOf<String>()
    val typedOn = mutableListOf<String>()
    val commandsSent = mutableListOf<String>()
    override suspend fun showOn(sessionId: String, item: MediaItem) { shownOn += "$sessionId:${item.id}" }
    override suspend fun typeOn(sessionId: String, text: String) { typedOn += "$sessionId:$text" }
    override suspend fun sendGeneralCommand(sessionId: String, command: dev.nitrate.core.admin.GeneralCommand) { commandsSent += "$sessionId:${command.wire}" }
    override val deviceId: String? get() = "fake-phone"

    /** A year of watching, for the stats screens. */
    override suspend fun watchHistory(max: Int): List<MediaItem> {
        fun at(month: Int, day: Int) = java.time.LocalDateTime.of(2026, month, day, 20, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun watched(item: MediaItem, month: Int, day: Int, plays: Int = 1, minutes: Int = 110, genres: List<String> = listOf("Drama")) =
            item.copy(runtimeMs = minutes * 60_000L, genres = genres, user = item.user.copy(played = true, lastPlayedMs = at(month, day), playCount = plays))
        return listOf(
            watched(films[0], 1, 12, plays = 3, genres = listOf("Drama", "Mystery")), watched(films[1], 3, 2, genres = listOf("Science Fiction")),
            watched(films[2], 7, 19, plays = 2, genres = listOf("Science Fiction")), watched(films[3], 11, 5, genres = listOf("Comedy")),
        ) + (1..14).map { n ->
            watched(MediaItem("e$n", "Episode $n", ItemKind.EPISODE, seriesId = "series-1", seriesName = "The Night Reel"), 2 + n % 8, n, minutes = 45, genres = listOf("Mystery"))
        } + (1..6).map { n ->
            watched(MediaItem("x$n", "Episode $n", ItemKind.EPISODE, seriesId = "series-2", seriesName = "Gate Weave"), 9, n, minutes = 30, genres = listOf("Comedy"))
        } + (1..5).map { n ->
            watched(MediaItem("t$n", "Song $n", ItemKind.AUDIO, artists = listOf(if (n < 4) "Iris Out" else "The Projectionists")), 5, n, plays = 12 - n, minutes = 4)
        }
    }

    /** What [recentEpisodes] returns; tests add to it. */
    var recent: List<MediaItem> = emptyList()
    override suspend fun recentEpisodes(limit: Int) = recent
    override suspend fun followedSeries() = setOf("series-1")
    override suspend fun watchedSeries() = setOf("series-1")
    override suspend fun switchAccount(key: String) = SessionState.VALID
    override suspend fun savedAccounts() = listOf(
        dev.nitrate.core.model.SavedAccount("home|joe", "http://192.168.1.20:8096", "Home", "user-1", "Joe", null),
        dev.nitrate.core.model.SavedAccount("home|sam", "http://192.168.1.20:8096", "Home", "user-2", "Sam", null),
        dev.nitrate.core.model.SavedAccount("home|kids", "http://192.168.1.20:8096", "Home", "user-3", "Kids", null),
        dev.nitrate.core.model.SavedAccount("cabin|joe", "https://cabin.example.net", "Cabin", "user-9", "Joe", null),
    )
    override val currentAccountKey: String? get() = "home|joe"
    /** A watch-together chat already under way; later requests wait (as the server's long poll would). */
    val chat = mutableListOf(
        dev.nitrate.core.companion.ChatMessage(1, "user-2", "sam", dev.nitrate.core.companion.ChatKind.TEXT, "Here we go. Popcorn ready?", 0, 0),
        dev.nitrate.core.companion.ChatMessage(2, "user-1", "nitrate", dev.nitrate.core.companion.ChatKind.REACTION, "🍿", 12_000, 0),
        dev.nitrate.core.companion.ChatMessage(3, "user-2", "sam", dev.nitrate.core.companion.ChatKind.TEXT, "This score is unreal", 754_000, 0),
        dev.nitrate.core.companion.ChatMessage(4, "user-3", "jo", dev.nitrate.core.companion.ChatKind.REACTION, "😱", 3_721_000, 0),
    )

    /** A small library for the playback overview: plays as it is, sound converted, picture converted, software decoded. */
    /** The letters the overview and health check were last asked for (null: everything). */
    val lettersAsked = mutableListOf<String?>()
    override suspend fun playbackSources(libraryId: String?, onProgress: (Int, Int) -> Unit, letter: String?): List<Pair<dev.nitrate.core.model.MediaItem, dev.nitrate.core.model.MediaSource>> {
        lettersAsked += letter
        fun v(codec: String, h: Int, bits: Int = 8, range: String = "SDR", profile: String? = null, fps: Float = 23.976f) =
            dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = codec, profile = profile, width = h * 16 / 9, height = h, bitDepth = bits, rangeType = range, frameRate = fps)
        fun a(codec: String, ch: Int = 6) = dev.nitrate.core.model.MediaStream(1, dev.nitrate.core.model.StreamKind.AUDIO, codec = codec, channels = ch, isDefault = true)
        fun src(vararg s: dev.nitrate.core.model.MediaStream, container: String = "mkv", bitrate: Int = 20_000_000) = dev.nitrate.core.model.MediaSource("s", container, bitrate, s.toList())
        fun movie(id: String, name: String, year: Int) = dev.nitrate.core.model.MediaItem(id, name, dev.nitrate.core.model.ItemKind.MOVIE, productionYear = year)
        fun ep(n: Int) = dev.nitrate.core.model.MediaItem("o-e$n", "Episode $n", dev.nitrate.core.model.ItemKind.EPISODE, seriesId = "o-show", seriesName = "Harbour Lights", seasonNumber = 1, indexNumber = n)
        val list = listOf(
            movie("o-1", "Northern Lights", 2021) to src(v("hevc", 2160, 10, "HDR10"), a("eac3"), bitrate = 72_000_000),
            movie("o-2", "Silver Screen", 2019) to src(v("h264", 1080), a("truehd", 8)),
            movie("o-3", "Gate Weave", 2024) to src(v("hevc", 1080, 10, profile = "Rext"), a("aac", 2)),
            movie("o-4", "Persistence", 2020) to src(v("vc1", 1080), a("dts"), container = "mkv"),
            movie("o-5", "Old Reel", 1987) to src(v("mpeg4", 480, fps = 25f), a("mp3", 2), container = "avi"),
        ).plus((1..3).map { ep(it) to src(v("h264", 1080, fps = 29.97f), a("ac3")) })
            .filter { letter == null || dev.nitrate.core.pages.Browse.letterOf(it.first.seriesName ?: it.first.name) == letter }
        onProgress(list.size, list.size)
        return list
    }

    /** A library with a few things to fix, for the library health screens. */
    override suspend fun healthScan(libraryId: String?, letter: String?): dev.nitrate.core.diagnostics.HealthScan {
        lettersAsked += letter
        fun streams(codec: String, audio: String = "aac", ranges: Set<String> = setOf("sdr")) =
            dev.nitrate.core.pages.StreamInfo(setOf(dev.nitrate.core.pages.VideoStreamInfo(codec, 8, ranges)), setOf(audio))
        val art = dev.nitrate.core.model.ItemImages(primary = "p", backdrops = listOf("b"))
        fun movie(id: String, name: String, year: Int, images: dev.nitrate.core.model.ItemImages = art) =
            dev.nitrate.core.model.MediaItem(id, name, dev.nitrate.core.model.ItemKind.MOVIE, productionYear = year, images = images)
        val show = dev.nitrate.core.model.MediaItem("h-show", "Harbour Lights", dev.nitrate.core.model.ItemKind.SERIES, productionYear = 2019, images = art, originalLanguage = "ja")
        val episodes = (1..10).map { dev.nitrate.core.model.MediaItem("h-e$it", "The Secret of Pier $it", dev.nitrate.core.model.ItemKind.EPISODE, seriesId = "h-show", seriesName = "Harbour Lights", seasonNumber = 2, indexNumber = it) }
        fun track(i: Int, kind: dev.nitrate.core.model.StreamKind, lang: String, title: String? = null, default: Boolean = false, forced: Boolean = false) =
            dev.nitrate.core.model.MediaStream(i, kind, language = lang, title = title, isDefault = default, isForced = forced)
        // Episodes 5–7: the full English track tagged forced, a real signs track beside it.
        val animeTracks = episodes.map { e ->
            val badlyTagged = (e.indexNumber ?: 0) in 5..7
            e to listOf(
                track(1, dev.nitrate.core.model.StreamKind.AUDIO, "jpn", default = true), track(2, dev.nitrate.core.model.StreamKind.AUDIO, "eng"),
                track(3, dev.nitrate.core.model.StreamKind.SUBTITLE, "eng", "English", default = !badlyTagged, forced = badlyTagged),
                track(4, dev.nitrate.core.model.StreamKind.SUBTITLE, "eng", "Signs"),
            )
        }
        return dev.nitrate.core.diagnostics.HealthScan(
            titles = listOf(
                movie("h-1", "Night Shift", 2021).let { dev.nitrate.core.diagnostics.HealthTitle(it, true, true, listOf(it to streams("h264"))) },
                movie("h-2", "Night Shift", 2021).let { dev.nitrate.core.diagnostics.HealthTitle(it, true, true, listOf(it to streams("hevc"))) },
                movie("h-3", "The Long Field", 2017, dev.nitrate.core.model.ItemImages(backdrops = listOf("b"))).let { dev.nitrate.core.diagnostics.HealthTitle(it, false, true, listOf(it to streams("av1"))) },
                movie("h-4", "home_movie_2004_final", 2004, dev.nitrate.core.model.ItemImages()).let { dev.nitrate.core.diagnostics.HealthTitle(it, false, false, listOf(it to streams("h264", audio = "truehd"))) },
                dev.nitrate.core.diagnostics.HealthTitle(show, true, true, episodes.mapIndexed { i, e -> e to streams(if (i < 4) "hevc" else "h264", ranges = if (i < 4) setOf("dovi") else setOf("sdr")) }, tracks = animeTracks),
            ).filter { letter == null || dev.nitrate.core.pages.Browse.letterOf(it.item.name) == letter },
            missingEpisodes = listOf(2, 5).map { n ->
                dev.nitrate.core.model.MediaItem("h-m$n", "Missing $n", dev.nitrate.core.model.ItemKind.EPISODE, seriesId = "h-show", seriesName = "Harbour Lights", seasonNumber = 1, indexNumber = n)
            },
        )
    }

    val houseChannels = mutableListOf(
        dev.nitrate.core.channels.HouseChannel(
            "c1", "Comfort TV", 3,
            listOf(dev.nitrate.core.channels.ChannelSource(dev.nitrate.core.channels.SourceKind.SERIES, "series-1", "The Long Night"), dev.nitrate.core.channels.ChannelSource(dev.nitrate.core.channels.SourceKind.ITEM, "m1", "Northern Lights", shuffle = true)),
            blocks = listOf(dev.nitrate.core.channels.ChannelBlock("Saturday cartoons", listOf(6), 480, 600, listOf(dev.nitrate.core.channels.ChannelSource(dev.nitrate.core.channels.SourceKind.SERIES, "series-1", "The Long Night")))),
        ),
        dev.nitrate.core.channels.HouseChannel("c2", "Movie Night", 7, listOf(dev.nitrate.core.channels.ChannelSource(dev.nitrate.core.channels.SourceKind.LIBRARY, "lib-movies", "Movies")), everyone = false, users = listOf("user-1")),
    )
    override suspend fun houseChannels() = houseChannels.toList()
    override suspend fun channelGuide(fromMs: Long, toMs: Long) = houseChannels.mapIndexed { c, ch ->
        val now = System.currentTimeMillis()
        val base = now - now % (30 * 60_000L) - c * 15 * 60_000L
        val titles = if (c == 0) listOf("The Long Night" to null, "Northern Lights" to "2019", "The Long Night" to null, "Northern Lights" to "2019", "The Long Night" to null)
        else listOf("Northern Lights" to "2019", "Harbour" to "2021", "Glass Coast" to "2018")
        val lengths = if (c == 0) listOf(30, 60, 30, 60, 30) else listOf(105, 95, 120)
        var t = base
        dev.nitrate.core.channels.ChannelGuide(ch, titles.mapIndexed { i, (title, sub) ->
            val start = t
            t += lengths[i] * 60_000L
            dev.nitrate.core.channels.ChannelProgram("ep-$i", start, t, title, sub, if (sub == null) "Series" else "Movie", null, i != 3)
        })
    }
    override suspend fun tuneChannel(channelId: String, count: Int, fromMs: Long?) = channelGuide(0, 0).first { it.channel.id == channelId }.programs.filter { fromMs == null || it.endMs > fromMs }
    var automaticChannels: Boolean? = true
    override suspend fun automaticChannels() = automaticChannels
    override suspend fun setAutomaticChannels(on: Boolean) { automaticChannels = on }
    val onChannels = mutableListOf<Pair<String, dev.nitrate.core.model.UserState>>()
    override suspend fun keepChannelState(itemId: String, before: dev.nitrate.core.model.UserState) { onChannels += itemId to before }
    override suspend fun saveChannel(channel: dev.nitrate.core.channels.HouseChannel, startOver: Boolean) = channel
    var partnerInfo = dev.nitrate.core.partners.PartnersInfo(
        groups = listOf(
            dev.nitrate.core.partners.WatchGroup("g1", "series-1", "The Night Reel", listOf(dev.nitrate.core.writing.UserRef("user-2", "Will")), 0),
            dev.nitrate.core.partners.WatchGroup("g2", "series-1", "The Night Reel", listOf(dev.nitrate.core.writing.UserRef("user-4", "Frank"), dev.nitrate.core.writing.UserRef("user-5", "Tommy"), dev.nitrate.core.writing.UserRef("user-6", "Jane")), 0),
        ),
        incoming = listOf(dev.nitrate.core.partners.IncomingRequest("rq1", "user-3", "Jessica", "series-1", "The Night Reel", "g9", listOf("Jessica", "Lee"), 0)),
        outgoing = listOf(dev.nitrate.core.partners.OutgoingRequest("rq2", "kim", "series-1", "The Night Reel", null, 0)),
    )
    override suspend fun partners() = partnerInfo
    override suspend fun removeGroupTitle(groupId: String, titleId: String) {
        partnerInfo = partnerInfo.copy(groups = partnerInfo.groups.filterNot { it.id == groupId })
    }
    override suspend fun renameGroup(groupId: String, name: String) {
        partnerInfo = partnerInfo.copy(groups = partnerInfo.groups.map { if (it.id.substringBefore('~') == groupId.substringBefore('~')) it.copy(name = name) else it })
    }

    /** Asked of the group: waiting for the others' votes. */
    override suspend fun proposeSchedule(groupId: String, schedule: dev.nitrate.core.partners.GroupSchedule) {
        val asked = dev.nitrate.core.partners.ScheduleChange("change-1", "You", schedule, yes = listOf("You"), no = emptyList(), voted = true, atMs = 0)
        partnerInfo = partnerInfo.copy(groups = partnerInfo.groups.map { if (it.id.substringBefore('~') == groupId.substringBefore('~')) it.copy(pending = asked) else it })
    }

    /** Invites sent ("waiting", as the server always says). */
    val asked = mutableListOf<dev.nitrate.core.partners.OutgoingRequest>()
    override suspend fun askPartner(
        toUserId: String?, toName: String?, seriesId: String, seriesName: String, groupId: String?,
        schedule: dev.nitrate.core.partners.GroupSchedule?, titles: List<dev.nitrate.core.partners.GroupTitle>?, batch: String?,
    ) = dev.nitrate.core.partners.OutgoingRequest("rq-${asked.size + 10}", toName ?: toUserId.orEmpty(), seriesId, seriesName, groupId, 0).also { asked += it }

    /** The Live Group Session the session calls answer with (null: none going). */
    var watchSessionState: dev.nitrate.core.partners.GroupWatchSession? = null
    override suspend fun watchSessions() = listOfNotNull(watchSessionState)
    override suspend fun startWatchSession(groupId: String, itemId: String, startMs: Long) =
        dev.nitrate.core.partners.SessionJoin(watchSessionState ?: sampleSession(groupId = groupId, itemId = itemId, startMs = startMs).also { watchSessionState = it }, startMs, true)
    override suspend fun watchSession(sessionId: String) = watchSessionState ?: error("No such Live Group Session")
    override suspend fun joinWatchSession(sessionId: String, fromStart: Boolean): dev.nitrate.core.partners.SessionJoin {
        val s = watchSessionState ?: error("No such Live Group Session")
        return dev.nitrate.core.partners.SessionJoin(s.copy(joined = true), if (s.startsTogether) s.startMs else if (fromStart) 0 else s.positionMs, s.startsTogether)
    }
    override suspend fun startWatchSessionNow(sessionId: String) = watchSessionState ?: error("No such Live Group Session")
    override suspend fun reportWatchSession(sessionId: String, positionMs: Long, paused: Boolean, event: String?, program: Int) = watchSessionState ?: error("No such Live Group Session")
    /** The programs a channel's session goes through, after the first. */
    var nextPrograms: List<String> = emptyList()
    override suspend fun startChannelSession(groupId: String, channelId: String): dev.nitrate.core.partners.SessionJoin {
        val s = watchSessionState ?: sampleChannelSession(channelId, groupId, joined = true, startedByMe = true).also { watchSessionState = it }
        return dev.nitrate.core.partners.SessionJoin(s.copy(joined = true), s.positionMs, false)
    }
    override suspend fun nextInWatchSession(sessionId: String, program: Int): dev.nitrate.core.partners.SessionJoin {
        val s = watchSessionState ?: error("No such Live Group Session")
        // One that can go on with another of the group's titles: to be chosen (nothing to choose: out of it).
        if (s.channelId == null && program == s.program) {
            val asked = s.copy(joined = continueWith.isNotEmpty(), choosing = dev.nitrate.core.partners.SessionChoosing(System.currentTimeMillis() + chooseForMs, continueWith).takeIf { continueWith.isNotEmpty() })
            watchSessionState = asked
            return dev.nitrate.core.partners.SessionJoin(asked, 0, false)
        }
        if (program < s.program) return dev.nitrate.core.partners.SessionJoin(s.copy(joined = true), s.startMs, true)
        val item = nextPrograms.getOrNull(program) ?: return dev.nitrate.core.partners.SessionJoin(s.copy(joined = false), 0, false)
        val on = s.copy(itemId = item, program = program + 1, state = dev.nitrate.core.partners.GroupWatchSession.WAITING, startAtMs = null, startMs = 0, positionMs = 0)
        watchSessionState = on
        return dev.nitrate.core.partners.SessionJoin(on.copy(joined = true), 0, true)
    }

    /** What a session of a group with several titles can go on with, and for how long there is to choose. */
    var continueWith: List<dev.nitrate.core.partners.SessionOption> = emptyList()
    var chooseForMs = 60_000L
    fun sampleOptions() = listOf(
        dev.nitrate.core.partners.SessionOption("g1~s1", "s1", "The Night Reel", "s1e3", "S1:E3"),
        dev.nitrate.core.partners.SessionOption("g1~m1", "m1", "Nitrate", "m1", "Nitrate"),
    )
    override suspend fun continueWatchSession(sessionId: String, program: Int, runId: String): dev.nitrate.core.partners.SessionJoin {
        val s = watchSessionState ?: error("No such Live Group Session")
        if (program == s.program) {
            val o = continueWith.first { it.runId == runId }
            watchSessionState = s.copy(
                itemId = o.partId, runId = o.runId, title = o.title, partLabel = o.partLabel, program = program + 1, choosing = null, joined = true,
                state = dev.nitrate.core.partners.GroupWatchSession.WAITING, startAtMs = null, startMs = 0, positionMs = 0,
            )
        }
        return dev.nitrate.core.partners.SessionJoin(watchSessionState!!, 0, true)
    }

    /** The titles chosen for a group's next session, by the group's id for each. */
    val sessionTitlesChosen = mutableListOf<String>()
    override suspend fun partyTitle(groupId: String): dev.nitrate.core.partners.WatchParty? {
        sessionTitlesChosen += groupId
        val info = partners()
        val group = info.groups.first { it.id == groupId }
        return group.party?.copy(runId = groupId, playsTitle = group.seriesName, partLabel = group.seriesName, chosenBy = "Me", chosenByMe = true)
    }

    /** Will's group on a channel, ten minutes into The Night Reel. */
    fun sampleChannelSession(channelId: String = "c1", groupId: String = "g1", joined: Boolean = false, startedByMe: Boolean = false) =
        sampleSession(positionMs = 600_000, groupId = groupId, joined = joined, startedByMe = startedByMe)
            .copy(channelId = channelId, title = houseChannels.first { it.id == channelId }.name, partLabel = "The Night Reel")
    override suspend fun leaveWatchSession(sessionId: String) {}
    override suspend fun endWatchSession(sessionId: String) { watchSessionState = null }

    /**
     * A sample Live Group Session of Will's group on S1:E2 of The Night Reel, started by Will:
     * [state] playing (Will at [positionMs], the server's clock now) or gathering.
     */
    fun sampleSession(
        state: String = dev.nitrate.core.partners.GroupWatchSession.PLAYING,
        positionMs: Long = 0,
        groupId: String = "g1",
        itemId: String = "s1e2",
        startMs: Long = 0,
        joined: Boolean = false,
        startedByMe: Boolean = false,
    ): dev.nitrate.core.partners.GroupWatchSession {
        val now = System.currentTimeMillis()
        val members = listOfNotNull(
            dev.nitrate.core.partners.SessionMember("user-2", "Will", false, positionMs, leader = !startedByMe),
            dev.nitrate.core.partners.SessionMember("user-1", "Me", true, positionMs, leader = startedByMe).takeIf { joined || startedByMe },
        )
        return dev.nitrate.core.partners.GroupWatchSession(
            "ws1", groupId, itemId, "S1:E2", "The Night Reel", if (startedByMe) "Me" else "Will", startedByMe, state,
            if (state == dev.nitrate.core.partners.GroupWatchSession.WAITING) null else now - positionMs, startMs, positionMs, false, now + 60_000,
            members, joined || startedByMe, now,
        )
    }

    /** What [watchParty] answers (one quick look, as a phone's reminder takes). */
    var watchPartyState: dev.nitrate.core.partners.WatchParty? = null
    override suspend fun watchParty(groupId: String) = watchPartyState?.takeIf { it.groupId == groupId }

    /** A sample watch party reminder: Tommy and Suzy, 8:15 after Suzy's +15, S1:E4. */
    /** Sam asking the group to go weekly with Together on ([done]: how it went, with [outcome]). */
    fun sampleScheduleNews(done: Boolean = false, outcome: String = dev.nitrate.core.partners.ScheduleNews.PASSED) = dev.nitrate.core.partners.ScheduleNews(
        if (done) dev.nitrate.core.partners.ScheduleNews.DONE else dev.nitrate.core.partners.ScheduleNews.ASK, "g2", "c1",
        listOf("The Night Reel", "Nitrate"), listOf("Sam"), "Sam", false,
        dev.nitrate.core.partners.GroupSchedule(dev.nitrate.core.partners.GroupSchedule.WEEKLY, day = 4, hour = 19, together = true),
        outcome = if (done) outcome else null,
    )

    fun sampleSchedulePrompt(done: Boolean = false) = dev.nitrate.core.partners.SchedulePrompt.of(sampleScheduleNews(done))!!

    fun samplePartyPrompt(easy: Boolean = false): dev.nitrate.core.partners.PartyPrompt {
        val at = java.time.Instant.parse("2026-11-19T20:00:00Z").toEpochMilli()
        val party = dev.nitrate.core.partners.WatchParty(
            "g2", at, at + 15 * 60_000, partLabel = "S1:E4", canPushBack = true,
            delays = listOf(dev.nitrate.core.partners.PartyDelay("Suzy", 15, false)),
        )
        val news = dev.nitrate.core.partners.PartyNews(dev.nitrate.core.partners.PartyNews.REMINDER, "g2", "The Night Reel", listOf("Tommy", "Suzy"), null, false, 0, party)
        return dev.nitrate.core.partners.PartyPrompt.of(news, easy)!!
    }
    /** Its time has come: the user has watched what it plays, Will hasn't. */
    fun sampleStartPrompt(): dev.nitrate.core.partners.PartyPrompt {
        val at = java.time.Instant.parse("2026-11-19T20:15:00Z").toEpochMilli()
        val party = dev.nitrate.core.partners.WatchParty("g1", at, at, partId = "m1", partLabel = "Nitrate", seen = true, notSeenBy = listOf("Will"))
        val news = dev.nitrate.core.partners.PartyNews(dev.nitrate.core.partners.PartyNews.START, "g1", "Sunday Movie Night", listOf("Will"), null, false, 0, party)
        return dev.nitrate.core.partners.PartyPrompt.of(news, canChoose = true)!!
    }

    /** What a session could play instead: an episode, the film it plays now, and one everyone has watched. */
    fun sampleParts() = listOf(
        dev.nitrate.core.partners.PartyOption("g1~s1", "series-1", "The Night Reel", "s1e3", "S1:E3"),
        dev.nitrate.core.partners.PartyOption("g1~b1", "b1", "Films", "m1", "Nitrate", plays = true),
        dev.nitrate.core.partners.PartyOption("g1~b1", "b1", "Films", "m2", "Safety Film", seen = true),
    )
    override suspend fun privacy() = dev.nitrate.core.partners.Privacy(isPrivate = false, byAdmin = false)

    /** What the watch-group setup offers before anything is typed. */
    override suspend fun recentlyWatched(limit: Int): List<MediaItem> = listOfNotNull(runCatching { getItem("series-1") }.getOrNull(), runCatching { getItem("m1") }.getOrNull())

    /** What was marked for groups ("[g1] [e1]" per call), for tests. */
    val groupMarks = mutableListOf<String>()

    override suspend fun markForGroups(groupIds: List<String>, itemIds: List<String>, watched: Boolean): List<String> {
        groupMarks += "$groupIds $itemIds" + if (watched) "" else " unwatched"
        return groupIds
    }
    /** Where everyone in group g2 is in The Night Reel (with `groupconversation`): the user and Frank through S2 E3, Tommy through S2 E5. */
    override suspend fun groupStandings(): Map<String, dev.nitrate.core.partners.KeepUp> {
        // Only for the group page's tests: Home's rows read standings too.
        if ("groupconversation" !in companionFeatures) return emptyMap()
        val order = allEpisodes("series-1").filter { it.seasonNumber != 0 && it.indexNumber != null }.map { it.id }
        val upTo = { last: String -> order.take(order.indexOf(last) + 1).toSet() }
        return mapOf(
            "series-1" to dev.nitrate.core.partners.KeepUp(
                "series-1", order, upTo("s2e3"),
                listOf(
                    dev.nitrate.core.partners.PartnerProgress("g2", "user-4", "Frank", upTo("s2e3"), "S2 E3", "s2e4"),
                    dev.nitrate.core.partners.PartnerProgress("g2", "user-5", "Tommy", upTo("s2e5"), "S2 E5", "s2e6"),
                    dev.nitrate.core.partners.PartnerProgress("g2", "user-6", "Jane", emptySet(), null, null),
                ),
                own = mapOf("g2" to upTo("s2e3")),
            ),
        )
    }

    /** Messages written between episodes on group pages (`writeToGroup`), newest last. */
    val groupMessages = mutableListOf<dev.nitrate.core.companion.TimelineNote>()

    /** Group g2's conversation on The Night Reel (with `groupconversation`): some watched, one between episodes, some further on. */
    override suspend fun groupConversation(groupId: String, titleId: String, threadId: String?): dev.nitrate.core.companion.GroupConversation? {
        if ("groupconversation" !in companionFeatures) return null
        val at = 1_795_554_000_000L
        fun n(id: String, who: String, name: String, item: String, pos: Long, text: String, ago: Int) =
            dev.nitrate.core.companion.TimelineNote(id, who, name, item, pos, dev.nitrate.core.companion.ChatKind.TEXT, text, listOf(groupId), at - ago * 3_600_000L)
        val notes = if (groupId != "g2") emptyList() else listOf(
            n("c1", "user-4", "Frank", "s2e2", 1_200_000, "The booth scene again. Lovely.", 50),
            n("c2", "user-1", "Me", "s2e3", 600_000, "I did not see that coming.", 26),
            n("c3", "user-5", "Tommy", "series-1", -1, "Thursday at eight again? I can do the snacks.", 5),
            n("c4", "user-4", "Frank", "s2e3", 2_400_000, "That ending!", 2).copy(
                reactions = listOf(
                    dev.nitrate.core.companion.NoteReaction("user-5", "Tommy", emoji(0x1F62E)),
                    dev.nitrate.core.companion.NoteReaction("user-1", "Me", emoji(0x1F62E)),
                    dev.nitrate.core.companion.NoteReaction("user-5", "Tommy", emoji(0x1F525)),
                ),
            ),
            n("c7", "user-5", "Tommy", "series-1", -1, "Same. I gasped.", 1).copy(replyTo = "c4"),
            n("c5", "user-5", "Tommy", "s2e4", 900_000, "Spoiler for later", 1),
            n("c6", "user-5", "Tommy", "s2e5", 300_000, "Spoiler for later", 1),
        ).map { note -> reactionsLeft[note.id]?.let { note.copy(reactions = note.reactions + it) } ?: note } + groupMessages
        return dev.nitrate.core.companion.GroupConversation("t-g2", at - 60 * 3_600_000L, true, emptyList(), notes, readUpToMs = at - 10 * 3_600_000L)
    }

    private fun emoji(code: Int) = String(Character.toChars(code))

    override suspend fun writeToGroup(groupId: String, titleId: String, kind: dev.nitrate.core.companion.ChatKind, text: String, replyTo: dev.nitrate.core.companion.TimelineNote?) =
        dev.nitrate.core.companion.TimelineNote("w${groupMessages.size}", userId, "Me", titleId, -1, kind, text, listOf(groupId), System.currentTimeMillis(), replyTo = replyTo?.id)
            .also { groupMessages += it }

    /** Reactions left in tests (`react`), by message. */
    val reactionsLeft = mutableMapOf<String, List<dev.nitrate.core.companion.NoteReaction>>()

    override suspend fun react(note: dev.nitrate.core.companion.TimelineNote, emoji: String, on: Boolean): dev.nitrate.core.companion.TimelineNote {
        val mine = dev.nitrate.core.companion.NoteReaction(userId, "Me", emoji)
        reactionsLeft[note.id] = reactionsLeft[note.id].orEmpty().filterNot { it.userId == userId && it.emoji == emoji } + listOfNotNull(mine.takeIf { on })
        return note.copy(reactions = note.reactions.filterNot { it.userId == userId && it.emoji == emoji } + listOfNotNull(mine.takeIf { on }))
    }

    override suspend fun partnerPeople() = listOf(dev.nitrate.core.writing.UserRef("user-2", "Will"), dev.nitrate.core.writing.UserRef("user-3", "Jessica"))
    override suspend fun partnerProgress(seriesId: String) =
        if (seriesId == "series-1") listOf(
            dev.nitrate.core.partners.PartnerProgress("g1", "user-2", "Will", emptySet(), "S1 E1", null),
            dev.nitrate.core.partners.PartnerProgress("g2", "user-4", "Frank", emptySet(), "S2 E3", null),
            dev.nitrate.core.partners.PartnerProgress("g2", "user-5", "Tommy", emptySet(), "S2 E1", null),
            dev.nitrate.core.partners.PartnerProgress("g2", "user-6", "Jane", emptySet(), null, null),
        ) else emptyList()
    /** With pictures to flip through in Catch up, and what's said in them. */
    var catchUpPictures = false
    override suspend fun trickplay(itemId: String, mediaSourceId: String?) =
        dev.nitrate.core.model.TrickplayInfo(width = 320, height = 180, tileColumns = 2, tileRows = 2, thumbnailCount = 1_000, intervalMs = 10_000).takeIf { catchUpPictures }
    override suspend fun titleLines(itemId: String, language: String?) = if (!catchUpPictures) null else listOf(
        "Somebody changed the last reel.", "You heard that too, didn't you?", "The booth has been locked since Friday.", "Then who's running the projector?",
        "He knows we're here.", "I don't think the film ends the way you remember.", "Turn the lights on. Turn them all on.",
    ).let { said -> (0 until 60).map { i -> dev.nitrate.core.playback.Cue(i * 63_000L + 20_000, i * 63_000L + 23_000, said[i % said.size]) } }

    /** The next episode of The Night Reel, for Catch up: six weeks after the one before it was watched. */
    suspend fun catchUpNext(): MediaItem = allEpisodes("series-1").first { !it.user.played }
    override suspend fun sendDeviceSummary(summary: dev.nitrate.core.playback.DeviceSummary) = Unit

    /** Client logs sent (Jellyfin Dashboard → Logs), newest last. */
    val clientLogs = mutableListOf<String>()
    override suspend fun sendClientLog(text: String): String { clientLogs += text; return "upload_nitrate_${clientLogs.size}.log" }

    /** Problem reports kept (Companion `reports`), newest last. */
    val problemReportsKept = mutableListOf<dev.nitrate.core.diagnostics.FiledReport>()
    override suspend fun sendProblemReport(post: dev.nitrate.core.diagnostics.ProblemReportPost): String {
        problemReportsKept += dev.nitrate.core.diagnostics.FiledReport(
            dev.nitrate.core.diagnostics.ProblemReportSummary(post.number, "Joe", post.deviceName, post.app, System.currentTimeMillis(), post.crash, post.note),
            post.text,
            "[2026-12-05 07:35:28.991 -05:00] [WRN] WS \"192.168.0.105\" error receiving data: The remote party closed the WebSocket connection without completing the close handshake.",
        )
        return post.number
    }
    override suspend fun problemReports() = problemReportsKept.map { it.summary }.reversed()
    override suspend fun problemReport(number: String): dev.nitrate.core.diagnostics.FiledReport {
        val i = problemReportsKept.indexOfFirst { it.summary.number == number }.takeIf { it >= 0 } ?: error("No report $number")
        problemReportsKept[i] = problemReportsKept[i].copy(summary = problemReportsKept[i].summary.copy(read = true))
        return problemReportsKept[i]
    }
    override suspend fun forgetProblemReport(number: String) { problemReportsKept.removeAll { it.summary.number == number } }
    override suspend fun forgetHouseholdDevice(userId: String, deviceId: String) = Unit
    /** What airs from today (UTC): one of a followed show today, two in a run later, one of a show that isn't followed. */
    override suspend fun comingUp(days: Int, from: Long?): List<dev.nitrate.core.comingup.UpcomingEpisode> {
        val today = System.currentTimeMillis().let { it - it % 86_400_000L }
        fun ep(n: Int, day: Int, show: MediaItem = series, name: String = "Episode title $n") = episode(4, n, false)
            .copy(id = "${show.id}-up$n", name = name, seriesId = show.id, seriesName = show.name, premiereDateMs = today + day * 86_400_000L, isMissing = true)
        return listOf(ep(1, 0) to true, ep(2, 5) to true, ep(3, 5) to true, ep(9, 1, series.copy(id = "series-9", name = "Harbour Lights")) to false)
            .map { (e, f) -> dev.nitrate.core.comingup.UpcomingEpisode(e, f, if (f) dev.nitrate.core.words.Clock(21, 0) else null) }
    }

    /** A household's evenings, more at weekends; the last days ending today (UTC). */
    var serverStatsAsked = 0
    override suspend fun serverStats(days: Int): dev.nitrate.core.stats.ServerStats {
        serverStatsAsked = days
        val hour = 3_600_000L
        val today = System.currentTimeMillis() / 86_400_000L
        val from = today - (if (days == 0) 500 else days) + 1
        val byDay = (from..today).associateWith { d -> if (d % 11 == 0L) 0L else (2 + (d * 7 % 5) + (if ((d + 3) % 7 >= 5) 4 else 0)) * hour }.filterValues { it > 0 }
        val hours = List(168) { i -> val h = i % 24; val end = if (i / 24 >= 5) 2L else 1L; when { h in 19..22 -> (h - 17) * end * hour; h in 12..18 -> end * hour / 2; else -> 0L } }
        return dev.nitrate.core.stats.ServerStats(
            from, today, 1_520_121_600_000, byDay.values.sum(), byDay.size * 3, 5, 4, today - 2, byDay, hours,
            listOf(
                dev.nitrate.core.stats.StatsTitle("series-1", "The Night Reel", ItemKind.SERIES, 42 * hour, 2),
                dev.nitrate.core.stats.StatsTitle("m2", "Silver Screen", ItemKind.MOVIE, 9 * hour, 4),
                dev.nitrate.core.stats.StatsTitle(null, "Gate Weave", ItemKind.MOVIE, 4 * hour, 2),
            ),
            if (days == 0) null else dev.nitrate.core.stats.StatsBefore(byDay.values.sum() * 4 / 5, 1, 1),
        )
    }

    override suspend fun libraryUse(): dev.nitrate.core.stats.LibraryUse {
        val gb = 1_000_000_000L
        fun line(id: String?, name: String, titles: Int, recent: Int, earlier: Int, size: Long) =
            dev.nitrate.core.stats.UseLine(id, name, titles, recent, earlier, titles - recent - earlier, titles * size * gb, (titles - recent - earlier) * size * gb)
        return dev.nitrate.core.stats.LibraryUse(
            listOf(line("lib-1", "Films", 412, 124, 113, 9), line("lib-2", "Shows", 86, 41, 27, 48)),
            listOf(line(null, "Drama", 210, 98, 60, 8), line(null, "Comedy", 140, 77, 34, 6), line(null, "Western", 38, 0, 6, 7), line(null, "Documentary", 52, 5, 9, 5)),
            listOf(dev.nitrate.core.stats.AdditionsLine(ItemKind.MOVIE, 48, 19, 7, 22), dev.nitrate.core.stats.AdditionsLine(ItemKind.SERIES, 9, 6, 1, 2)),
            1_520_121_600_000,
            listOf(dev.nitrate.core.stats.StoppedShow("series-1", "The Night Reel", 4, 3, 5, 62), dev.nitrate.core.stats.StoppedShow("series-2", "Gate Weave", 2, 2, 11, 24)),
        )
    }

    override suspend fun groupStats(groupId: String) = dev.nitrate.core.stats.GroupStats(
        sinceMs = 1_520_121_600_000, parts = 38, watchedMs = 29 * 3_600_000L, together = 24, togetherMs = 18 * 3_600_000L, togetherDays = 15, weekday = 5,
        titles = listOf(
            dev.nitrate.core.stats.GroupTitleStats("series-1", "The Night Reel", 24, 12, 7),
            dev.nitrate.core.stats.GroupTitleStats("m1", "Nitrate", 1, 1, 0),
        ),
        people = listOf(
            dev.nitrate.core.stats.GroupPersonStats("user-5", "Tommy", 38), dev.nitrate.core.stats.GroupPersonStats(null, "sam", 31),
            dev.nitrate.core.stats.GroupPersonStats("user-4", "Frank", 26), dev.nitrate.core.stats.GroupPersonStats("user-6", "Jane", 13),
        ),
    )

    var playbackStatsAsked = 0
    override suspend fun playbackStats(days: Int): dev.nitrate.core.stats.PlaybackStats {
        playbackStatsAsked = days
        fun line(kind: dev.nitrate.core.stats.PlayLineKind, name: String?, asIs: Int, light: Int, heavy: Int, range: String? = null, uhd: Boolean = false) =
            dev.nitrate.core.stats.PlayLine(kind, name, range, uhd, asIs + light + heavy, asIs, light, heavy)
        val app = dev.nitrate.core.stats.PlayLineKind.APP
        val video = dev.nitrate.core.stats.PlayLineKind.VIDEO
        val audio = dev.nitrate.core.stats.PlayLineKind.AUDIO
        return dev.nitrate.core.stats.PlaybackStats(
            1_520_121_600_000, 120, 86, 9, 11, 14, 10, 3, System.currentTimeMillis() / 86_400_000L - 2,
            listOf("AudioCodecNotSupported" to 13, "VideoCodecNotSupported" to 8, "SubtitleCodecNotSupported" to 5, "ContainerNotSupported" to 4).map { (r, n) -> dev.nitrate.core.stats.PlayReason(r, n) },
            listOf(line(app, "Nitrate", 74, 8, 3), line(app, "Jellyfin Web", 12, 12, 11)),
            listOf(line(video, "h264", 48, 10, 2), line(video, "hevc", 26, 7, 6, "DOVI", true), line(video, "hevc", 12, 3, 6, "HDR10")),
            listOf(line(audio, "eac3", 60, 0, 6), line(audio, "dts", 20, 0, 14), line(audio, "aac", 20, 0, 0)),
        )
    }

    /** Unwanted tracks: the rules saved, and the dry run (null: none yet; [startTrackDryRun] finishes one at once). */
    var unwantedRules = dev.nitrate.core.admin.TrackRules(always = listOf("eng"))
    var unwantedRun: dev.nitrate.core.admin.TrackDryRun? = null
    override suspend fun trackRules() = unwantedRules
    override suspend fun saveTrackRules(rules: dev.nitrate.core.admin.TrackRules) {
        if (rules != unwantedRules) unwantedRun = unwantedRun?.copy(rulesChanged = true)
        unwantedRules = rules
    }
    private fun unwantedPlans(): List<dev.nitrate.core.admin.FilePlan> {
        fun track(i: Int, audio: Boolean, language: String?, codec: String, why: String, remove: Boolean = false, name: String? = null, bytes: Long? = null, sdh: Boolean = false) =
            dev.nitrate.core.admin.TrackVerdict(dev.nitrate.core.admin.FileTrack(i, audio, language, name, codec, sdh = sdh, bytes = bytes), remove, why)
        val tracks = listOf(
            track(1, true, "jpn", "truehd", "original"),
            track(2, true, "eng", "eac3", "server"),
            track(3, true, "fra", "ac3", "other_language", remove = true, bytes = 480_000_000),
            track(4, false, "eng", "S_HDMV/PGS", "server", name = "English (SDH)", sdh = true),
            track(5, false, "ces", "hdmv_pgs_subtitle", "other_language", remove = true),
        )
        return listOf(
            dev.nitrate.core.admin.FilePlan("m2", "Silver Screen", 2019, state = "change", bytes = 71_000_000_000, tracks = tracks, freedBytes = 480_000_000, removed = 2),
            dev.nitrate.core.admin.FilePlan("e1", "The Night Reel", season = 2, episode = 5, state = "linked", tracks = tracks, freedBytes = 480_000_000, removed = 2),
            dev.nitrate.core.admin.FilePlan("m3", "Gate Weave", 2024, state = "unsure", note = dev.nitrate.core.companion.SaidDto("unwanted_original_unknown"), tracks = tracks.map { if (it.remove) it.copy(remove = false, why = "unsure") else it }),
        )
    }
    override suspend fun previewUnwantedTracks(itemId: String) = if (itemId.startsWith("season")) unwantedPlans().filter { it.season != null }.flatMap { p -> (1..3).map { p.copy(itemId = "e$it", episode = it) } } else unwantedPlans().take(1).map { it.copy(itemId = itemId) }
    var unwantedTasks = dev.nitrate.core.admin.TrackTasks(newest = 25)
    override suspend fun trackTasks() = unwantedTasks
    override suspend fun saveTrackTasks(tasks: dev.nitrate.core.admin.TrackTasks) {
        if (tasks.copy(allowed = unwantedTasks.allowed) != unwantedTasks) unwantedRun = unwantedRun?.copy(rulesChanged = true)
        unwantedTasks = tasks
    }
    /** The check task has run, and finished at once. */
    fun checkUnwanted() {
        unwantedRun = dev.nitrate.core.admin.TrackDryRun(startedAt = 1, total = 40, done = 40, counts = dev.nitrate.core.admin.DryRunCounts(1, 37, 1, 1, 0, 4, 960_000_000, 2), files = unwantedPlans())
    }
    override suspend fun trackDryRun(state: dev.nitrate.core.admin.PlanState?, start: Int, limit: Int) =
        unwantedRun?.let { r -> r.copy(files = r.files.filter { state == null || it.planState == state }.drop(start).take(limit)) }
    /** Files that had tracks removed. */
    var unwantedRemovals = dev.nitrate.core.admin.TrackRemovals()
    override suspend fun trackRemovals() = unwantedRemovals
    /** The removal task has run, and finished at once. */
    fun removeUnwanted() {
        val plan = unwantedPlans().first()
        val left = dev.nitrate.core.admin.LeftAlone("m4", "Persistence", 2020, note = dev.nitrate.core.companion.SaidDto("unwanted_playing"))
        unwantedRemovals = dev.nitrate.core.admin.TrackRemovals(
            dev.nitrate.core.admin.RemovalRun(total = 2, done = 2, changed = 1, left = listOf(left), test = "passed"),
            changed = listOf(dev.nitrate.core.admin.TrackRemoval("r1", plan.itemId, plan.name, plan.year, tracks = plan.tracks.filter { it.remove }.map { it.track }, freedBytes = 480_000_000, keptUntil = System.currentTimeMillis() + 2 * 86_400_000L, state = "kept")),
            space = unwantedRemovals.space, keptBytes = 482_000_000,
        )
        unwantedRun = unwantedRun?.let { r -> r.copy(counts = r.counts.copy(change = 0, nothing = r.counts.nothing + 1, tracks = 2, freedBytes = 480_000_000, unknownSizes = 1), files = r.files.filter { it.state != "change" }) }
    }
    override suspend fun undoTrackRemoval(id: String): dev.nitrate.core.admin.TrackRemovals {
        unwantedRemovals = unwantedRemovals.copy(changed = unwantedRemovals.changed.map { if (it.id == id) it.copy(state = "undone") else it }, keptBytes = 0)
        return unwantedRemovals
    }
    override suspend fun saveTrackSpace(space: dev.nitrate.core.admin.TrackSpace): dev.nitrate.core.admin.TrackRemovals {
        unwantedRemovals = unwantedRemovals.copy(space = space)
        return unwantedRemovals
    }
    override suspend fun deleteRemovedTracks(): dev.nitrate.core.admin.TrackRemovals {
        unwantedRemovals = unwantedRemovals.copy(changed = unwantedRemovals.changed.map { it.copy(state = "deleted") }, keptBytes = 0)
        return unwantedRemovals
    }

    /** Titles deleted by [deleteForSpace], and why it refuses (null: it doesn't). */
    val deletedForSpace = mutableListOf<String>()
    var spaceRefusal: dev.nitrate.core.words.Words? = null
    override suspend fun spaceOverview(ask: dev.nitrate.core.admin.SpaceAsk): dev.nitrate.core.admin.SpaceOverview {
        fun title(id: String, name: String, kind: ItemKind, year: Int, gb: Int, files: Int, watched: Long?, deletable: Boolean = true) =
            dev.nitrate.core.admin.SpaceTitle(id, name, kind, year, gb * 1_000_000_000L, files, 1_520_121_600_000, watched != null, watched, deletable)
        val titles = listOf(
            title("series-1", "The Night Reel", ItemKind.SERIES, 2015, 412, 62, 1_620_121_600_000),
            title("m2", "Silver Screen", ItemKind.MOVIE, 2019, 71, 1, null),
            title("m3", "Gate Weave", ItemKind.MOVIE, 2024, 38, 1, null, deletable = false),
        ).filter { it.id !in deletedForSpace && (!ask.age.never || !it.watched) && (!ask.watched || it.watched) }
        return dev.nitrate.core.admin.SpaceOverview(8_200_000_000_000, 412, titles.sumOf { it.bytes }, titles.size, 5, titles)
    }
    override suspend fun deleteForSpace(itemId: String, age: dev.nitrate.core.admin.SpaceAge) {
        spaceRefusal?.let { throw dev.nitrate.core.admin.SpaceRefused(it) }
        deletedForSpace += itemId
    }

    override suspend fun imageOverview(ask: dev.nitrate.core.admin.ImageOverviewAsk): dev.nitrate.core.admin.ImageOverview {
        val p = dev.nitrate.core.admin.ImageType.PRIMARY
        val b = dev.nitrate.core.admin.ImageType.BACKDROP
        val l = dev.nitrate.core.admin.ImageType.LOGO
        fun flaw(t: dev.nitrate.core.admin.ImageType, w: Int?, h: Int?, k: dev.nitrate.core.admin.ImageFlawKind, index: Int = 0) = dev.nitrate.core.admin.ImageFlaw(t, t.wire, index, w, h, k)
        val problems = listOf(
            dev.nitrate.core.admin.ImageProblem("m4", "Persistence", dev.nitrate.core.model.ItemKind.MOVIE, null, null, null, listOf(l, b), listOf(flaw(p, 500, 750, dev.nitrate.core.admin.ImageFlawKind.SMALL))),
            dev.nitrate.core.admin.ImageProblem("m2", "Silver Screen", dev.nitrate.core.model.ItemKind.MOVIE, null, null, null, listOf(l), emptyList()),
            dev.nitrate.core.admin.ImageProblem("m3", "Gate Weave", dev.nitrate.core.model.ItemKind.MOVIE, null, null, null, emptyList(), listOf(flaw(b, 2000, 2000, dev.nitrate.core.admin.ImageFlawKind.SHAPE, 1))),
            dev.nitrate.core.admin.ImageProblem("ep-3", "Episode 3", dev.nitrate.core.model.ItemKind.EPISODE, "The Night Reel", 1, 3, emptyList(), listOf(flaw(p, 1920, 1080, dev.nitrate.core.admin.ImageFlawKind.GONE))),
            dev.nitrate.core.admin.ImageProblem("ep-4", "Episode 4", dev.nitrate.core.model.ItemKind.EPISODE, "The Night Reel", 1, 4, listOf(p), emptyList()),
        ).filter { pr ->
            val only = ask.only
            (only == null || (if (only == dev.nitrate.core.admin.ImageFlawKind.MISSING) pr.missing.isNotEmpty() else pr.flaws.any { it.kind == only })) &&
                (ask.onlyType == null || ask.onlyType in pr.missing || pr.flaws.any { it.type == ask.onlyType })
        }
        fun type(t: dev.nitrate.core.admin.ImageType, count: Int, mb: Long, small: Int = 0, shape: Int = 0, gone: Int = 0) =
            dev.nitrate.core.admin.ImageTypeTotals(t, t.wire, count, mb * 1_000_000, small, shape, 0, 0, gone)
        return dev.nitrate.core.admin.ImageOverview(
            items = 412, images = 1186, bytes = 2_480_000_000,
            types = listOf(type(b, 520, 1420, shape = 1), type(p, 404, 760, small = 1, gone = 1), type(l, 180, 210).copy(opaque = 2), type(dev.nitrate.core.admin.ImageType.THUMB, 82, 90)),
            kinds = listOf(
                dev.nitrate.core.admin.ImageKindTotals(dev.nitrate.core.model.ItemKind.EPISODE, "Episode", 320, 318, 520_000_000, mapOf(p to 1)),
                dev.nitrate.core.admin.ImageKindTotals(dev.nitrate.core.model.ItemKind.MOVIE, "Movie", 62, 59, 1_640_000_000, mapOf(p to 0, b to 1, l to 2)),
                dev.nitrate.core.admin.ImageKindTotals(dev.nitrate.core.model.ItemKind.SERIES, "Series", 12, 12, 280_000_000, mapOf(p to 0, b to 0, l to 0)),
                dev.nitrate.core.admin.ImageKindTotals(dev.nitrate.core.model.ItemKind.SEASON, "Season", 18, 18, 40_000_000, mapOf(p to 0)),
            ),
            problems = problems, problemsTotal = problems.size,
            largest = listOf(
                dev.nitrate.core.admin.BigImageFile("m1", dev.nitrate.core.words.Words.plain("Nitrate"), dev.nitrate.core.model.ItemKind.MOVIE, b, b.wire, 0, 14_200_000, 3840, 2160),
                dev.nitrate.core.admin.BigImageFile("series-1", dev.nitrate.core.words.Words.plain("The Night Reel"), dev.nitrate.core.model.ItemKind.SERIES, b, b.wire, 2, 11_800_000, 3840, 2160),
                dev.nitrate.core.admin.BigImageFile("m1", dev.nitrate.core.words.Words.plain("Nitrate"), dev.nitrate.core.model.ItemKind.MOVIE, p, p.wire, 0, 6_100_000, 2000, 3000),
            ),
        )
    }
    /** Devices trusted to sign back in; one of them waiting for approval. */
    var trusted = listOf(
        dev.nitrate.core.account.TrustedDevice("u3", "mom", "tv-9", "Family room TV", "Nitrate TV", auto = false, canAuto = true, askedAtMs = System.currentTimeMillis() - 12 * 60_000),
        dev.nitrate.core.account.TrustedDevice("u2", "sam", "tv-2", "Bedroom TV", "Nitrate TV", auto = true, canAuto = true, returnedAtMs = System.currentTimeMillis() - 26 * 3_600_000, returnedAlone = true, returns = 2),
        dev.nitrate.core.account.TrustedDevice("u1", "joe", "tv-1", "Living room", "Nitrate TV", auto = false, canAuto = false),
    )
    override suspend fun trustedDevices() = if (dev.nitrate.core.account.TrustedDevice.FEATURE in companionFeatures) trusted else emptyList()

    /** What each try at coming back finds, in turn (the last one stays). */
    val comeBacks = ArrayDeque(listOf(dev.nitrate.core.account.ComeBack.WAITING))
    override suspend fun comeBack(key: String) = if (comeBacks.size > 1) comeBacks.removeFirst() else comeBacks.first()
    override suspend fun setTrustedAuto(userId: String, deviceId: String, on: Boolean) { trusted = trusted.map { if (it.key == "$userId|$deviceId") it.copy(auto = on) else it } }
    override suspend fun approveTrusted(userId: String, deviceId: String) { trusted = trusted.map { if (it.key == "$userId|$deviceId") it.copy(approved = true) else it } }
    override suspend fun removeTrusted(userId: String, deviceId: String) { trusted = trusted.filter { it.key != "$userId|$deviceId" } }

    override suspend fun householdDevices(): List<dev.nitrate.core.playback.HouseholdDevice> {
        val avatar = dev.nitrate.core.playback.SummaryTitle("m1", "Northern Lights (2021)", dev.nitrate.core.words.Words.plain("Picture converted by the server"), dev.nitrate.core.words.Words.plain("Dolby Vision is tone-mapped to SDR by the server: the display doesn't report Dolby Vision"))
        val reel = dev.nitrate.core.playback.SummaryTitle("m5", "Old Reel (1987)", dev.nitrate.core.words.Words.plain("Picture converted by the server"), dev.nitrate.core.words.Words.plain("MPEG-4 video isn't something this device decodes"))
        fun summary(name: String, model: String, hdr: List<String>, converted: List<dev.nitrate.core.playback.SummaryTitle>, tests: List<dev.nitrate.core.playback.SummaryTest> = emptyList(), seen: List<dev.nitrate.core.playback.SummaryLine> = emptyList()) =
            dev.nitrate.core.playback.DeviceSummary(name, model, "Nitrate 0.0.0-dev.54", 0, "All libraries",
                settings = listOf(dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Bitrate limit"), dev.nitrate.core.words.Words.plain("No limit")), dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Refresh rate"), dev.nitrate.core.words.Words.plain("Always"))),
                displayHdr = hdr,
                counts = listOf(dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Everything"), dev.nitrate.core.words.Words.plain("240")), dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Plays as it is"), dev.nitrate.core.words.Words.plain("${240 - converted.size}")), dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Picture converted"), dev.nitrate.core.words.Words.plain("${converted.size}")), dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Audio converted"), dev.nitrate.core.words.Words.plain("0"))),
                converted = converted, tests = tests, seen = seen)
        return listOf(
            dev.nitrate.core.playback.HouseholdDevice("u1", "joe", "tv-1", "Living room", System.currentTimeMillis() - 2 * 3_600_000, summary("Living room", "AFTKRT", emptyList(), listOf(avatar, reel),
                tests = listOf(dev.nitrate.core.playback.SummaryTest("m1", "Northern Lights (2021)", dev.nitrate.core.words.Words.plain("1 thing not as predicted"), false, listOf(dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Did the TV switch to HDR while it played?"), dev.nitrate.core.words.Words.plain("No"))))),
                seen = listOf(dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("HDR10 · 4K"), dev.nitrate.core.words.Words.plain("No")), dev.nitrate.core.playback.SummaryLine(dev.nitrate.core.words.Words.plain("Dolby TrueHD 5.1"), dev.nitrate.core.words.Words.plain("Yes (sent untouched)"))))),
            dev.nitrate.core.playback.HouseholdDevice("u2", "sam", "phone-1", "Sam's phone", System.currentTimeMillis() - 26 * 3_600_000, summary("Sam's phone", "Pixel 9", listOf("HDR10", "HLG"), listOf(reel))),
            dev.nitrate.core.playback.HouseholdDevice("u2", "sam", "tv-2", "Bedroom TV", System.currentTimeMillis() - 5 * 60_000, summary("Bedroom TV", "Chromecast HD", listOf("HDR10"), listOf(avatar, reel))),
        )
    }

    /** The server's live connection, for tests to say what arrives (messages between the user's devices); nothing otherwise. */
    val serverEvents = kotlinx.coroutines.flow.MutableSharedFlow<dev.nitrate.core.events.ServerEvent>(extraBufferCapacity = 32)

    /** The remote commands this client said it takes (`acceptCommands`): what a phone's remote may send it. */
    val acceptedCommands = mutableListOf<String>()
    override fun acceptCommands(commands: List<String>) { acceptedCommands += commands }
    override fun events(): kotlinx.coroutines.flow.Flow<dev.nitrate.core.events.ServerEvent> = serverEvents

    /** Messages sent to other sessions, as (session, header, text). */
    val messagesSent = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, String>>())
    override suspend fun sendMessage(sessionId: String, header: String, text: String) { messagesSent += Triple(sessionId, header, text) }

    override suspend fun checkClips() = listOf(
        dev.nitrate.core.playback.CheckClip("hdr10", "HDR10 · 4K", "Picture", "HDR10", "The TV shows HDR (or HDR10), or switches to its HDR picture mode."),
        dev.nitrate.core.playback.CheckClip("dolby_vision_81", "Dolby Vision 8.1 · 4K", "Picture", "DOVI", "A Dolby Vision TV shows Dolby Vision; other HDR TVs show HDR10."),
        dev.nitrate.core.playback.CheckClip("dolby_truehd_51", "Dolby TrueHD 5.1", "Sound", "truehd", "The receiver shows Dolby TrueHD, and each speaker plays when it is named."),
        dev.nitrate.core.playback.CheckClip("look_blacklevel", "Black level", "Look", "blacklevel", "Five numbered dark bars show; the bar marked × doesn't."),
        dev.nitrate.core.playback.CheckClip("decode_av1", "AV1", "Decode", "av1", "Plays smoothly."),
        dev.nitrate.core.playback.CheckClip("decode_interlaced", "Interlaced 1080i", "Decode", "interlaced", "The moving bars' edges are smooth, not combed."),
        // Only a watching phone plays these (core PhoneWatch).
        dev.nitrate.core.playback.CheckClip("look_peaks_hdr10", "HDR highlights · HDR10", "Look", "peaks:HDR10", "For the phone: two greys in turn. Shown in HDR, one is several times brighter than the other.", "video/mp4"),
        dev.nitrate.core.playback.CheckClip("look_cadence", "Film motion · 23.976", "Look", "cadence", "For the phone: a bar stepping across. Every picture held as long as the last means the display matched the film.", "video/x-matroska"),
        dev.nitrate.core.playback.CheckClip("sync_pcm", "Audio sync · PCM", "Sync", "pcm", "Flashes and beeps for the phone to time."),
        dev.nitrate.core.playback.CheckClip("sync_dts", "Audio sync · DTS", "Sync", "dts", "Flashes and beeps for the phone to time."),
    )

    /** The Companion's features; tests add `notes` for group chat pinned to the timeline. */
    var companionFeatures = setOf(dev.nitrate.core.companion.CompanionInfo.CHAT, "scripts", "channels", "partners", "diary", "lines", "invitebatch", "schedulelock", "channelsessions")

    /** A file per surround format for the audio timing check (one watched, as the Companion picks). */
    override suspend fun soundFiles(codecs: Collection<String>) = listOf(
        dev.nitrate.core.playback.SoundFile("dts", "movie-1", "DTS-HD MA", 6, 7_200_000, watched = true),
        dev.nitrate.core.playback.SoundFile("truehd", "movie-2", null, 8, 8_400_000, watched = true),
        dev.nitrate.core.playback.SoundFile("eac3", "movie-3", null, 6, 6_000_000, watched = false),
    ).filter { it.codec in codecs }

    override suspend fun companion() = dev.nitrate.core.companion.CompanionInfo("0.1.0", companionFeatures)

    /** The Companion's own updates (feature `updates`, admins): a newer version waiting for a restart. */
    var companionUpdatesAnswer = dev.nitrate.core.companion.CompanionUpdates("0.1.0.71", "0.1.0.72", restartNeeded = true, playing = 0, lastCheckedAtMs = null, lastCheck = null, autoUpdate = true)
    var restartedForUpdate = false
    override suspend fun companionUpdates() = companionUpdatesAnswer
    override suspend fun checkCompanionUpdates() = companionUpdatesAnswer
    override suspend fun restartForCompanionUpdate() { restartedForUpdate = true }

    /** The admins' Credits check (feature `creditsreport`): credits, a scene after them, a dark stretch not counted. */
    var creditsReportAnswer = dev.nitrate.core.playback.CreditsReport(
        runtimeMs = 7_200_000, startMs = 5_040_000,
        skips = listOf(dev.nitrate.core.playback.CreditSkip(6_600_000, 7_020_000, afterCredits = true, spoken = true)),
        outroStartMs = null, outroRejected = false, dialogueLines = 412,
        vetoed = listOf(dev.nitrate.core.playback.VetoedStretch(5_700_000, 5_820_000, dev.nitrate.core.words.Words.plain("15 lines of dialogue over 1:54"))),
        rows = 2160, reading = false, note = null,
        json = "{\"RuntimeMs\":7200000,\"Rows\":[[5040,0.91,0.02,0.03,0.012,1.2,0.83,3,0.9,0.8,0.95,0.9,2.1,3,0,0,1.1,\"C\"]]}",
    )
    override suspend fun creditsReport(itemId: String) = creditsReportAnswer

    /** The skip marks overview (feature `skips`): a TV library missing some intros, a film library. */
    var skipOverviewAnswer = dev.nitrate.core.companion.SkipOverview(
        libraries = listOf(
            dev.nitrate.core.companion.SkipLibrary(
                "lib-tv", "TV", shows = 42, episodes = 1_210,
                intros = dev.nitrate.core.companion.SkipCounts(found = 980, none = 150, notYet = 40, missing = 30, alone = 10),
                recaps = 212,
                credits = dev.nitrate.core.companion.SkipCounts(found = 310, none = 120, notYet = 780),
            ),
            dev.nitrate.core.companion.SkipLibrary(
                "lib-films", "Films", films = 380,
                credits = dev.nitrate.core.companion.SkipCounts(found = 341, none = 36, unreadable = 1, short = 2),
                withScenes = 27,
            ),
        ),
        creditEpisodesWaiting = 780,
        creditHoursPerNight = 2.0,
    )
    var skipOverviewAsked = mutableListOf<String?>()
    override suspend fun skipOverview(libraryId: String?): dev.nitrate.core.companion.SkipOverview {
        skipOverviewAsked += libraryId
        return if (libraryId == null) skipOverviewAnswer
        else skipOverviewAnswer.copy(libraries = skipOverviewAnswer.libraries.filter { it.id == libraryId })
    }
    override suspend fun skipLibraries() =
        skipOverviewAnswer.libraries.map { dev.nitrate.core.companion.SkipLibraryName(it.id, it.name, it.off) }

    var skipTitlesAnswer = listOf(
        dev.nitrate.core.companion.SkipTitle(
            "show-west", "Frontier Park", 2016, show = true, episodes = 36,
            intros = dev.nitrate.core.companion.SkipCounts(found = 4, none = 30, alone = 2), recaps = 0,
            credits = dev.nitrate.core.companion.SkipCounts(notYet = 36),
        ),
        dev.nitrate.core.companion.SkipTitle(
            "show-bright", "Bright Harbour", 2019, show = true, episodes = 20,
            intros = dev.nitrate.core.companion.SkipCounts(found = 20), recaps = 12,
            credits = dev.nitrate.core.companion.SkipCounts(found = 18, none = 2),
            withScenes = 2,
        ),
        dev.nitrate.core.companion.SkipTitle(
            "film-night", "The Night Reel", 2021, credits = dev.nitrate.core.companion.SkipCounts(found = 1), withScenes = 1,
        ),
    )
    override suspend fun skipNames(libraryId: String, query: String?) = skipTitlesAnswer
        .filter { query.isNullOrBlank() || it.name.contains(query, ignoreCase = true) }
        .map { dev.nitrate.core.companion.SkipTitleName(it.id, it.name, it.year, it.show) }
        .sortedBy { it.name }

    override suspend fun skipFinds(libraryId: String) = skipTitlesAnswer
        .map { dev.nitrate.core.companion.SkipFinds(it.id, (it.intros?.found ?: 0) > 0, it.recaps > 0, it.credits.found > 0, it.withScenes > 0) }
        .filter { it.intro || it.recap || it.credits || it.scenes }

    var skipTitlesAsked = mutableListOf<Triple<String?, String?, Boolean>>()
    override suspend fun skipTitles(libraryId: String?, query: String?, gaps: Boolean): List<dev.nitrate.core.companion.SkipTitle> {
        skipTitlesAsked += Triple(libraryId, query, gaps)
        return skipTitlesAnswer.filter { query.isNullOrBlank() || it.name.contains(query, ignoreCase = true) }
    }

    var skipDetailAnswer = dev.nitrate.core.companion.SkipDetail(
        "show-west", "Frontier Park", 2016, show = true,
        seasons = listOf(
            dev.nitrate.core.companion.SkipSeason(
                1, "Season 1",
                intros = dev.nitrate.core.companion.SkipCounts(found = 1, none = 1),
                credits = dev.nitrate.core.companion.SkipCounts(found = 1, notYet = 1),
                withScenes = 1,
                episodes = listOf(
                    dev.nitrate.core.companion.SkipEpisode(
                        "ep-1", 1, 1, "The Original", 4_080_000,
                        intro = dev.nitrate.core.companion.SkipMark("found", 612_000, 722_000),
                        recap = dev.nitrate.core.companion.SkipMark("none"),
                        credits = dev.nitrate.core.companion.SkipMark("found", 3_960_000, 4_080_000),
                        scenes = listOf(dev.nitrate.core.companion.SkipScene(3_890_000, 3_935_000, afterCredits = false, spoken = true)),
                        held = listOf(dev.nitrate.core.companion.SkipSegment("Intro", 612_000, 722_000), dev.nitrate.core.companion.SkipSegment("Outro", 3_960_000, 4_080_000)),
                    ),
                    dev.nitrate.core.companion.SkipEpisode(
                        "ep-2", 1, 2, "Chestnut", 3_600_000,
                        intro = dev.nitrate.core.companion.SkipMark("none", why = dev.nitrate.core.companion.SaidDto("skip_no_shared_audio", "no audio long enough for an intro (up to 2.5 min) shared with the neighbouring episodes in the first 10 min", listOf("10"))),
                        recap = dev.nitrate.core.companion.SkipMark("none"),
                        credits = dev.nitrate.core.companion.SkipMark("notYet", why = dev.nitrate.core.companion.SaidDto("skip_waiting_episode_credits", "waiting for Find scenes in the credits (episodes: newest first, 2 h a night)", listOf("2"))),
                    ),
                ),
            ),
        ),
    )
    override suspend fun skipDetail(itemId: String) = skipDetailAnswer
    var skipHintsAnswer = listOf(dev.nitrate.core.companion.SkipHint("ep-2", null, null, dev.nitrate.core.companion.SaidDto("skip_hint_nothing_shared", "Shares no audio with the neighbouring episodes in the first 10 min: the intro may start later, or change in each episode", listOf("10"))))
    override suspend fun skipHints(seriesId: String, season: Int?) = skipHintsAnswer
    val skipChecks = mutableListOf<String>()
    override suspend fun checkSkipsNow(itemId: String) { skipChecks += itemId }

    /** Group chat pinned along each title (feature `notes`): the group's, at points through the episode. */
    val notes = mutableListOf(
        dev.nitrate.core.companion.TimelineNote("n1", "user-2", "Will", "s1e2", 4_000, dev.nitrate.core.companion.ChatKind.TEXT, "The opening shot!", listOf("g1"), 1, chatId = "t-now",
            reactions = listOf(dev.nitrate.core.companion.NoteReaction("user-4", "Frank", emoji(0x1F525)), dev.nitrate.core.companion.NoteReaction("user-1", "nitrate", emoji(0x1F525)))),
        dev.nitrate.core.companion.TimelineNote("n2", "user-4", "Frank", "s1e2", 6_000, dev.nitrate.core.companion.ChatKind.REACTION, "😱", listOf("g2"), 2, chatId = "t-g2"),
        dev.nitrate.core.companion.TimelineNote("n3", "user-2", "Will", "s1e2", 1_500_000, dev.nitrate.core.companion.ChatKind.TEXT, "Called it.", listOf("g1"), 3, chatId = "t-now"),
        dev.nitrate.core.companion.TimelineNote("o1", "user-2", "Will", "s1e2", 5_000, dev.nitrate.core.companion.ChatKind.TEXT, "First time round!", listOf("g1"), 0, chatId = "t-old"),
        dev.nitrate.core.companion.TimelineNote("m1", "user-1", "nitrate", "s1e2", 900_000, dev.nitrate.core.companion.ChatKind.TEXT, "", listOf("g1"), 4, moment = true),
    )

    override suspend fun titleNotes(itemId: String): dev.nitrate.core.companion.TitleNotes? =
        if ("notes" !in companionFeatures) null
        else dev.nitrate.core.companion.TitleNotes(
            if (itemId.startsWith("s1e")) listOf(dev.nitrate.core.companion.NoteGroup("g1", "The Night Reel"), dev.nitrate.core.companion.NoteGroup("g2", "The Night Reel")) else emptyList(),
            notes.filter { it.itemId == itemId }.sortedBy { it.positionMs },
        )

    override suspend fun pinNote(
        itemId: String, positionMs: Long, kind: dev.nitrate.core.companion.ChatKind, text: String, sessionId: String?, groupIds: List<String>?,
        replyTo: dev.nitrate.core.companion.TimelineNote?,
    ) = pinNote(itemId, positionMs, kind, text, sessionId).copy(replyTo = replyTo?.id).also { n -> notes[notes.lastIndex] = n }

    override suspend fun pinNote(itemId: String, positionMs: Long, kind: dev.nitrate.core.companion.ChatKind, text: String, sessionId: String?) =
        dev.nitrate.core.companion.TimelineNote("n${notes.size + 1}", "user-1", "nitrate", itemId, positionMs, kind, text, listOf("g1", "g2"), notes.size + 1L, chatId = "t-now").also { notes += it }

    override suspend fun deleteNote(itemId: String, id: String) { notes.removeAll { it.id == id && it.userId == userId } }

    /**
     * The groups' conversations (feature `threads`) on the show: Will's group (g1) has its current
     * thread and an older one from the first time round (a favourite); Frank's (g2) its current one.
     * Anyone in a group can start a new one.
     */
    fun threadGroups(): List<dev.nitrate.core.companion.ThreadGroup> {
        val now = System.currentTimeMillis()
        val day = 24 * 3_600_000L
        fun count(id: String) = notes.count { it.itemId == "s1e2" && it.chatId == id }
        return listOf(
            dev.nitrate.core.companion.ThreadGroup(
                "g1", "The Night Reel", "series-1", canStart = true,
                threads = listOf(
                    dev.nitrate.core.companion.ChatThread("t-now", now - 2 * day, count("t-now"), current = true, favourite = "t-now" in favouriteThreads),
                    dev.nitrate.core.companion.ChatThread("t-old", now - 300 * day, count("t-old"), favourite = "t-old" in favouriteThreads),
                ),
            ),
            dev.nitrate.core.companion.ThreadGroup(
                "g2", "The Night Reel", "series-1", canStart = true,
                threads = listOf(dev.nitrate.core.companion.ChatThread("t-g2", now - 12 * day, count("t-g2"), current = true)),
            ),
        )
    }

    /** Older threads replayed for everyone in a session, and new threads started (by group). */
    val playedAlong = mutableListOf<String?>()
    val startedThreads = mutableListOf<String>()

    override suspend fun titleThreads(itemId: String): dev.nitrate.core.companion.TitleThreads? {
        if ("threads" !in companionFeatures) return null
        val solo = if ("solothreads" in companionFeatures) soloThreads() else emptyList()
        val soloOn = "solothreads" in companionFeatures
        val mine = notes.filter { it.itemId == itemId && it.chatId == solo.firstOrNull { t -> t.current }?.id }
        return if (!itemId.startsWith("s1e")) dev.nitrate.core.companion.TitleThreads(emptyList(), emptyList(), mine, solo, soloOn)
        else dev.nitrate.core.companion.TitleThreads(
            listOf(dev.nitrate.core.companion.NoteGroup("g1", "The Night Reel"), dev.nitrate.core.companion.NoteGroup("g2", "The Night Reel")),
            threadGroups(),
            (notes.filter { it.itemId == itemId && (it.chatId == "t-now" || it.chatId == "t-g2") } + mine).sortedBy { it.positionMs },
            solo, soloOn,
        )
    }

    /**
     * Individual chat (feature `solothreads`): this user's own threads on the title (the current one,
     * and an older one shared with Will's group) and Will's own, shared with this user.
     */
    val soloShares = mutableMapOf(
        "solo-old" to listOf(dev.nitrate.core.companion.ThreadShare(groupId = "g1", name = "Will")),
    )
    val deletedThreads = mutableSetOf<String>()
    var soloStarted = 0

    fun soloThreads(): List<dev.nitrate.core.companion.ChatThread> {
        val now = System.currentTimeMillis()
        val day = 24 * 3_600_000L
        fun count(id: String) = notes.count { it.chatId == id }
        return listOf(
            dev.nitrate.core.companion.ChatThread("solo-now", now - day, count("solo-now"), current = true, owner = userId, sharedWith = soloShares["solo-now"].orEmpty()),
            dev.nitrate.core.companion.ChatThread("solo-old", now - 40 * day, count("solo-old"), owner = userId, sharedWith = soloShares["solo-old"].orEmpty()),
            dev.nitrate.core.companion.ChatThread("solo-will", now - 8 * day, 3, owner = "user-2", sharedBy = "Will", sharedAtMs = now - 2 * day),
        ).filter { it.id !in deletedThreads }
    }

    override suspend fun pinSoloNote(itemId: String, positionMs: Long, kind: dev.nitrate.core.companion.ChatKind, text: String) =
        dev.nitrate.core.companion.TimelineNote("n${notes.size + 1}", "user-1", "nitrate", itemId, positionMs, kind, text, emptyList(), notes.size + 1L, chatId = "solo-now").also { notes += it }

    override suspend fun startSoloThread(itemId: String) { soloStarted++ }

    override suspend fun shareChoices(threadId: String) = dev.nitrate.core.companion.ShareChoices(
        listOf(dev.nitrate.core.companion.NoteGroup("g1", "Will"), dev.nitrate.core.companion.NoteGroup("g2", "Frank, Tommy & Jane")),
        listOf(dev.nitrate.core.companion.SharePerson("user-2", "Will"), dev.nitrate.core.companion.SharePerson("user-5", "Tommy")),
    )

    override suspend fun shareThread(threadId: String, groupIds: List<String>, userIds: List<String>, userNames: List<String>) {
        val names = mapOf("g1" to "Will", "g2" to "Frank, Tommy & Jane", "user-2" to "Will", "user-5" to "Tommy")
        soloShares[threadId] = soloShares[threadId].orEmpty() +
            groupIds.map { dev.nitrate.core.companion.ThreadShare(groupId = it, name = names[it] ?: it) } +
            userIds.map { dev.nitrate.core.companion.ThreadShare(userId = it, name = names[it] ?: it) } +
            userNames.map { dev.nitrate.core.companion.ThreadShare(name = it) }
    }

    override suspend fun unshareThread(threadId: String, groupIds: List<String>?, userIds: List<String>?) {
        soloShares[threadId] = if (groupIds == null && userIds == null) emptyList()
        else soloShares[threadId].orEmpty().filterNot { (it.groupId != null && it.groupId in groupIds.orEmpty()) || (it.userId != null && it.userId in userIds.orEmpty()) }
    }

    override suspend fun deleteThread(threadId: String) { deletedThreads += threadId }

    override suspend fun threadNotes(itemId: String, threadId: String): List<dev.nitrate.core.companion.TimelineNote> =
        notes.filter { it.itemId == itemId && it.chatId == threadId }.sortedBy { it.positionMs }

    override suspend fun startThread(itemId: String, groupId: String) { startedThreads += groupId }

    override suspend fun playAlong(sessionId: String, itemId: String, chatId: String?) { playedAlong += chatId }

    /** Threads made favourites (by id): the first time round with Will is one. */
    val favouriteThreads = mutableSetOf("t-old")

    override suspend fun favouriteThread(itemId: String, threadId: String, favourite: Boolean) {
        if (favourite) favouriteThreads += threadId else favouriteThreads -= threadId
    }

    override suspend fun sessionChat(sessionId: String, itemId: String): dev.nitrate.core.companion.SessionChat? =
        if ("threads" !in companionFeatures) null
        else dev.nitrate.core.companion.SessionChat("t-now", playedAlong.lastOrNull(), playedAlong.lastOrNull()?.let { "user-1" }, playedAlong.lastOrNull()?.let { threadNotes(itemId, it) }.orEmpty())

    /** A few weeks of watching, for the diary. */
    val diaryEntries = mutableListOf(
        dev.nitrate.core.diary.DiaryEntry("d1", "m1", ItemKind.MOVIE, "Silver Screen", null, null, null, null, 2021, 7_200_000, listOf("Drama"), 1_793_000_000_000, 9, "The ending got me.", false),
        dev.nitrate.core.diary.DiaryEntry("d2", "s2e5", ItemKind.EPISODE, "Episode title 5", "series-1", "The Night Reel", 2, 5, 2024, 2_700_000, listOf("Mystery"), 1_792_700_000_000, 7, null, false),
        dev.nitrate.core.diary.DiaryEntry("d3", "s2e4", ItemKind.EPISODE, "Episode title 4", "series-1", "The Night Reel", 2, 4, 2024, 2_700_000, listOf("Mystery"), 1_792_600_000_000, null, null, false),
        dev.nitrate.core.diary.DiaryEntry("d4", "m1", ItemKind.MOVIE, "Silver Screen", null, null, null, null, 2021, 7_200_000, listOf("Drama"), 1_790_000_000_000, 8, null, false),
        dev.nitrate.core.diary.DiaryEntry("d5", "m3", ItemKind.MOVIE, "Gate Weave", null, null, null, null, 2024, 6_300_000, listOf("Science Fiction"), 1_789_500_000_000, 6, "Gorgeous, a little long.", true),
    )

    override suspend fun ownWatches(itemId: String) = diaryEntries.filter { it.itemId == itemId && !it.withGroup && it.playlistId == null }
        .let { own -> dev.nitrate.core.diary.OwnWatches(own.size, own.maxOfOrNull { it.watchedAtMs }) }
    override suspend fun diary(fromMs: Long?, toMs: Long?) =
        diaryEntries.filter { (fromMs == null || it.watchedAtMs >= fromMs) && (toMs == null || it.watchedAtMs < toMs) }.sortedByDescending { it.watchedAtMs }

    override suspend fun searchLines(query: String, limit: Int) = listOf(
        dev.nitrate.core.lines.SpokenLine("m1", ItemKind.MOVIE, "Silver Screen", null, null, null, null, 2021, 5_415_000, 5_418_000, "We're going to need a bigger boat.", "eng", "Nobody crosses the river after dark.", "Says who?"),
        dev.nitrate.core.lines.SpokenLine("s2e5", ItemKind.EPISODE, "Episode title 5", "series-1", "The Night Reel", 2, 5, 2024, 1_262_000, 1_265_000, "If we need a bigger boat, we build one.", "eng", null, "Then start sawing."),
    ).filter { query.isNotBlank() }

    /** People to share scripts with, and one script someone shared (its text, at version 3). */
    val people = listOf(dev.nitrate.core.writing.UserRef("user-2", "sam"), dev.nitrate.core.writing.UserRef("user-3", "jo"), dev.nitrate.core.writing.UserRef("user-4", "alex"))
    val sharedText = "Title: Night Shift\n\nINT. DINER - NIGHT\n\nRain streaks the window. SAM (40s) nurses a coffee.\n\nSAM\nYou're late.\n"
    private val sharedInfo = dev.nitrate.core.writing.SharedScriptInfo("shared-1", "Night Shift", dev.nitrate.core.writing.UserRef("user-2", "sam"), listOf(dev.nitrate.core.writing.UserRef("user-1", "joe")), 3, 0)

    override suspend fun sharingUsers(name: String?) = if (name == null) people else people.filter { it.name == name }
    override suspend fun sharedScripts() = listOf(sharedInfo)
    override suspend fun sharedScript(id: String) = dev.nitrate.core.writing.SharedScriptDoc(sharedInfo, sharedText, 3)
    override suspend fun sendScriptEdit(id: String, editId: String, baseVersion: Long, op: dev.nitrate.core.writing.TextOperation, cursor: Int?) =
        dev.nitrate.core.writing.ScriptEditResult(true, baseVersion + 1)
    override suspend fun sendScriptPresence(id: String, cursor: Int, version: Long, reading: String?) = Unit

    /** Sam is in the script, at the start of "You're late."; later requests wait (as the long poll would). */
    override suspend fun scriptEdits(id: String, after: Long, seen: Long?, waitMs: Int): dev.nitrate.core.writing.ScriptEditsPage {
        if (seen != null && waitMs > 0) kotlinx.coroutines.awaitCancellation()
        return dev.nitrate.core.writing.ScriptEditsPage(emptyList(), 3, listOf(dev.nitrate.core.writing.ScriptPresence("user-2", "sam", sharedText.indexOf("You're"), 3)), 1)
    }

    override suspend fun chatMessages(groupId: String, after: Long, waitMs: Int): dev.nitrate.core.companion.ChatPage {
        val page = chat.filter { it.seq > after }
        if (page.isEmpty() && waitMs > 0) kotlinx.coroutines.awaitCancellation()
        return dev.nitrate.core.companion.ChatPage(if (after < 0) chat.toList() else page, chat.lastOrNull()?.seq ?: 0)
    }

    override suspend fun sendChat(groupId: String, kind: dev.nitrate.core.companion.ChatKind, text: String, positionMs: Long?) =
        dev.nitrate.core.companion.ChatMessage((chat.lastOrNull()?.seq ?: 0) + 1, "user-1", "nitrate", kind, text, positionMs, 0).also { chat += it }

    override suspend fun syncPlayGroups() = listOf(
        dev.nitrate.core.syncplay.SyncPlayGroup("g1", "Friday movie night", dev.nitrate.core.syncplay.GroupState.PAUSED, listOf("Sam", "Alex")),
        dev.nitrate.core.syncplay.SyncPlayGroup("g2", "Kids' cartoons", dev.nitrate.core.syncplay.GroupState.PLAYING, listOf("Kids")),
    )
    override suspend fun users() = listOf(
        dev.nitrate.core.admin.UserAccount("user-1", "Joe", true, "2026-11-11T19:00:00Z", null, dev.nitrate.core.admin.UserPermissions(isAdministrator = true, enableContentDeletion = true)),
        dev.nitrate.core.admin.UserAccount("user-2", "Sam", true, "2026-11-11T19:02:00Z", null, dev.nitrate.core.admin.UserPermissions()),
        dev.nitrate.core.admin.UserAccount("user-3", "Kids", false, null, null, dev.nitrate.core.admin.UserPermissions(enableContentDownloading = false, enableRemoteAccess = false)),
    )
    override suspend fun itemsWithPerson(personId: String) = films + series
    override fun logoUrl(item: MediaItem): String? = null
    override fun personImageUrl(person: Person): String? = null
    override fun chapterImageUrl(item: MediaItem, index: Int, maxWidth: Int): String? =
        item.chapters.getOrNull(index)?.imageTag?.let { art("episode-${index % 6 + 1}") }
    override fun authorizationHeader() = ""
    override suspend fun serverSettings() = dev.nitrate.core.account.ServerSettings(
        listOf(
            dev.nitrate.core.account.ServerSettingsGroup(
                dev.nitrate.core.words.Words.plain("Languages and subtitles"), dev.nitrate.core.words.Words.plain("Jellyfin → your profile → Playback and Subtitles"),
                listOf(
                    dev.nitrate.core.account.ServerSetting(dev.nitrate.core.words.Words.plain("Preferred audio language"), dev.nitrate.core.words.Words.plain("Japanese (jpn)"), dev.nitrate.core.account.SettingReach.APPLIES, dev.nitrate.core.words.Words.plain("The audio a title starts with when you have not picked one for that show or film.")),
                    dev.nitrate.core.account.ServerSetting(dev.nitrate.core.words.Words.plain("Subtitle mode"), dev.nitrate.core.words.Words.plain("Smart"), dev.nitrate.core.account.SettingReach.APPLIES, dev.nitrate.core.words.Words.plain("Subtitles in your preferred language start when the audio isn't in your preferred audio language.")),
                    dev.nitrate.core.account.ServerSetting(dev.nitrate.core.words.Words.plain("Play the next episode automatically"), dev.nitrate.core.words.Words.plain("On"), dev.nitrate.core.account.SettingReach.JELLYFIN_APPS, dev.nitrate.core.words.Words.plain("Nitrate's Up Next card works either way.")),
                ),
            ),
            dev.nitrate.core.account.ServerSettingsGroup(
                dev.nitrate.core.words.Words.plain("Playback permissions"), dev.nitrate.core.words.Words.plain("Jellyfin dashboard → Users → you → Profile (your server's admin)"),
                listOf(dev.nitrate.core.account.ServerSetting(dev.nitrate.core.words.Words.plain("Bitrate limit away from home"), dev.nitrate.core.words.Words.plain("8 Mbps"), dev.nitrate.core.account.SettingReach.APPLIES, dev.nitrate.core.words.Words.plain("On top of this device's own limit in Playback settings."))),
            ),
        ),
    )

    /** Subtitles a provider offers (More → Find subtitles), and the ones downloaded (each adds a subtitle to [mediaSource]). */
    val subtitlesDownloaded = mutableListOf<String>()
    override suspend fun searchSubtitles(itemId: String, language: String) = listOf(
        dev.nitrate.core.playback.RemoteSubtitle("os-1", "Film.2019.1080p.$language", language, "Open Subtitles", "srt", 1200, 8.5f, hashMatch = true, forced = false, hearingImpaired = false, machineTranslated = false),
        dev.nitrate.core.playback.RemoteSubtitle("os-2", "Film.2019.$language.SDH", language, "Open Subtitles", "srt", 300, null, hashMatch = false, forced = false, hearingImpaired = true, machineTranslated = false),
    )
    override suspend fun downloadSubtitle(itemId: String, subtitleId: String) { subtitlesDownloaded += "$itemId:$subtitleId" }

    /** Where Play on another device sent things, as "session:itemId@ms". */
    val playedOn = mutableListOf<String>()
    override suspend fun playOn(sessionId: String, itemIds: List<String>, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?) {
        playedOn += "$sessionId:${itemIds.joinToString(",")}@$startMs"
    }

    /** A typical file: English 5.1 and Japanese audio, full and signs-only ASS subtitles; the server picks English, subtitles off. */
    override suspend fun mediaSource(itemId: String) = dev.nitrate.core.model.MediaSource(
        "src-$itemId", "mkv", 12_000_000,
        listOf(
            dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = "h264", width = 1920, height = 1080, bitDepth = 8, rangeType = "SDR"),
            dev.nitrate.core.model.MediaStream(1, dev.nitrate.core.model.StreamKind.AUDIO, codec = "eac3", language = "eng", title = "English", channels = 6, channelLayout = "5.1", isDefault = true),
            dev.nitrate.core.model.MediaStream(2, dev.nitrate.core.model.StreamKind.AUDIO, codec = "aac", language = "jpn", title = "Japanese", channels = 2, channelLayout = "stereo"),
            dev.nitrate.core.model.MediaStream(3, dev.nitrate.core.model.StreamKind.SUBTITLE, codec = "ass", language = "eng", title = "Full"),
            dev.nitrate.core.model.MediaStream(4, dev.nitrate.core.model.StreamKind.SUBTITLE, codec = "ass", language = "eng", title = "Signs & Songs", isForced = true),
        ) + subtitlesDownloaded.filter { it.startsWith("$itemId:") }.mapIndexed { i, _ ->
            dev.nitrate.core.model.MediaStream(5 + i, dev.nitrate.core.model.StreamKind.SUBTITLE, codec = "srt", language = "eng", title = "Downloaded", isExternal = true)
        },
        size = 3_200_000_000, defaultAudioIndex = 1, defaultSubtitleIndex = -1, defaultsKnown = true,
    )

    /** The plan a play gets (playback tests), from the item, whether the server was asked to convert, and the subtitle asked for; each ask is kept in [playbackAsks]. */
    var playbackPlanFor: ((itemId: String, forceTranscode: Boolean, subtitleIndex: Int?) -> PlaybackPlan)? = null
    val playbackAsks = mutableListOf<Pair<Boolean, Int?>>()
    override suspend fun resolvePlayback(itemId: String, isAudio: Boolean, startMs: Long, forceTranscode: Boolean, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?, deviceCaps: dev.nitrate.core.playback.DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, repackage: Boolean): PlaybackPlan =
        playbackPlanFor?.let { plan -> playbackAsks += forceTranscode to subtitleIndex; plan(itemId, forceTranscode, subtitleIndex) } ?: error("not used in screenshots")
    override suspend fun reportStart(plan: PlaybackPlan, positionMs: Long) = Unit
    override suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, isPaused: Boolean) = Unit
    override fun reportStopped(plan: PlaybackPlan, positionMs: Long, goesOn: Boolean) = Unit
    override suspend fun channelTestClips() = emptyList<ChannelClip>()

    companion object {
        private const val LONG_FILM = "A night projectionist at a failing picture palace finds an unmarked reel in the booth. Each time it runs, the audience in it looks a little more like tonight's crowd, and by the third showing she recognises herself in the back row. With the cinema due to close at the end of the week, she has six screenings to work out who left it there and what happens when the film catches up with the present."
        private const val LONG_SHOW = "The Paragon has shown films every night for ninety years without once closing its doors. When a new manager arrives to shut it down, the staff discover that the building keeps its own programme: rooms that weren't there yesterday, audiences that never leave, and a projection booth that runs whether anyone is in it or not. Over three seasons the ushers, the projectionist and a reluctant heir uncover what the cinema has been keeping, and why it can never go dark."
        private const val LONG_SEASON = "The heir takes over the Paragon and tries to sell it, but every buyer who tours the building comes out changed. Iris begins mapping the rooms that appear after midnight, while the projectionist finds the first of the missing reels hidden behind the screen and learns who has been changing the programme."
        private const val LONG_EPISODE = "Iris works a double shift and notices that screen # has been sold out every night for a month, though nobody remembers buying a ticket. The projectionist refuses to let her into the booth, and when the lights come up the audience has changed seats. Meanwhile the manager receives an offer for the building that is too good to be true."
    }
}
