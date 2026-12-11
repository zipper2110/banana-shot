package org.litvin.ui.tabs.points.detect

import org.litvin.i18n.tr

/** The side of the court from which the server serves (A87). */
internal enum class ServeSide(val text: String) {
    DEUCE("deuce"),
    AD("ad"),
    ;

    /** The name of the side in the app language ([text] is the value of result.json). */
    val label: String
        get() = when (this) {
            DEUCE -> tr("detect.serve.deuce")
            AD -> tr("detect.serve.ad")
        }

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
 *
 * The list marks only the server, and only the place where a disagreement starts (the manager's review of E266): a
 * wrong game end makes all later games disagree, so only the first point of a run of points with another server has
 * a mark. A run of one point is a single point that does not agree. The selected point shows its serve side, but the
 * list has no side marks: the same-side row of A92 does that check from the detection alone (A74 review item 19).
 */
internal object ReviewServeCheck {
    /** The mark of a point in a run of points that do not agree. */
    enum class Place { NONE, START, SINGLE }

    /**
     * What does not agree in a point. [scoreServer] and [detectedServer] are set when the servers do not agree,
     * [scoreSide] and [detectedSide] when the sides do not agree. [serverKnown]: the score and the detection both give
     * the server. [serverPlace]: the mark of the point in its run ([places]). [serverFrom]: the id of the first point of
     * the run of the point.
     */
    data class Result(
        val scoreServer: Int? = null,
        val detectedServer: Int? = null,
        val scoreSide: ServeSide? = null,
        val detectedSide: ServeSide? = null,
        val serverKnown: Boolean = false,
        val serverPlace: Place = Place.NONE,
        val serverFrom: String? = null,
    ) {
        val serverOff: Boolean get() = scoreServer != null
        val sideOff: Boolean get() = scoreSide != null
        val any: Boolean get() = serverOff || sideOff

        /** The point has a mark in the list: a server disagreement starts here, or only this point has another server. */
        val marked: Boolean get() = serverPlace != Place.NONE
    }

    /** The check of one point. A value that is not known (null) gives no disagreement. */
    fun check(scoreServer: Int?, detectedServer: Int?, scoreSide: ServeSide?, detectedSide: ServeSide?): Result {
        val serverKnown = scoreServer != null && detectedServer != null
        val server = serverKnown && scoreServer != detectedServer
        val side = scoreSide != null && detectedSide != null && scoreSide != detectedSide
        return Result(
            scoreServer = scoreServer.takeIf { server },
            detectedServer = detectedServer.takeIf { server },
            scoreSide = scoreSide.takeIf { side },
            detectedSide = detectedSide.takeIf { side },
            serverKnown = serverKnown,
        )
    }

    /**
     * The checks of [ids] (in time order) with the server marks of their runs. A point with a server that is not known
     * does not end a run. A run goes on over the game ends. A point in [reviewed] keeps the server of the score: the user
     * accepted it, so a different detected server there is an error of the detection. It ends a run as a point that
     * agrees and has no mark, so a one-off error does not hide the next run that does not agree (A74 review item 27).
     */
    fun places(ids: List<String>, results: Map<String, Result>, reviewed: Set<String> = emptySet()): Map<String, Result> {
        val out = results.toMutableMap()
        val runs = mutableListOf<List<String>>()
        var run = mutableListOf<String>()
        for (id in ids) {
            val result = results[id] ?: continue
            if (!result.serverKnown) continue
            if (result.serverOff && id !in reviewed) {
                run += id
            } else if (run.isNotEmpty()) {
                runs += run
                run = mutableListOf()
            }
        }
        if (run.isNotEmpty()) runs += run
        runs.forEach { points ->
            points.forEachIndexed { index, id ->
                val place = if (index > 0) Place.NONE else if (points.size == 1) Place.SINGLE else Place.START
                out[id] = out.getValue(id).copy(serverPlace = place, serverFrom = points.first())
            }
        }
        return out
    }

    /**
     * The tag of a point in the list: "Server from here" or "Server". Null when the point has no mark. The [short] tag
     * has no "from here", for a row with little space.
     */
    fun tag(result: Result, short: Boolean = false): String? = when (result.serverPlace) {
        Place.START -> if (short) tr("detect.serve.tag") else tr("detect.serve.tagFrom")
        Place.SINGLE -> tr("detect.serve.tag")
        Place.NONE -> null
    }

    /** The count of the places (not of the points) in the list header, for example " · 3 server". Empty: none. */
    fun headerText(results: Collection<Result>): String =
        results.count { it.marked }.takeIf { it > 0 }?.let { " · " + tr("detect.serve.header", "count" to it.toString()) } ?: ""

    /**
     * The note of the selected point: what its mark means, or the point where its run starts. [number] gives the
     * number of a point in the list. A space when the server of the point agrees.
     */
    fun noteText(id: String, result: Result, number: (String) -> Int?): String = when (result.serverPlace) {
        Place.START -> tr("detect.serve.noteStart")
        Place.SINGLE -> tr("detect.serve.noteSingle")
        Place.NONE -> result.serverFrom?.takeIf { it != id }?.let(number)?.let { tr("detect.serve.noteBroke", "number" to it.toString()) } ?: " "
    }

    /** The serve side line of the selected point. [scoreSide] null: the score gives no side. */
    fun sideText(scoreSide: ServeSide?, detectedSide: ServeSide?): String = when {
        scoreSide == null && detectedSide == null -> " "
        scoreSide == null -> tr("detect.serve.sideDetected", "detected" to detectedSide!!.label)
        detectedSide == null || detectedSide == scoreSide -> tr("detect.serve.side", "side" to scoreSide.label)
        else -> tr("detect.serve.sideBoth", "side" to scoreSide.label, "detected" to detectedSide.label)
    }

    val HEADER_TIP get() = tr("detect.serve.headerTip", "fromHere" to tr("detect.serve.tagFrom"))
}
