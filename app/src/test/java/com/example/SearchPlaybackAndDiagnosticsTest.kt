package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.database.FollowedArtistEntity
import com.example.data.local.database.PlaylistEntity
import com.example.data.local.database.PlaylistTrackEntity
import com.example.data.local.database.RecentlyPlayedEntity
import com.example.data.local.database.ZuneDatabase
import com.example.data.remote.catalog.CatalogIds
import com.example.diagnostics.DiagnosticCategory
import com.example.diagnostics.ZuneDiagnosticLog
import com.example.domain.model.Track
import com.example.domain.model.TrackSource
import com.example.playback.TrackMediaMapper
import com.example.playback.TrackMediaMapper.toMediaItem
import com.example.playback.TrackMediaMapper.toTrack
import com.example.playback.ZunePlaybackCache
import com.example.playback.ZuneStreamUri
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SearchPlaybackAndDiagnosticsTest {

    private lateinit var context: Context
    private lateinit var db: ZuneDatabase
    private lateinit var diagFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ZuneDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        diagFile = File(context.cacheDir, "test_zune_diagnostics.log")
        if (diagFile.exists()) diagFile.delete()
        ZuneDiagnosticLog.initForTesting(diagFile)
    }

    @After
    fun tearDown() {
        db.close()
        ZuneDiagnosticLog.clear()
        if (diagFile.exists()) diagFile.delete()
    }

    @Test
    fun diagnosticLogSanitizesSecretsAndPersistsAcrossReload() {
        ZuneDiagnosticLog.recordSearchError(
            source = "ytm_songs",
            elapsedMs = 8_012L,
            reason = "HTTP 403 Cookie=SAPISID=supersecret; Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc " +
                "SAPISIDHASH 12345_deadbeef api_key=AIzaSySecretKey token=tok123 https://music.youtube.com/secret?sig=xyz"
        )
        ZuneDiagnosticLog.recordPlaybackError(
            trackTitle = "Canción de Prueba",
            reason = "Timeout en https://rr1---sn.googlevideo.com/videoplayback?sig=abcdef&n=xyz123"
        )
        ZuneDiagnosticLog.recordCrash(
            threadName = "main",
            throwable = IllegalStateException("Fallo con password=miClave123")
        )

        // Recargar desde disco como en un nuevo inicio de la app
        ZuneDiagnosticLog.initForTesting(diagFile)
        val entries = ZuneDiagnosticLog.getEntries()
        assertEquals(3, entries.size)
        assertEquals(DiagnosticCategory.SEARCH, entries[0].category)
        assertEquals(DiagnosticCategory.PLAYBACK, entries[1].category)
        assertEquals(DiagnosticCategory.CRASH, entries[2].category)

        val formatted = ZuneDiagnosticLog.readAllFormatted()
        assertTrue(formatted.startsWith("["))
        // Orden: más reciente primero (CRASH antes que SEARCH)
        assertTrue(formatted.indexOf("Cierre inesperado") < formatted.indexOf("Búsqueda"))
        // Ningún dato sensible debe aparecer en el texto persistido o copiable
        assertFalse(formatted.contains("supersecret"))
        assertFalse(formatted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(formatted.contains("12345_deadbeef"))
        assertFalse(formatted.contains("AIzaSySecretKey"))
        assertFalse(formatted.contains("tok123"))
        assertFalse(formatted.contains("miClave123"))
        assertFalse(formatted.contains("https://"))
        assertTrue(formatted.contains("[oculto]"))
        assertTrue(formatted.contains("[url]"))

        ZuneDiagnosticLog.clear()
        assertTrue(ZuneDiagnosticLog.getEntries().isEmpty())
        assertFalse(diagFile.exists())
    }

    @Test
    fun diagnosticLogCapsStoredEntriesAtMaxLimit() {
        repeat(75) { idx ->
            ZuneDiagnosticLog.recordSearchError("ytm_songs", idx.toLong(), "error_$idx")
        }
        val entries = ZuneDiagnosticLog.getEntries()
        assertEquals(60, entries.size)
        assertTrue(entries.first().summary.contains("error_15"))
        assertTrue(entries.last().summary.contains("error_74"))
    }

    @Test
    fun legacyTrackAndArtistIdsMigrateToYouTubePreservingMetadataAndFavorites() = runBlocking {
        val historyDao = db.historyDao()
        val playlistDao = db.playlistDao()
        val artistDao = db.followedArtistDao()

        // 1. Favorito/historial legado dz:12345 + colisión existente con ytm:dQw4w9WgXcQ
        val oldId = "dz:12345"
        val newVideoId = "dQw4w9WgXcQ"
        val newId = "ytm:$newVideoId"
        historyDao.upsertRecentlyPlayed(
            RecentlyPlayedEntity(
                trackId = oldId,
                title = "Song One",
                artist = "Artist One",
                album = "Old Album",
                durationMs = 210_000L,
                source = "YOUTUBE_MUSIC",
                mediaUri = "zune-dz://12345",
                artworkUri = null,
                videoId = null,
                isFavorite = true,
                playedAtEpochMs = 1_000L,
                likedAtEpochMs = 2_000L
            )
        )
        historyDao.upsertRecentlyPlayed(
            RecentlyPlayedEntity(
                trackId = newId,
                title = "Song One",
                artist = "Artist One",
                album = "Official Album",
                durationMs = 211_000L,
                source = "YOUTUBE_MUSIC",
                mediaUri = "zune-ytm://$newVideoId",
                artworkUri = "https://lh3.googleusercontent.com/cover",
                videoId = newVideoId,
                isFavorite = false,
                playedAtEpochMs = 3_000L,
                likedAtEpochMs = 0L
            )
        )

        // 2. Playlist legada con dz:12345 y otra pista sin migrar (dz:99999)
        val playlistId = playlistDao.insertPlaylist(
            PlaylistEntity(name = "Mis Favoritas", sourceBrowseId = "dz_playlist:77", accountKey = "shared")
        )
        playlistDao.insertPlaylistTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = oldId,
                title = "Song One",
                artist = "Artist One",
                album = "Old Album",
                durationMs = 210_000L,
                source = "YOUTUBE_MUSIC",
                mediaUri = "zune-dz://12345",
                positionIndex = 0
            )
        )
        playlistDao.insertPlaylistTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = "dz:99999",
                title = "Unmatched Song",
                artist = "Artist Two",
                album = "Album Two",
                durationMs = 180_000L,
                source = "YOUTUBE_MUSIC",
                mediaUri = "zune-dz://99999",
                positionIndex = 1
            )
        )

        // 3. Artista seguido legado
        artistDao.insert(
            FollowedArtistEntity(
                artistId = "dz_artist:555",
                accountKey = "shared",
                name = "Artist One",
                browseId = "dz_artist:555",
                thumbnailUrl = null
            )
        )

        assertEquals(1, historyDao.getLegacyCatalogTracksOnce().size)
        assertEquals(1, playlistDao.getLegacyCatalogPlaylistsOnce().size)
        assertEquals(1, artistDao.getLegacyCatalogArtistsOnce().size)

        // Ejecutar migración transaccional
        val migratedHistory = historyDao.migrateTrackIdToYouTube(
            oldTrackId = oldId,
            newTrackId = newId,
            videoId = newVideoId,
            album = "Official Album",
            durationMs = 211_000L,
            artworkUri = "https://lh3.googleusercontent.com/cover"
        )
        val migratedPlaylistEntries = playlistDao.migrateTrackIdToYouTube(
            oldTrackId = oldId,
            newTrackId = newId,
            videoId = newVideoId,
            album = "Official Album",
            durationMs = 211_000L,
            artworkUri = "https://lh3.googleusercontent.com/cover"
        )
        artistDao.migrateLegacyArtistToYouTube(
            accountKey = "shared",
            oldArtistId = "dz_artist:555",
            newBrowseId = "UC1234567890abcdef",
            thumbnailUrl = "https://lh3.googleusercontent.com/artist"
        )

        assertTrue(migratedHistory)
        assertEquals(1, migratedPlaylistEntries)
        assertNull(historyDao.getById(oldId))
        val merged = historyDao.getById(newId)
        assertNotNull(merged)
        assertEquals("Song One", merged?.title)
        assertEquals("Artist One", merged?.artist)
        assertTrue(merged?.isFavorite == true)
        assertEquals(3_000L, merged?.playedAtEpochMs)
        assertEquals(2_000L, merged?.likedAtEpochMs)
        assertEquals(newVideoId, merged?.videoId)

        // La playlist conserva ambas canciones (ninguna se borró)
        val playlistWithTracks = playlistDao.getBySourceBrowseId("dz_playlist:77")
        assertNotNull(playlistWithTracks)
        assertEquals(2, playlistWithTracks?.tracks?.size)
        val migratedEntry = playlistWithTracks?.tracks?.firstOrNull { it.trackId == newId }
        val unmatchedEntry = playlistWithTracks?.tracks?.firstOrNull { it.trackId == "dz:99999" }
        assertNotNull(migratedEntry)
        assertEquals("Song One", migratedEntry?.title)
        assertEquals("Artist One", migratedEntry?.artist)
        assertEquals(0, migratedEntry?.positionIndex)
        assertEquals("zune-ytm://$newVideoId", migratedEntry?.mediaUri)
        assertNotNull(unmatchedEntry)
        assertEquals("Unmatched Song", unmatchedEntry?.title)

        // Artista seguido migrado sin perder nombre
        val artists = artistDao.observeFollowedArtists("shared").first()
        assertEquals(1, artists.size)
        assertEquals("UC1234567890abcdef", artists.first().artistId)
        assertEquals("UC1234567890abcdef", artists.first().browseId)
        assertEquals("Artist One", artists.first().name)
    }

    @Test
    fun searchResultTracksRoundTripThroughMediaItemAndFailureDoesNotBlockNextTrack() {
        val cache = ZunePlaybackCache()

        val searchResultTrack = Track(
            id = "ytm:abcDEF12345",
            title = "Luz de Ciudad",
            artist = "Los Astros",
            album = "Noches",
            durationMs = 195_000L,
            source = TrackSource.YOUTUBE_MUSIC,
            mediaUri = "zune-ytm://abcDEF12345",
            videoId = "abcDEF12345",
            artworkUri = "https://lh3.googleusercontent.com/art"
        )

        val mediaItem = with(TrackMediaMapper) { searchResultTrack.toMediaItem() }
        val restored = with(TrackMediaMapper) { mediaItem.toTrack() }

        assertEquals(searchResultTrack.id, restored.id)
        assertEquals(searchResultTrack.title, restored.title)
        assertEquals(searchResultTrack.artist, restored.artist)
        assertEquals(searchResultTrack.videoId, restored.videoId)
        assertEquals("zune-ytm://abcDEF12345", mediaItem.localConfiguration?.uri?.toString())

        // URLs de vista previa de 30s quedan bloqueadas
        assertTrue(TrackMediaMapper.isBlockedPreviewAudioUrl("https://cdns-preview-a.dzcdn.net/stream/c-1.mp3"))
        assertFalse(TrackMediaMapper.isBlockedPreviewAudioUrl("https://rr1.googlevideo.com/videoplayback"))

        // Pistas legadas sin migrar siguen generando URI virtual resoluble
        val legacyTrack = searchResultTrack.copy(
            id = "dz:4444",
            videoId = null,
            mediaUri = "zune-dz://4444"
        )
        assertTrue(legacyTrack.isLegacyCatalog)
        val legacyItem = with(TrackMediaMapper) { legacyTrack.toMediaItem() }
        val lookup = ZuneStreamUri.extractCatalogLookup(Uri.parse(legacyItem.localConfiguration?.uri?.toString()))
        assertNotNull(lookup)
        assertEquals("dz:4444", lookup?.trackId)
        assertEquals("Luz de Ciudad", lookup?.title)
        assertEquals("Los Astros", lookup?.artist)

        // Un fallo en la pista 0 salta sin duplicar, permite hasta 3 saltos seguidos y se reinicia al sonar la siguiente
        val d1 = cache.claimAutoSkip("ytm:badTrack001", 0)
        assertTrue(d1 is ZunePlaybackCache.AutoSkipDecision.Skip)
        assertEquals(ZunePlaybackCache.AutoSkipDecision.AlreadyHandled, cache.claimAutoSkip("ytm:badTrack001", 0))
        assertTrue(cache.claimAutoSkip("ytm:badTrack002", 1) is ZunePlaybackCache.AutoSkipDecision.Skip)
        assertTrue(cache.claimAutoSkip("ytm:badTrack003", 2) is ZunePlaybackCache.AutoSkipDecision.Skip)
        assertEquals(ZunePlaybackCache.AutoSkipDecision.LimitReached, cache.claimAutoSkip("ytm:badTrack004", 3))

        // Cuando la siguiente canción empieza a sonar, el contador se reinicia y no bloquea futuras pistas
        cache.resetAutoSkipCounter()
        assertTrue(cache.claimAutoSkip("ytm:goodNext01", 4) is ZunePlaybackCache.AutoSkipDecision.Skip)

        // Prefijos de catálogo heredado reconocidos únicamente para migración
        assertTrue(CatalogIds.isLegacyTrackId("dz:123"))
        assertEquals(123L, CatalogIds.extractLegacyArtistId("dz_artist:123"))
        assertTrue(CatalogIds.isChartsMoodId(CatalogIds.MOOD_CHARTS_BROWSE_ID))
        assertTrue(CatalogIds.isChartsMoodId(CatalogIds.LEGACY_MOOD_CHARTS_BROWSE_ID))
    }
}
