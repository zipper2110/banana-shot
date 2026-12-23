package org.litvin.feedback

import org.litvin.ui.tabs.points.detect.PoorDetection
import org.litvin.ui.tabs.points.detect.PoorDetection.Moment

/**
 * The message to the author (English, for the author): the moment, the text of the user, the share answer, and the
 * numbers that the window shows. No log.
 */
internal fun poorDetectionMessage(facts: PoorDetection.Facts, text: String, share: Boolean): String = buildString {
    append(
        when (facts.moment) {
            Moment.DETECTED -> "Poor detection: before the review"
            Moment.REVIEWED -> "Poor detection: after the review"
            Moment.LEFT -> "Poor detection: the user left the review (numbers of the checked part)"
        },
    )
    text.trim().takeIf { it.isNotEmpty() }?.let { append("\n\n").append(it) }
    append("\n\nI could share this video: ").append(if (share) "yes" else "no")
    val minutes = facts.rangeSeconds / 60
    val length = "${minutes / 60} h ${minutes % 60} min"
    append('\n')
    if (facts.moment == Moment.DETECTED) {
        append("Detection: ${facts.points} points in $length of video")
    } else {
        append(
            "Review: ${facts.declined} points deleted, ${facts.added} added by hand, ${facts.back} brought back, " +
                "${facts.moved} starts or ends moved; ${facts.kept} of the ${facts.detected} found points kept; " +
                "${facts.points} final points; $length of video",
        )
    }
}
