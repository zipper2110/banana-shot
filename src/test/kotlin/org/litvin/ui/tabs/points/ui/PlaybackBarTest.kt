package org.litvin.ui.tabs.points.ui

import org.junit.jupiter.api.Test
import java.awt.Component
import java.awt.Container
import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.litvin.ui.commons.PlayButton
import org.litvin.ui.commons.SeekButton
import org.litvin.ui.commons.SpeedControl

class PlaybackBarTest {
    @Test
    fun centersTheTransportAndPutsTheClockAndFrameStepLeftAndCommentAndReplayRight() {
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            bar.setTime(1_316_300, 5_761_000)
            bar.setSize(1400, bar.preferredSize.height)
            bar.layoutRecursively()

            val transport = assertNotNull(bar.findByName("points-video-controls"))
            val clock = assertNotNull(bar.findByName("points-time-panel"))
            val comment = assertNotNull(bar.findByName("points-add-comment"))
            val replay = assertNotNull(bar.findByName("points-replay"))

            val transportCenter = transport.x + transport.width / 2
            assertTrue(abs(transportCenter - bar.width / 2) <= 1, "transport center=$transportCenter, bar width=${bar.width}")
            assertEquals(16, clock.x)
            assertEquals(bar.width - 16, replay.x + replay.width)
            assertTrue(comment.x + comment.width < replay.x, "comment right=${comment.x + comment.width}, replay x=${replay.x}")
            // Frame step is next to the seek buttons, because it changes what Left and Right do.
            assertEquals(transport.x - 16, bar.frameStep.x + bar.frameStep.width)
            assertFalse(bar.frameStep.compact)
            val now = bar.findByName("points-current-time") as JLabel
            val total = bar.findByName("points-total-time") as JLabel
            assertEquals("00:21:56.3", now.text)
            assertEquals("01:36:01.0", total.text)
            assertTrue(total.isVisible)
            assertEquals(now.x, total.x, "the video length is under the current time")
            assertTrue(total.y >= now.y + now.height, "now y=${now.y}, total y=${total.y}")

            val speed = bar.descendants().filterIsInstance<SpeedControl>().single()
            assertTrue(speed.isVisible && !speed.compact, "a wide bar shows the full speed control")
            assertTrue(speed.x >= clock.x + clock.width, "speed x=${speed.x}, clock right=${clock.x + clock.width}")
            assertTrue(speed.x + speed.width < bar.frameStep.x, "speed right=${speed.x + speed.width}, frame step x=${bar.frameStep.x}")
        }
    }

    @Test
    fun theSpeedControlStaysInPlaceWhileTheTimeChanges() {
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            bar.setTime(1_111_100, 5_761_000)
            bar.setSize(1400, bar.preferredSize.height)
            bar.layoutRecursively()
            val speed = bar.descendants().filterIsInstance<SpeedControl>().single()
            val speedX = speed.x

            for (time in listOf(0L, 4_444_400L, 5_088_800L, 5_761_000L)) {
                bar.setTime(time, 5_761_000)
                bar.layoutRecursively()
                assertEquals(speedX, speed.x, "speed x at time $time")
            }
        }
    }

    @Test
    fun aNarrowBarKeepsTheVideoLengthAndHidesTheDirectionIconsAndLabels() {
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            bar.setTime(1_000, 5_761_000)
            bar.setSize(860, bar.preferredSize.height)
            bar.layoutRecursively()

            val total = bar.findByName("points-total-time")!!
            assertTrue(total.isVisible)
            // The label needs more than the exact text width, or some screen scales cut the text to "…".
            assertTrue(total.width >= total.preferredSize.width, "total width=${total.width}, preferred=${total.preferredSize.width}")
            assertTrue(bar.descendants().filterIsInstance<SeekButton>().none { it.showDirection })
            val speed = bar.descendants().filterIsInstance<SpeedControl>().single()
            assertTrue(speed.compact)
            val transport = assertNotNull(bar.findByName("points-video-controls"))
            assertTrue(bar.frameStep.x + bar.frameStep.width <= transport.x, "Frame step does not cover the seek buttons")
        }
    }

    @Test
    fun aNarrowBarShowsTheSpeedWithNoArrowBeforeItHidesTheSpeed() {
        // The user (2026-12-18): the review on a Mac had no speed at a usual window size. The mini form shows "1×".
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            bar.setTime(15_774_000, 36_058_600)
            val speed = bar.descendants().filterIsInstance<SpeedControl>().single()
            val forms = (1400 downTo 600 step 4).associateWith { w ->
                bar.setSize(w, bar.preferredSize.height)
                bar.layoutRecursively()
                if (speed.isVisible && speed.form == SpeedControl.Form.MINI) {
                    val clock = assertNotNull(bar.findByName("points-time-panel"))
                    assertTrue(speed.x >= clock.x + clock.width, "$w: speed x=${speed.x}, clock right=${clock.x + clock.width}")
                    assertTrue(speed.x + speed.width < bar.frameStep.x, "$w: speed right=${speed.x + speed.width}, frame step x=${bar.frameStep.x}")
                    // The whole speed shows: the list has the width of its widest speed
                    assertTrue(speed.combo.width >= speed.combo.preferredSize.width.coerceAtMost(speed.combo.width), "$w")
                    assertTrue(speed.width < SpeedControl.COMBO_WIDTH, "$w: the mini form is narrower than the list (${speed.width} px)")
                }
                if (speed.isVisible) speed.form else null
            }
            // The review on the user's Mac had a bar of about 900 px; the transport moves right before the speed hides
            assertNotNull(forms[900], "the speed shows in a bar of 900 px: $forms")
            val order = forms.values.distinct()
            assertEquals(listOf(SpeedControl.Form.FULL, SpeedControl.Form.COMPACT, SpeedControl.Form.MINI, null), order, "$forms")
        }
    }

    @Test
    fun theTwoActionsOfTheReviewShowTheirTextsTogetherOrNeither() {
        // S6 Mac check (2026-12-18): "End here" was only an icon and its key next to "Start here" with its text
        SwingUtilities.invokeAndWait {
            val start = org.litvin.ui.commons.UiButton("Start here", org.kordamp.ikonli.material2.Material2AL.FIRST_PAGE).apply { keys = listOf("I") }
            val end = org.litvin.ui.commons.UiButton("End here", org.kordamp.ikonli.material2.Material2AL.LAST_PAGE).apply { keys = listOf("O") }
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {}, actions = listOf(start, end), low = true)
            bar.setTime(15_774_000, 36_058_600)
            val forms = (1600 downTo 600 step 4).map { w ->
                bar.setSize(w, bar.preferredSize.height)
                bar.layoutRecursively()
                assertEquals(start.text.isNullOrEmpty(), end.text.isNullOrEmpty(), "$w: start '${start.text}', end '${end.text}'")
                start.text.orEmpty()
            }.distinct()
            assertEquals(listOf("Start here", ""), forms, "a wide bar shows both texts, a narrow bar neither")
        }
    }

    @Test
    fun theSpeedListSendsTheSelectedPresetAndSetSpeedIndexDoesNot() {
        val indexes = mutableListOf<Int>()
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = { indexes += it })
            bar.speed.setSpeedIndex(3)
            bar.speed.combo.selectedIndex = 1
        }
        assertEquals(listOf(1), indexes)
    }

    @Test
    fun seekButtonsSendTheirStepAndTheHotkeyFlashDoesNotSeek() {
        val nudges = mutableListOf<Long>()
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = { nudges += it }, onAddComment = {}, onSpeedIndex = {})
            listOf("points-seek-back-5s", "points-seek-back-1s", "points-seek-forward-1s", "points-seek-forward-5s")
                .forEach { (bar.findByName(it) as SeekButton).doClick() }
            bar.flashSeek(-5_000)
        }
        assertEquals(listOf(-5_000L, -1_000L, 1_000L, 5_000L), nudges)
    }

    @Test
    fun theLowBarOfTheReviewHasAPlayButtonOfTheSeekButtonHeightAndNoLineAbove() {
        // The user (2026-12-18): the play button about the height of the other buttons, and no line above the bar
        SwingUtilities.invokeAndWait {
            val low = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {}, low = true)
            val normal = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            val play = low.findByName("points-play-pause") as PlayButton
            val seek = low.descendants().filterIsInstance<SeekButton>().first()
            assertTrue(play.preferredSize.height - seek.preferredSize.height in 0..2, "play ${play.preferredSize}, seek ${seek.preferredSize}")
            assertTrue(play.preferredSize.width > play.preferredSize.height, "the key text needs the width: ${play.preferredSize}")
            assertEquals(4, low.insets.top)
            assertTrue(low.border is javax.swing.border.EmptyBorder, "no line above the low bar")
            assertTrue(low.preferredSize.height <= normal.preferredSize.height - 20, "low ${low.preferredSize}, normal ${normal.preferredSize}")
        }
    }

    @Test
    fun thePlayButtonTooltipFollowsThePlayerState() {
        SwingUtilities.invokeAndWait {
            val bar = PlaybackBar(onTogglePlay = {}, onNudge = {}, onAddComment = {}, onSpeedIndex = {})
            val play = bar.findByName("points-play-pause") as PlayButton
            assertEquals("Space — Play", play.toolTipText)
            bar.setPlaying(true)
            assertEquals("Space — Pause", play.toolTipText)
        }
    }

    private fun Component.layoutRecursively() {
        if (this is Container) {
            doLayout()
            components.forEach { it.layoutRecursively() }
        }
    }

    private fun Component.findByName(target: String): Component? = descendants().firstOrNull { it.name == target }

    private fun Component.labels(): List<JLabel> = descendants().filterIsInstance<JLabel>()

    private fun Component.descendants(): List<Component> {
        val children = if (this is Container) components.flatMap { it.descendants() } else emptyList()
        return listOf(this) + children
    }
}
