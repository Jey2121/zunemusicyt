package com.example

import com.example.data.local.preferences.YouTubeAuthCookies
import com.example.data.local.preferences.ZuneUserPreferences
import com.example.data.remote.ytmusic.InnerTubeLibraryParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pruebas unitarias de persistencia de sesión de YouTube Music:
 * - Fusión y extracción segura de cookies (`SAPISID`, `SID`, `HSID`, `SSID`).
 * - Prevención de inyección de cabeceras CRLF y generación de entradas `Set-Cookie`.
 * - Validación del estado de sesión persistida (`hasPersistedYouTubeSession`).
 * - Parseo de playlists, canciones y perfil autenticado desde respuestas InnerTube.
 */
class YouTubeSessionPersistenceTest {

    @Test
    fun mergesCookiesAcrossGoogleAndYouTubeDomainsWithMusicPriority() {
        val accountsCookies = "SID=acct_sid; HSID=acct_hsid; SSID=acct_ssid"
        val youtubeCookies = "SAPISID=yt_sapisid; SID=yt_sid; VISITOR_INFO1_LIVE=vis123"
        val musicCookies = "SAPISID=music_sapisid; LOGIN_INFO=login_tok"

        val parsed = YouTubeAuthCookies.mergeAndExtract(
            accountsCookies,
            youtubeCookies,
            musicCookies
        )

        assertEquals("music_sapisid", parsed.sapisid)
        assertEquals("yt_sid", parsed.sid)
        assertEquals("acct_hsid", parsed.hsid)
        assertEquals("acct_ssid", parsed.ssid)
        assertTrue(parsed.hasValidAuthSession)
        assertTrue(parsed.hasCompleteCoreCookieSet)
        assertTrue(parsed.rawCookies.contains("SAPISID=music_sapisid"))
        assertTrue(parsed.rawCookies.contains("SID=yt_sid"))
        assertTrue(parsed.rawCookies.contains("HSID=acct_hsid"))
        assertTrue(parsed.rawCookies.contains("SSID=acct_ssid"))
    }

    @Test
    fun fallsBackToSecure3PCookiesAndBlocksHeaderInjection() {
        val raw = "__Secure-3PAPISID=sec_sapisid; __Secure-3PSID=sec_sid; BAD=ok\r\nX-Injected: evil; HSID=h1; SSID=s1"

        val parsed = YouTubeAuthCookies.mergeAndExtract(raw)

        assertEquals("sec_sapisid", parsed.sapisid)
        assertEquals("sec_sid", parsed.sid)
        assertEquals("h1", parsed.hsid)
        assertEquals("s1", parsed.ssid)
        assertFalse(parsed.rawCookies.contains("X-Injected"))
        assertFalse(parsed.rawCookies.contains("\r"))
        assertFalse(parsed.rawCookies.contains("\n"))
    }

    @Test
    fun composesRestoredCookieHeaderAndSecureWebViewEntries() {
        val composed = YouTubeAuthCookies.composeAuthenticatedCookieHeader(
            rawCookies = "PREF=tz=America.Mexico_City",
            sapisid = "sap_val",
            sid = "sid_val",
            hsid = "hsid_val",
            ssid = "ssid_val"
        )

        assertEquals("sap_val", YouTubeAuthCookies.extractCookieValue(composed, "SAPISID"))
        assertEquals("sid_val", YouTubeAuthCookies.extractCookieValue(composed, "SID"))
        assertEquals("hsid_val", YouTubeAuthCookies.extractCookieValue(composed, "HSID"))
        assertEquals("ssid_val", YouTubeAuthCookies.extractCookieValue(composed, "SSID"))

        val setCookies = YouTubeAuthCookies.buildWebViewSetCookieEntries(
            rawCookies = composed
        )
        assertTrue(setCookies.any { it == "SAPISID=sap_val; Path=/; Secure" })
        assertTrue(setCookies.any { it == "SID=sid_val; Path=/; Secure" })
        assertTrue(setCookies.any { it == "HSID=hsid_val; Path=/; Secure" })
        assertTrue(setCookies.any { it == "SSID=ssid_val; Path=/; Secure" })
    }

    @Test
    fun persistedSessionStateRequiresSignedInAndNonEmptyCredentials() {
        val validSession = ZuneUserPreferences(
            isSignedIn = true,
            isOfflineMode = false,
            sapisid = "sap_val",
            sid = "sid_val",
            hsid = "hsid_val",
            ssid = "ssid_val",
            visitorData = "Cgt2aXNpdG9y"
        )
        val offlineSession = validSession.copy(isOfflineMode = true)
        val signedInWithoutCookies = ZuneUserPreferences(isSignedIn = true, isOfflineMode = false)

        assertTrue(validSession.hasPersistedYouTubeSession)
        assertFalse(offlineSession.hasPersistedYouTubeSession)
        assertFalse(signedInWithoutCookies.hasPersistedYouTubeSession)
    }

    @Test
    fun parsesAuthenticatedPlaylistsTracksAndAccountProfileFromInnerTubeJson() {
        val playlistsJson = """
            {
              "contents": {
                "gridRenderer": {
                  "items": [
                    {
                      "musicTwoRowItemRenderer": {
                        "title": { "runs": [{ "text": "Favoritas Nocturnas" }] },
                        "subtitle": { "runs": [{ "text": "Playlist · 24 canciones" }] },
                        "navigationEndpoint": {
                          "browseEndpoint": { "browseId": "VLPLabc123456789" }
                        },
                        "thumbnailRenderer": {
                          "musicThumbnailRenderer": {
                            "thumbnail": {
                              "thumbnails": [
                                { "url": "https://lh3.googleusercontent.com/cover-small", "width": 120, "height": 120 },
                                { "url": "https://lh3.googleusercontent.com/cover-hd", "width": 544, "height": 544 }
                              ]
                            }
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val playlists = InnerTubeLibraryParser.parsePlaylistsBrowseResponse(playlistsJson)
        assertEquals(1, playlists.size)
        assertEquals("VLPLabc123456789", playlists.first().browseId)
        assertEquals("Favoritas Nocturnas", playlists.first().title)
        assertEquals("https://lh3.googleusercontent.com/cover-hd=w544-h544-l90-rj", playlists.first().artworkUri)

        val tracksJson = """
            {
              "contents": [
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "dQw4w9WgXcQ" },
                    "flexColumns": [
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": { "runs": [{ "text": "Midnight City" }] }
                        }
                      },
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": { "runs": [{ "text": "M83" }, { "text": " • " }, { "text": "Hurry Up, We're Dreaming" }] }
                        }
                      }
                    ],
                    "fixedColumns": [
                      {
                        "musicResponsiveListItemFixedColumnRenderer": {
                          "text": { "runs": [{ "text": "4:03" }] }
                        }
                      }
                    ],
                    "thumbnail": {
                      "musicThumbnailRenderer": {
                        "thumbnail": {
                          "thumbnails": [
                            { "url": "https://lh3.googleusercontent.com/track-art", "width": 226, "height": 226 }
                          ]
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val tracks = InnerTubeLibraryParser.parseTracksFromBrowseResponse(tracksJson)
        assertEquals(1, tracks.size)
        assertEquals("dQw4w9WgXcQ", tracks.first().videoId)
        assertEquals("Midnight City", tracks.first().title)
        assertEquals("M83", tracks.first().artist)
        assertEquals("Hurry Up, We're Dreaming", tracks.first().album)
        assertEquals(243_000L, tracks.first().durationMs)

        val accountJson = """
            {
              "actions": [
                {
                  "openPopupAction": {
                    "popup": {
                      "multiPageMenuRenderer": {
                        "header": {
                          "activeAccountHeaderRenderer": {
                            "accountName": { "runs": [{ "text": "Alex Zune" }] },
                            "email": { "runs": [{ "text": "alex@example.com" }] },
                            "accountPhoto": {
                              "thumbnails": [
                                { "url": "https://lh3.googleusercontent.com/avatar.jpg", "width": 88, "height": 88 }
                              ]
                            }
                          }
                        }
                      }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val profile = InnerTubeLibraryParser.parseAccountMenuProfile(accountJson)
        assertNotNull(profile)
        assertEquals("Alex Zune", profile?.name)
        assertEquals("alex@example.com", profile?.email)
        assertEquals("https://lh3.googleusercontent.com/avatar.jpg=w544-h544-l90-rj", profile?.avatarUrl)
    }
}
