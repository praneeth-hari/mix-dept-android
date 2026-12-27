package app.aeri.mobile

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aeri.mobile.surface.IslandMode
import app.aeri.mobile.surface.IslandPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IslandPlaceTest {
    @Test fun theSmallPillIsCenteredOnTheCamera() {
        val place = IslandPlace.of(1080, 120, Rect(500, 30, 580, 110), 2.5f)
        assertEquals(28f, place.cameraCenterY, 0.01f)
        assertEquals(place.cameraCenterY, place.top + IslandPlace.SMALL_HEIGHT / 2, 0.01f)
    }

    @Test fun aCornerCameraIsIgnored() =
        assertEquals(IslandPlace.of(1080, 120, null, 2.5f), IslandPlace.of(1080, 120, Rect(20, 20, 100, 100), 2.5f))

    @Test fun theContentStartsBelowTheCamera() {
        val place = IslandPlace.of(1080, 160, Rect(500, 40, 580, 150), 2.5f)
        assertTrue(place.top + place.contentTop >= maxOf(place.cameraBottom, place.statusBar))
    }

    @Test fun partOfTheIslandIsAlwaysBelowTheStatusBarWhereItCanBeTapped() {
        for (bar in listOf(60, 120, 180)) {
            val place = IslandPlace.of(1080, bar, null, 2.5f)
            assertTrue(place.top + place.smallHeight >= place.statusBar + 6f)
            assertTrue(place.top + place.touchHeight >= place.statusBar + 20f)
        }
    }

    @Test fun theOpenIslandFitsTheScreen() {
        val place = IslandPlace.of(720, 60, null, 2f)
        assertTrue(place.size(IslandMode.OPEN).width.value <= place.screenWidth)
    }
}
