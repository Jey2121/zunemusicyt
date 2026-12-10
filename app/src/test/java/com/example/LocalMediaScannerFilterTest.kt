package com.example

import com.example.data.local.mediastore.LocalMediaScanner
import com.example.domain.model.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalMediaScannerFilterTest {

    @Test
    fun excludesWhatsAppVoiceNotesAndAudioDirectories() {
        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/mpeg",
                displayName = "cancion_reenviada.mp3",
                title = "Canción",
                artist = "Artista",
                album = "WhatsApp Audio",
                filePath = "/storage/emulated/0/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/AUD-20261209-WA0001.mp3",
                relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Audio/",
                bucketName = "WhatsApp Audio",
                durationMs = 180_000L,
                isMusic = true
            )
        )

        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/ogg",
                displayName = "PTT-20261209-WA0012.opus",
                title = "PTT-20261209-WA0012",
                artist = "<unknown>",
                album = "WhatsApp Voice Notes",
                filePath = "/storage/emulated/0/WhatsApp/Media/WhatsApp Voice Notes/202649/PTT-20261209-WA0012.opus",
                relativePath = "WhatsApp/Media/WhatsApp Voice Notes/202649/",
                bucketName = "202649",
                durationMs = 65_000L,
                isMusic = false
            )
        )
    }

    @Test
    fun excludesOpusAndVoiceNoteOggEvenOutsideWhatsAppFolder() {
        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/opus",
                displayName = "nota_guardada.opus",
                title = "Nota guardada",
                artist = "Desconocido",
                album = "Download",
                filePath = "/storage/emulated/0/Download/nota_guardada.opus",
                relativePath = "Download/",
                bucketName = "Download",
                durationMs = 90_000L,
                isMusic = true
            )
        )

        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/ogg",
                displayName = "voice_note_123.ogg",
                title = "voice_note_123",
                artist = "<unknown>",
                album = "Download",
                filePath = "/storage/emulated/0/Download/voice_note_123.ogg",
                relativePath = "Download/",
                bucketName = "Download",
                durationMs = 75_000L,
                bitrateKbps = 24,
                isMusic = true
            )
        )

        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/mp4",
                displayName = "PTT-20261209-WA0003.m4a",
                title = "PTT-20261209-WA0003",
                artist = "Desconocido",
                album = "Download",
                filePath = "/storage/emulated/0/Download/PTT-20261209-WA0003.m4a",
                relativePath = "Download/",
                bucketName = "Download",
                durationMs = 55_000L,
                isMusic = true
            )
        )
    }

    @Test
    fun excludesTracksShorterThan30Seconds() {
        assertNull(
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/mpeg",
                displayName = "clip_corto.mp3",
                title = "Clip corto",
                artist = "Banda",
                album = "Álbum",
                filePath = "/storage/emulated/0/Music/clip_corto.mp3",
                relativePath = "Music/",
                bucketName = "Music",
                durationMs = 29_999L,
                isMusic = true
            )
        )
    }

    @Test
    fun includesRealLocalSongsAtOrAbove30Seconds() {
        assertEquals(
            AudioFormat.MP3,
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/mpeg",
                displayName = "Let It Happen.mp3",
                title = "Let It Happen",
                artist = "Tame Impala",
                album = "Currents",
                filePath = "/storage/emulated/0/Music/Tame Impala/Let It Happen.mp3",
                relativePath = "Music/Tame Impala/",
                bucketName = "Tame Impala",
                durationMs = 467_000L,
                bitrateKbps = 320,
                isMusic = true
            )
        )

        assertEquals(
            AudioFormat.FLAC,
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/flac",
                displayName = "01 - Instant Crush.flac",
                title = "Instant Crush",
                artist = "Daft Punk",
                album = "Random Access Memories",
                filePath = "/storage/emulated/0/Music/Daft Punk/01 - Instant Crush.flac",
                relativePath = "Music/Daft Punk/",
                bucketName = "Daft Punk",
                durationMs = 337_000L,
                bitrateKbps = 960,
                isMusic = false
            )
        )

        assertEquals(
            AudioFormat.OGG,
            LocalMediaScanner.resolveFilteredFormat(
                mimeType = "audio/ogg",
                displayName = "04 - Reckoner.ogg",
                title = "Reckoner",
                artist = "Radiohead",
                album = "In Rainbows",
                filePath = "/storage/emulated/0/Music/Radiohead/04 - Reckoner.ogg",
                relativePath = "Music/Radiohead/",
                bucketName = "Radiohead",
                durationMs = 290_000L,
                bitrateKbps = 192,
                isMusic = true
            )
        )
    }
}
