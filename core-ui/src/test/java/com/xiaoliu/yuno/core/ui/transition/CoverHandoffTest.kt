package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverHandoffTest {
    private val rect = Rect(0f, 0f, 100f, 100f)

    @Test
    fun wallInstanceHidesOneTileButMatchesAlbumId() {
        val handoff = CoverHandoff()
        handoff.offer(
            key = "wall:slot-1",
            rect = rect,
            url = "https://example.test/cover.jpg",
            cornerPx = 2f,
            returnFade = true,
            matchKey = "album-1"
        )

        val offer = handoff.take("album-1")

        assertNotNull(offer)
        assertEquals("wall:slot-1", offer!!.key)
        assertEquals("album-1", offer.matchKey)
        assertTrue(offer.returnFade)
        assertEquals(2f, offer.cornerPx, 0.01f)
    }

    @Test
    fun legacyOfferKeepsIdAsHideKeyAndMatchKey() {
        val handoff = CoverHandoff()
        handoff.offer("album-1", rect, "https://example.test/cover.jpg")

        val offer = handoff.take("album-1")

        assertNotNull(offer)
        assertEquals("album-1", offer!!.key)
        assertEquals("album-1", offer.matchKey)
        assertFalse(offer.returnFade)
    }

    @Test
    fun invalidRectDoesNotCreateOffer() {
        val handoff = CoverHandoff()
        handoff.offer("album-1", Rect(0f, 0f, 1f, 1f), "https://example.test/cover.jpg")
        assertNull(handoff.take("album-1"))
    }
}