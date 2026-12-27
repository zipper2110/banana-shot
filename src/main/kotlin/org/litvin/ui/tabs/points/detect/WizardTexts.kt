package org.litvin.ui.tabs.points.detect

import org.litvin.autodetect.DetectStage
import org.litvin.autodetect.ImportPlan
import org.litvin.autodetect.PlanStage
import org.litvin.autodetect.SkipReason
import org.litvin.i18n.tr

/**
 * The texts of the detection wizard (A136, A147). Casual and simple words, as in the site copy. The user (2026-12-11):
 * all texts are catalog texts ("detect.wiz.*").
 */
internal object WizardTexts {
    val TITLE get() = DetectTexts.DETECT
    val SUB get() = tr("detect.wizard.sub")

    val ROW_EARLIER get() = tr("detect.wiz.row.earlier")
    val ROW_NOTICE get() = tr("detect.wiz.row.notice")
    val ROW_RANGE get() = tr("detect.wiz.row.range")
    val ROW_PLAYERS_SCORE get() = tr("detect.wiz.row.playersScore")
    val ROW_DETECTION get() = tr("detect.wiz.row.detection")
    val ROW_IDENTIFY get() = tr("detect.wiz.row.identify")
    val ROW_REVIEW get() = tr("detect.wiz.row.review")
    val ROW_FAILED get() = tr("detect.wiz.row.failed")
    val ROW_STOPPED get() = tr("detect.wiz.row.stopped")
    val NEXT get() = tr("detect.wiz.next")
    val BACK get() = tr("detect.wiz.back")
    val CANCEL get() = tr("detect.wiz.cancel")
    val CLOSE get() = tr("detect.wiz.close")
    val STOP get() = tr("detect.wiz.stop")
    val EARLIER_TITLE get() = tr("detect.wiz.earlier.title")
    val EARLIER_TITLE_FINISHED get() = tr("detect.wiz.earlier.titleFinished")
    val REVIEW_GROUP get() = tr("detect.wiz.review.group")
    val REVIEW_POINTS get() = tr("detect.wiz.review.points")
    val REVIEW_STATE get() = tr("detect.wiz.review.state")
    val REVIEW_ASK get() = tr("detect.wiz.review.ask")
    val REVIEW_DONE get() = tr("detect.wiz.review.done")
    val START_REVIEW get() = tr("detect.wiz.review.start")
    val CONTINUE_REVIEW get() = tr("detect.wiz.review.continue")
    val BACK_TO_REVIEW get() = tr("detect.wiz.review.backTo")
    val EARLIER_STATE get() = tr("detect.wiz.earlier.state")
    val EARLIER_ERROR get() = tr("detect.wiz.earlier.error")
    val EARLIER_DONE get() = tr("detect.wiz.earlier.done")
    val EARLIER_DETECTED get() = tr("detect.wiz.earlier.detected")
    val EARLIER_ADDED get() = tr("detect.wiz.earlier.added")
    val EARLIER_TIME get() = tr("detect.wiz.earlier.time")
    val EARLIER_AGAIN get() = tr("detect.wiz.earlier.again")
    val EARLIER_CHECKING get() = tr("detect.wiz.earlier.checking")
    val CONTINUE get() = tr("detect.wiz.continue")
    val CONTINUE_TIP get() = tr("detect.wiz.continue.tip")
    val USE_RESULT get() = tr("detect.wiz.useResult")
    val USE_RESULT_TIP get() = tr("detect.wiz.useResult.tip")
    val YES get() = tr("detect.wiz.yes")
    val NOT_YET get() = tr("detect.wiz.notYet")
    val STATE_FINISHED get() = tr("detect.wiz.state.finished")
    val STATE_PARTIAL get() = tr("detect.wiz.state.partial")
    val NOTICE_TITLE get() = tr("detect.wiz.notice.title")
    val NOTICE_APPS get() = tr("detect.wiz.notice.apps")

    /** A197 item 27: singles work best; doubles can miss more points, mostly short ones (E467). */
    val NOTICE_DOUBLES get() = tr("detect.wiz.notice.doubles")

    /** The detection is only for tennis (the author, 2026-12-27): the foot of step 0 and the refused start. */
    val ONLY_TENNIS get() = tr("detect.wiz.onlyTennis")

    /** The preview note of step 1 (the user, 2026-12-15: it replaces the popup at the first use) and its feedback link. */
    val NOTICE_PREVIEW get() = tr("detect.wiz.notice.preview")
    val SEND_FEEDBACK get() = tr("detect.preview.feedback")

    /** The start of the feedback text from the preview note. */
    val FEEDBACK_START get() = tr("detect.preview.report")

    /** The card of step 1: the detection runs on this computer (the user, 2026-12-14, "Local detection card (user)"). */
    val NOTICE_LOCAL_TITLE get() = tr("detect.wiz.notice.local.title")
    val NOTICE_LOCAL_TEXT get() = tr("detect.wiz.notice.local.text")
    val RANGE_NEXT_TIP get() = tr("detect.wiz.range.nextTip")
    val NO_VIDEO get() = tr("detect.wiz.range.noVideo")
    val WHAT get() = tr("detect.wiz.what")
    val MORE_OPTIONS get() = tr("detect.wiz.options")
    val BEFORE get() = tr("detect.wiz.clips.before")
    val AFTER get() = tr("detect.wiz.clips.after")
    /** One entry for both clip times in the closed "More options" block. */
    val BEFORE_AND_AFTER get() = tr("detect.wiz.clips.both")
    /** B-83: the switch of the deep search in "More options" and its help text. */
    val DEEP_SEARCH get() = tr("detect.wiz.deep")
    val DEEP_SEARCH_HELP get() = tr("detect.wiz.deep.help")
    /** B-85: the switch of the GPU in "More options", its help text, and the words of the "Runs on" line. */
    val USE_GPU get() = tr("detect.wiz.gpu")
    val USE_GPU_HELP get() = tr("detect.wiz.gpu.help")
    val RUNS_ON_CPU get() = tr("detect.wiz.runsOn.cpu")
    val RUNS_ON_GPU_OFF get() = tr("detect.wiz.runsOn.off")

    /** "Runs on: <device>": the template with [RunsOnLine.MARK] at the device, and the device. */
    fun runsOn(device: String) = tr("detect.wiz.runsOn", "device" to RunsOnLine.MARK) to device

    /** "Runs on: <device>. This computer has no GPU that the detection can use." */
    fun runsOnNoGpu(device: String) = tr("detect.wiz.runsOn.noGpu", "device" to RunsOnLine.MARK) to device
    val START get() = tr("detect.wiz.start")
    val NO_RESULT get() = tr("detect.wiz.noResult")
    val NEEDS_VIDEO get() = tr("detect.wiz.needsVideo")
    val ALREADY_RUNNING get() = tr("detect.wiz.alreadyRunning")
    val STOPPED get() = tr("detect.wiz.stopped")
    val TOTAL get() = tr("detect.wiz.total")
    val STOP_TIP get() = tr("detect.wiz.stop.tip")
    val CLOSE_RUN_TIP get() = tr("detect.wiz.close.runTip")
    val FAILED_TITLE get() = tr("detect.wiz.failed.title")
    val STOPPED_TITLE get() = tr("detect.wiz.stopped.title")
    val WHAT_HAPPENED get() = tr("detect.wiz.failed.whatHappened")
    val FAILED_STEP get() = tr("detect.wiz.failed.step")
    val STOPPED_STEP get() = tr("detect.wiz.stopped.step")
    val LOG_FILE get() = tr("detect.wiz.failed.logFile")
    val SAVED_NOTE get() = tr("detect.wiz.failed.savedNote")
    val TRY_AGAIN get() = tr("detect.wiz.tryAgain")
    val TRY_AGAIN_TIP get() = tr("detect.wiz.tryAgain.tip")
    val START_OVER get() = tr("detect.wiz.startOver")
    val IMPORT_FAILED get() = tr("detect.wiz.importFailed")
    val IMPORT_NOTE get() = tr("detect.wiz.failed.importNote")
    val IMPORT_NOTE_OVER get() = tr("detect.wiz.failed.importNoteOver")
    val START_OVER_TIP get() = tr("detect.wiz.startOver.tip")

    /** The reason why the range step has no Next: the range is shorter than [seconds]. */
    fun rangeTooShort(seconds: Int) = tr("detect.range.tooShort", "seconds" to seconds)

    /** The note of the failed page when the range of the run is shorter than [seconds]: "Try again" cannot help. */
    fun rangeTooShortNote(seconds: Int) = tr("detect.wiz.failed.rangeNote", "seconds" to seconds)
    val NO_POINTS_TITLE get() = tr("detect.wiz.noPoints.title")
    val OPEN_REVIEW get() = tr("detect.wiz.openReview")

    fun reviewCounts(detected: Int, reviewed: Int) = tr("detect.wiz.review.counts", "detected" to detected, "reviewed" to reviewed)
    fun stoppedBefore(stage: String) = tr("detect.wiz.earlier.stoppedBefore", "stage" to stage)

    /** A152: the reason of a step that runs again, from the reason code of its plan stage. */
    fun againReason(stage: PlanStage): String = when (stage.reason) {
        PlanStage.Reason.KEY -> tr("detect.wiz.again.key")
        PlanStage.Reason.RANGE -> tr("detect.wiz.again.range")
        PlanStage.Reason.FOLLOWS -> stage.after?.let(EarlierRun::stage)?.let { tr("detect.wiz.again.after", "stage" to DetectTexts.stage(it)) }
            ?: tr("detect.wiz.again.earlier")
        PlanStage.Reason.FORCE -> tr("detect.wiz.again.force")
        PlanStage.Reason.NO_FILE -> tr("detect.wiz.again.noFile")
        else -> stage.reason
    }

    /** The "Runs again" line: each step with its reason. */
    fun runsAgain(steps: List<Pair<DetectStage, PlanStage>>) =
        steps.joinToString(", ") { (step, stage) -> tr("detect.wiz.again.item", "step" to DetectTexts.stage(step), "reason" to againReason(stage)) }
    fun stateStopped(stage: String?) = if (stage == null) tr("detect.wiz.state.notFinished") else tr("detect.wiz.state.stoppedDuring", "stage" to stage)
    fun stateFailed(stage: String?) = if (stage == null) tr("detect.wiz.state.failed") else tr("detect.wiz.state.failedDuring", "stage" to stage)
    fun doneSteps(done: Int, all: Int) = tr("detect.wiz.doneSteps", "done" to done, "all" to all)
    fun stepsSaved(done: Int, all: Int) = tr("detect.wiz.failed.stepsSaved", "done" to done, "all" to all)
    fun rallies(count: Int) = tr("detect.wiz.rallies", "count" to count)

    /** The note of the run step: the run lock (the user, 2026-12-17) keeps the other tabs locked while the run goes on. */
    val NOTICE_CLOSE get() = tr("detect.tab.runNote")

    /** The note of a start button while an export runs or waits (the user, 2026-12-17). */
    val EXPORTS_BUSY get() = tr("detect.exportsBusy.note")
    val OPEN_EXPORT get() = tr("detect.exportsBusy.openExport")

    fun beforeAndAfter(beforeMs: Int, afterMs: Int) =
        tr("detect.wiz.clips.both.value", "before" to seconds(beforeMs / 1000.0), "after" to seconds(afterMs / 1000.0))
    /** The recommended value of a setting (the value of a new user): "Recommended: 0.5 s". */
    fun recommended(value: String) = tr("detect.wiz.recommended", "value" to value)
    /** The value of a switch in "More options": "on" or "off". */
    fun onOff(on: Boolean) = tr(if (on) "detect.wiz.on" else "detect.wiz.off")
    fun seconds(value: Double) = if (value == value.toLong().toDouble()) tr("detect.wiz.seconds", "n" to value.toLong()) else tr("detect.wiz.seconds", "n" to value)
    fun failed(message: String) = tr("detect.wiz.failedMessage", "message" to message)
    fun otherProject(name: String) = tr("detect.wiz.otherProject", "name" to name)
    fun noVideoFile(message: String?) = tr("detect.wiz.noVideoFile", "message" to message)
    fun noResultFile(message: String?) = tr("detect.wiz.noResultFile", "message" to message)

    fun noPointsWhy(plan: ImportPlan): String {
        val there = plan.rows.count { it.skipped == SkipReason.OVERLAP }
        val outside = plan.rows.count { it.skipped == SkipReason.OUTSIDE_TRIM }
        return when {
            plan.rows.isEmpty() -> tr("detect.wiz.noPoints.noRally")
            there > 0 && outside > 0 -> tr("detect.wiz.noPoints.both", "there" to there, "outside" to outside)
            there > 0 -> tr("detect.wiz.noPoints.there", "there" to there)
            outside > 0 -> tr("detect.wiz.noPoints.outside", "outside" to outside)
            else -> tr("detect.wiz.noPoints.none")
        }
    }
}
