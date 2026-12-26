package app.aeri.mobile

import app.aeri.mobile.data.AccentMode
import app.aeri.mobile.data.ArtistsJson
import app.aeri.mobile.data.ListeningHistoryEntity
import app.aeri.mobile.data.TrackEntity
import app.aeri.mobile.data.decodeGains
import app.aeri.mobile.data.legacyAccentMode
import app.aeri.mobile.domain.RecapBuilder
import app.aeri.mobile.domain.RecapPeriod
import app.aeri.mobile.domain.StatsCalculator
import app.aeri.mobile.lyrics.LrcParser
import app.aeri.mobile.state.NavCodec
import app.aeri.mobile.state.NavState
import app.aeri.mobile.state.Route
import app.aeri.mobile.state.SearchState
import app.aeri.mobile.state.Tab
import app.aeri.mobile.ui.hasYouTubeSession
import app.aeri.mobile.ui.player.activeLine
import app.aeri.mobile.ui.screens.TrackSort
import app.aeri.mobile.ui.screens.arranged
import app.aeri.mobile.ui.theme.Accent
import app.aeri.mobile.ui.theme.artworkUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset

class AppStateTest {
    // --- Navigation ---
    @Test
    fun eachTabKeepsItsOwnScreens() {
        val album = Route.Browse("MPREb_1")
        var nav = NavState().open(album).select(Tab.LIBRARY).open(Route.Playlist(7))
        assertEquals(Route.Playlist(7), nav.top)
        nav = nav.select(Tab.HOME)
        assertEquals(album, nav.top)
        nav = nav.back()
        assertNull(nav.top)
        assertFalse(nav.canGoBack)
    }

    @Test
    fun backFromAnotherTabGoesHomeAndReselectingPops() {
        assertEquals(Tab.HOME, NavState(Tab.SEARCH).back().tab)
        val deep = NavState(Tab.SEARCH).open(Route.Browse("a")).open(Route.Browse("b"))
        assertEquals(1, deep.back().stack.size)
        assertTrue(deep.select(Tab.SEARCH).stack.isEmpty())
        assertEquals(1, NavState().select(Tab.HOME).reselected)
        assertEquals("opening the same page twice", 1, NavState().open(Route.Settings).open(Route.Settings).stack.size)
    }

    @Test
    fun navigationSurvivesBeingSaved() {
        val nav = NavState(Tab.LIBRARY)
            .open(Route.Playlist(42)).open(Route.Browse("X", "p=1")).open(Route.Insights).open(Route.Smart(app.aeri.mobile.domain.SmartPlaylist.TOP_MONTH))
            .select(Tab.HOME).open(Route.Settings).open(Route.SettingsGroup("SOUND"))
        val back = NavCodec.decode(NavCodec.encode(nav))
        assertEquals(nav.tab, back.tab)
        assertEquals(nav.stacks, back.stacks)
        assertEquals(NavState(), NavCodec.decode(listOf("nonsense", "HOME\u001Fwhat")))
    }

    @Test
    fun editingAfterASearchShowsSuggestionsAgain() {
        assertTrue(SearchState("tel").isEditing)
        assertFalse(SearchState("telugu ", submitted = "telugu").isEditing)
        assertTrue(SearchState("telugu s", submitted = "telugu").isEditing)
    }

    // --- Lyrics ---
    @Test
    fun readsLineAndWordTimes() {
        val lrc = "[ar:Someone]\n[00:12.50]Hello there\n[00:05.00][00:20.00]Chorus\n[00:15.000]<00:15.00>One <00:15.40>two"
        val lyrics = LrcParser.parse(lrc, "test")!!
        assertTrue(lyrics.synced)
        assertEquals(listOf(5_000L, 12_500L, 15_000L, 20_000L), lyrics.lines.map { it.timeMs })
        val words = lyrics.lines[2]
        assertEquals("One two", words.text)
        assertEquals(listOf(15_000L, 15_400L), words.words.map { it.timeMs })
        assertTrue("no invented word times", lyrics.lines[1].words.isEmpty())
        assertFalse(LrcParser.parse("Just text\nMore", "test")!!.synced)
        assertNull(LrcParser.parse("[ar:Only tags]\n\n", "test"))
    }

    @Test
    fun findsTheLineBeingSung() {
        val lines = listOf(1_000L, 2_000L, 5_000L).map { LyricLine(it, "x") }
        assertEquals(-1, activeLine(lines, 999))
        assertEquals(0, activeLine(lines, 1_000))
        assertEquals(1, activeLine(lines, 4_999))
        assertEquals(2, activeLine(lines, 999_999))
        assertEquals(-1, activeLine(emptyList(), 5))
    }

    // --- Insights ---
    private fun at(y: Int, m: Int, d: Int, h: Int) = LocalDateTime.of(y, m, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private val tracks = listOf(Track("old", "Old", "First"), Track("new", "New", "Second", artists = listOf(ArtistRef("Second"), ArtistRef("Guest")))).associateBy { it.id }
    private val history = listOf(
        ListeningHistoryEntity(1, "old", at(2026, 1, 31, 23), 100_000),
        ListeningHistoryEntity(2, "new", at(2026, 2, 3, 21), 200_000),
        ListeningHistoryEntity(3, "new", at(2026, 2, 4, 21), 200_000),
        ListeningHistoryEntity(4, "old", at(2026, 2, 4, 9), 8_000, counted = false, skipped = true)
    )

    @Test
    fun recapCoversOnlyItsPeriod() {
        val feb = RecapBuilder.build(history, tracks, RecapPeriod.Month(YearMonth.of(2026, 2)), ZoneOffset.UTC)!!
        assertEquals(2, feb.stats.totalPlays)
        assertEquals("time includes skipped songs", 408_000L, feb.stats.totalListeningMs)
        assertEquals(2, feb.activeDays)
        assertEquals(21, feb.busiestHour)
        assertEquals("Second", feb.stats.topArtists.single().name)
        assertEquals("only Second is new", 1, feb.newArtists)
        assertNull(RecapBuilder.build(history, tracks, RecapPeriod.Year(2025), ZoneOffset.UTC))
    }

    @Test
    fun periodsListMonthsWithPlaysNewestFirst() {
        assertEquals(
            listOf(RecapPeriod.Year(2026), RecapPeriod.Month(YearMonth.of(2026, 2)), RecapPeriod.Month(YearMonth.of(2026, 1))),
            RecapBuilder.availablePeriods(history, ZoneOffset.UTC)
        )
    }

    @Test
    fun skippedSongsDoNotRank() {
        val stats = StatsCalculator.computeStats(history, tracks, at(2026, 2, 4, 23), ZoneOffset.UTC)
        assertEquals(1, stats.topTracks.first { it.name == "Old" }.playCount)
        assertEquals(3, stats.totalPlays)
    }

    // --- Library ---
    @Test
    fun sortsAndSearchesSongs() {
        val songs = listOf(Track("1", "beta", "Z", durationSec = 10), Track("2", "Alpha", "y", album = "Hits", durationSec = 5), Track("3", "gamma", "Y"))
        assertEquals(listOf("1", "2", "3"), songs.arranged("", TrackSort.ADDED).map { it.id })
        assertEquals(listOf("2", "1", "3"), songs.arranged("", TrackSort.TITLE).map { it.id })
        assertEquals(listOf("2", "3", "1"), songs.arranged("", TrackSort.ARTIST).map { it.id })
        assertEquals("unknown length last", listOf("2", "1", "3"), songs.arranged("", TrackSort.LENGTH).map { it.id })
        assertEquals(listOf("2"), songs.arranged(" hits ", TrackSort.ADDED).map { it.id })
    }

    @Test
    fun aBareTrackKeepsWhatWasAlreadyKnown() {
        val known = TrackEntity("1", "Song", "Artist", "Album", 200, "art", false, null, 1, "[]", "MPREb_1")
        val bare = TrackEntity("1", "Song", "", null, null, "", false, null, 2)
        val merged = bare.filledFrom(known)
        assertEquals(known.copy(updatedAtMs = 2), merged)
        assertEquals(bare, bare.filledFrom(null))
    }

    @Test
    fun artistLinksSurviveStorage() {
        val artists = listOf(ArtistRef("A & B", "UC1"), ArtistRef("C"))
        assertEquals(artists, ArtistsJson.decode(ArtistsJson.encode(artists)))
        assertNull("nothing to link", ArtistsJson.encode(listOf(ArtistRef("C"))))
        assertTrue(ArtistsJson.decode("broken").isEmpty())
    }

    // --- Sign-in ---
    @Test
    fun signInIsOnlyCompleteWithASessionCookie() {
        assertTrue(hasYouTubeSession("PREF=a; SAPISID=abc/1; X=y"))
        assertTrue(hasYouTubeSession("__Secure-3PAPISID=abc"))
        assertFalse(hasYouTubeSession(null))
        assertFalse(hasYouTubeSession("PREF=a; VISITOR=b"))
        assertFalse("emptied by signing out", hasYouTubeSession("SAPISID="))
        assertFalse("only mentioned in another value", hasYouTubeSession("PREF=SAPISID"))
    }

    // --- Settings and colour ---
    @Test
    fun oldSettingsMapToTheNewAccentChoice() {
        assertEquals(AccentMode.ALBUM_ART, legacyAccentMode(false, true))
        assertEquals(AccentMode.SYSTEM, legacyAccentMode(true, true))
        assertEquals(AccentMode.CUSTOM, legacyAccentMode(false, false))
        assertEquals(List(10) { 0f }, decodeGains(null))
        assertEquals(12f, decodeGains("40,x")[0])
    }

    @Test
    fun accentsAreAlwaysReadable() {
        val dark = 0xFF1C1820.toInt()
        val light = 0xFFFCFBFD.toInt()
        for (color in listOf(0xFF000080, 0xFFFFFF00, 0xFF101010, 0xFFFFFFFF, 0xFFFF3048, 0xFF00FF00).map { it.toInt() }) {
            for (background in listOf(dark, light)) {
                val accent = Accent.readable(color, background)
                assertTrue(Accent.contrast(accent, background) >= 4.5)
                assertTrue(Accent.contrast(accent, Accent.onColor(accent)) >= 4.5)
            }
        }
        assertEquals(21.0, Accent.contrast(Accent.WHITE, Accent.BLACK), 0.01)
        assertFalse(Accent.isColorful(0xFF777777.toInt()))
    }

    @Test
    fun asksForLargerArtworkWhereTheHostAllowsIt() {
        assertEquals("https://yt3.googleusercontent.com/abc=w720-h720-l90-rj", artworkUrl("https://yt3.googleusercontent.com/abc=w120-h120-l90-rj", 720))
        val video = "https://i.ytimg.com/vi/x/sddefault.jpg?sqp=abc"
        assertEquals(video, artworkUrl(video, 720))
    }
}
