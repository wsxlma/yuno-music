package com.xiaoliu.yuno.core.ui.transition

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSheetTest {
    private val capsule = Rect(40f, 2200f, 1040f, 2320f)
    private val w = 1080f
    private val h = 2400f

    @Test
    fun openIsFullScreenCollapsedIsCapsule() {
        // p = 0 全屏
        val open = PlayerSheet.window(capsule, 0f, w, h)
        assertEquals(Rect(0f, 0f, w, h), open)
        assertEquals(1f, PlayerSheet.scale(capsule.width, w, 0f), 1e-4f)
        assertEquals(0f to 0f, PlayerSheet.offset(capsule, 0f))

        // p = 1 正好嵌回胶囊
        val shut = PlayerSheet.window(capsule, 1f, w, h)
        assertEquals(capsule, shut)
        assertEquals(40f to 2200f, PlayerSheet.offset(capsule, 1f))
    }

    @Test
    fun windowShrinksMonotonicallyTowardsCapsule() {
        var prevTop = -1f
        var t = 0f
        while (t <= 1f) {
            val win = PlayerSheet.window(capsule, t, w, h)
            if (prevTop >= 0f) {
                // 越收起，上沿越往下 → 3.0.8-r 写反时这里会先降后升
                org.junit.Assert.assertTrue(win.top + 0.01f >= prevTop)
            }
            prevTop = win.top
            t += 0.02f
        }
        assertEquals(2200f, prevTop, 0.5f)
    }

    @Test
    fun cornerStaysStableDuringDrag() {
        val radius = 26f
        var t = 0f
        while (t <= 1f) {
            assertEquals(radius, PlayerSheet.corner(radius, t), 0.001f)
            t += 0.01f
        }
    }

    }
