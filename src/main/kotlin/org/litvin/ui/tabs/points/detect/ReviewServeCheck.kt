package org.litvin.ui.tabs.points.detect

/** The side of the court from which the server serves (A87). */
internal enum class ServeSide(val text: String) {
    DEUCE("deuce"),
    AD("ad"),
    ;

    companion object {
        /** The side of the "serveSide" value of result.json ("deuce" or "ad"), or null. */
        fun of(name: String?): ServeSide? = entries.firstOrNull { it.text == name }

        /**
         * The side that the score gives a point after [pointsInGame] points of its game: deuce after an even count, ad
         * after an odd count. A tie-break uses the same rule with its own count of points.
         */
        fun afterPoints(pointsInGame: Int): ServeSide = if (pointsInGame % 2 == 0) DEUCE else AD
    }
}

/**
 * The check of the server and the serve side of each point against the score (A87, A74 review item 11). The score gives
 * the server of the game and the side of each point. The detection gives the server that it saw and the side (A86).
 * A point that does not agree is a clue for a missed or a false point, or for a wrong server mark.
 */
internal object ReviewServeCheck {
    /**
     * What does not agree in a point. [scoreServer] and [detectedServer] are set when the servers do not agree,
     * [scoreSide] and [detectedSide] when the sides do not agree.
     */
    data class Result(
        val scoreServer: Int? = null,
        val detectedServer: Int? = null,
        val scoreSide: ServeSide? = null,
        val detectedSide: ServeSide? = null,
    ) {
        val serverOff: Boolean get() = scoreServer != null
        val sideOff: Boolean get() = scoreSide != null
        val any: Boolean get() = serverOff || sideOff
    }

    /** The check of one point. A value that is not known (null) gives no disagreement. */
    fun check(scoreServer: Int?, detectedServer: Int?, scoreSide: ServeSide?, detectedSide: ServeSide?): Result {
        val server = scoreServer != null && detectedServer != null && scoreServer != detectedServer
        val side = scoreSide != null && detectedSide != null && scoreSide != detectedSide
        return Result(
            scoreServer = scoreServer.takeIf { server },
            detectedServer = detectedServer.takeIf { server },
            scoreSide = scoreSide.takeIf { side },
            detectedSide = detectedSide.takeIf { side },
        )
    }

    /** The tag of a point in the list: "Server", "Side", or "Server, side". Null when the point agrees. */
    fun tag(result: Result): String? = when {
        result.serverOff && result.sideOff -> "Server, side"
        result.serverOff -> "Server"
        result.sideOff -> "Side"
        else -> null
    }

    /** The counts in the list header, for example " · 3 server · 2 side". Empty when all points agree. */
    fun headerText(results: Collection<Result>): String {
        val servers = results.count { it.serverOff }
        val sides = results.count { it.sideOff }
        return (if (servers > 0) " · $servers server" else "") + (if (sides > 0) " · $sides side" else "")
    }

    /** The serve side line of the selected point. [scoreSide] null: the score gives no side. */
    fun sideText(scoreSide: ServeSide?, detectedSide: ServeSide?): String = when {
        scoreSide == null && detectedSide == null -> " "
        scoreSide == null -> "Serve side: not known in the score · the detection saw ${detectedSide!!.text}"
        detectedSide == null || detectedSide == scoreSide -> "Serve side: ${scoreSide.text}"
        else -> "Serve side: ${scoreSide.text} · the detection saw ${detectedSide.text}"
    }

    const val HEADER_TIP =
        "Server: the points where the detected server is not the server of the score. " +
            "Side: the points where the detected serve side is not the side of the score " +
            "(deuce after an even count of points in the game, ad after an odd count). " +
            "A point that does not agree can show a missed point, a false point, or a wrong server mark."
}
