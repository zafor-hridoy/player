package com.example.ui.nowplaying

import androidx.compose.ui.graphics.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CookieRingTest {

    @Test
    fun `cookieDepthFraction scales linearly with energy and locks to base under reducedMotion`() {
        assertEquals(0.044f, cookieDepthFraction(energy = 0f, reducedMotion = false), 0.0001f)
        assertEquals(0.072f, cookieDepthFraction(energy = 1f, reducedMotion = false), 0.0001f)
        assertEquals(0.044f, cookieDepthFraction(energy = 1f, reducedMotion = true), 0.0001f)
        assertEquals(12, COOKIE_LOBES)
    }

    @Test
    fun `buildCookiePath traces closed 12-lobe contour centered at given coordinates`() {
        val path = Path()
        buildCookiePath(
            path = path,
            centerX = 100f,
            centerY = 100f,
            radiusPx = 80f,
            depthFraction = 0.06f
        )
        val bounds = path.getBounds()
        assertTrue(bounds.width in 155f..161f)
        assertTrue(bounds.height in 155f..161f)
        assertEquals(100f, (bounds.left + bounds.right) / 2f, 1.5f)
        assertEquals(100f, (bounds.top + bounds.bottom) / 2f, 1.5f)
    }
}
