package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContainerTransformTest {
    private val card = Rect(40f, 600f, 200f, 760f)
    private val w = 1080f
    private val h = 2400f

    @Test
    fun openEndsAtFullScreen() {
        val win = ContainerTransform.window(card, w, h, 0f, ContainerTransform.phases(1f, closing = false))
        assertEquals(0f, win.left, 0.5f)
        assertEquals(0f, win.top, 0.5f)
        assertEquals(w, win.right, 0.5f)
        // 3.0.8-r 回归：铺满时下沿停在封面底边（= 屏宽），整页只剩封面
        assertEquals(h, win.bottom, 0.5f)
    }

    @Test
    fun startsAtCardRect() {
        val win = ContainerTransform.window(card, w, h, 0f, ContainerTransform.phases(0f, closing = false))
        assertEquals(card.left, win.left, 0.5f)
        assertEquals(card.top, win.top, 0.5f)
        assertEquals(card.right, win.right, 0.5f)
    }

    @Test
    fun windowNeverShrinksWhileOpening() {
        var prev = 0f
        var t = 0f
        while (t <= 1f) {
            val win = ContainerTransform.window(card, w, h, 0f, ContainerTransform.phases(t, closing = false))
            assertTrue("bottom went backwards at $t", win.bottom + 0.5f >= prev)
            prev = win.bottom
            t += 0.01f
        }
        assertEquals(h, prev, 1f)
    }

    @Test
    fun cornerIsKeptAllTheWay() {
        assertEquals(24f, ContainerTransform.cornerAt(0.3f, 24f), 0.01f)
        assertEquals(24f, ContainerTransform.cornerAt(1f, 24f), 0.01f)
    }

    @Test
    fun closingRevealStaysUntilTheHandoffTail() {
        val early = ContainerTransform.phases(0.6f, closing = true).reveal
        val tail = ContainerTransform.phases(0.08f, closing = true).reveal
        assertEquals(1f, early, 0.01f)
        assertTrue(tail < early)
        assertTrue(tail > 0f)
    }
}
