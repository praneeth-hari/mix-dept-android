package app.aeri.mobile

import app.aeri.mobile.data.namedFrom
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedTrackNameTest {
    private val shared = Track("a", "Shared Track", "")
    private val real = Track("a", "Real title", "Real artist", durationSec = 200, thumbUrl = "thumb")
    private val other = Track("b", "Other", "Artist")

    @Test
    fun `shared song takes its details from its own entry in the radio`() {
        assertEquals(real, shared.namedFrom(listOf(real, other)))
        assertEquals(real, shared.namedFrom(listOf(other, real)))
    }

    @Test
    fun `shared song keeps its stand-in name when the radio does not know it`() {
        assertEquals(shared, shared.namedFrom(listOf(other)))
        assertEquals(shared, shared.namedFrom(listOf(Track("a", "", ""))))
    }

    @Test
    fun `named song keeps its own details`() {
        val saved = Track("a", "My title", "My artist", "My album")
        assertEquals(saved, saved.namedFrom(listOf(real)))
        val sameTitle = Track("a", "Shared Track", "A real artist")
        assertEquals(sameTitle, sameTitle.namedFrom(listOf(real)))
    }
}
