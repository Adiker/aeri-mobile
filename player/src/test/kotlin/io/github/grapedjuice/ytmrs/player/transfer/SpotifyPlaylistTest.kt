package io.github.grapedjuice.ytmrs.player.transfer

import io.github.grapedjuice.ytmrs.innertube.TrackJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpotifyPlaylistTest {
    private val id = "37i9dQZF1DXcBWIGoYBM5M"

    @Test
    fun linksPeopleHave() {
        for (l in listOf(
            "https://open.spotify.com/playlist/$id?si=abc", "open.spotify.com/intl-de/playlist/$id", "spotify:playlist:$id",
            "Listen to this: https://open.spotify.com/playlist/$id", "https://open.spotify.com/user/ann/playlist/$id",
        )) assertEquals(id, SpotifyPlaylist.idIn(l), l)
        assertNull(SpotifyPlaylist.idIn("https://open.spotify.com/album/$id"))
        assertTrue(SpotifyPlaylist.isLink("https://spotify.link/AbC123"))
        assertFalse(SpotifyPlaylist.isLink("https://music.youtube.com/playlist?list=PL1"))
    }

    @Test
    fun thePageForOtherSites() {
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"name":"Hits",
            "trackList":[{"title":"One","subtitle":"Ann,\u00a0Bo","duration":200400,"entityType":"track"},{"title":"Talk","subtitle":"Cy","duration":1,"entityType":"episode"}]}},
            "settings":{"session":{"accessToken":"pass"}}}}}}</script></html>"""
        val p = assertNotNull(SpotifyPlaylist.page(html))
        assertEquals("Hits", p.name)
        assertEquals("pass", p.pass)
        assertEquals(listOf(WantedSong("One", listOf("Ann", "Bo"), duration = 200)), p.songs)
        assertNull(SpotifyPlaylist.page("""<script id="__NEXT_DATA__">{"props":{"pageProps":{"status":404}}}</script>"""))
        assertNull(SpotifyPlaylist.page("<html></html>"))
    }

    @Test
    fun aPageOfTheWholePlaylist() {
        val v = TrackJson.read(
            """{"data":{"playlistV2":{"content":{"totalCount":150,"items":[
            {"itemV2":{"data":{"__typename":"Track","name":"One","artists":{"items":[{"profile":{"name":"Ann"}},{"profile":{"name":"Bo"}}]},
            "albumOfTrack":{"name":"Disc"},"trackDuration":{"totalMilliseconds":215600}}}},
            {"itemV2":{"data":{"__typename":"LocalTrack","name":"Mine"}}},{"itemV2":{"data":{"__typename":"NotFound"}}}]}}}}""",
        )
        val p = assertNotNull(SpotifyPlaylist.part(v))
        assertEquals(150, p.total)
        assertEquals(3, p.rows)
        assertEquals(listOf(WantedSong("One", listOf("Ann", "Bo"), "Disc", 216)), p.songs)
        assertNull(SpotifyPlaylist.part(TrackJson.read("""{"errors":[{"message":"PersistedQueryNotFound"}]}""")))
    }
}
