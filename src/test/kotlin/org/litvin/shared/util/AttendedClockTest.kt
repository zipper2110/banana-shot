package org.litvin.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals

class AttendedClockTest {
    private var now = -5_000_000_000L
    private val clock = AttendedClock { now }

    @Test
    fun `does not run before the first activity`() {
        advance(60)
        assertEquals(0, seconds())
    }

    @Test
    fun `stops 2 minutes after the last input and runs again after the next input`() {
        clock.input()
        advance(90)
        clock.input()
        advance(3_600)
        assertEquals(90 + 120, seconds())
        clock.input()
        assertEquals(210, seconds())
        advance(30)
        assertEquals(240, seconds())
    }

    @Test
    fun `a read during the idle time does not change the result`() {
        clock.input()
        repeat(10) {
            advance(50)
            clock.nanoTime()
        }
        assertEquals(120, seconds())
    }

    @Test
    fun `runs during a playback with no input and stops 2 minutes after its end`() {
        clock.input()
        advance(10)
        clock.playing(true)
        advance(1_800)
        assertEquals(1_810, seconds())
        clock.playing(false)
        advance(3_600)
        assertEquals(1_930, seconds())
    }

    @Test
    fun `a playback that starts after the idle time does not count the idle time`() {
        clock.input()
        advance(600)
        clock.playing(true)
        advance(30)
        assertEquals(150, seconds())
    }

    @Test
    fun `no playback again is not an activity`() {
        clock.input()
        advance(100)
        clock.playing(false)
        advance(100)
        assertEquals(120, seconds())
    }

    private fun advance(seconds: Long) {
        now += seconds * 1_000_000_000L
    }

    private fun seconds() = clock.nanoTime() / 1_000_000_000L
}
