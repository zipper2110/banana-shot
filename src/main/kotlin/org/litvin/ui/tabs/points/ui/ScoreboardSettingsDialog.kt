package org.litvin.ui.tabs.points.ui

import org.litvin.i18n.DisplayFormats
import org.kordamp.ikonli.feather.Feather
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.ScoreboardDisplay
import org.litvin.export.scoreboard.ScoreboardAss
import org.litvin.export.scoreboard.ScoreboardLayouts
import org.litvin.export.watermark.WatermarkAss
import org.litvin.scoring.ScoreboardEnd
import org.litvin.scoring.ScoreboardFont
import org.litvin.scoring.ScoreboardPosition
import org.litvin.scoring.ScoreboardStart
import org.litvin.scoring.ScoreboardSettingsV1
import org.litvin.scoring.ScoreboardStyleId
import org.litvin.scoring.Sport
import org.litvin.ui.commons.AuthorPortrait
import org.litvin.ui.commons.ColorPickerDialog
import org.litvin.ui.commons.DialogGroup
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.MessageDialog
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.ScoreboardSceneImage
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.SliderValueFormat
import org.litvin.ui.commons.SliderValueRow
import org.litvin.ui.commons.Stack
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.TextRun
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiKit
import org.litvin.ui.commons.WrapText
import org.litvin.ui.commons.applyDarkScrollbar
import org.litvin.ui.commons.heightAtWidth
import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dialog
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.GridLayout
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.Window
import java.awt.geom.Line2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.DefaultListCellRenderer
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.AbstractDocument
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.I18n
import org.litvin.i18n.MachineFormats
import org.litvin.i18n.tr

/**
 * Modal "Scoreboard settings" dialog. It sets up the scoreboard: style, title, player colors, serve ball, app credit line,
 * font, position, size, background opacity, accent color, and the start and the end of the board in the video (B-63). The layout comes from design/dialogs-redesign/scoreboard-style.html:
 * the preview and the style gallery on the left, a side panel with three groups on the right.
 *
 * The dialog has two tabs under the title: "Scoreboard", and "Narrator" (B-71, [NarratorSettingsPage]). The tabs change
 * the side panel and the cards under the preview.
 *
 * The dialog shows the result in a 16:9 frame. It also sends each change to the `onPreview` callback,
 * so the video preview can show the change at once.
 */
class ScoreboardSettingsDialog private constructor(
    owner: Window?,
    initial: ScoreboardSettingsV1,
    private val sample: ScoreboardDisplay,
    loadFrame: ((BufferedImage?) -> Unit) -> Unit,
    private val takeCreditRequest: () -> Boolean,
    private val onPreview: (ScoreboardSettingsV1) -> Unit,
    private val videoLanguage: AppLanguage,
    private val timing: TimingContext,
    sport: Sport,
    private val watermarkCorner: (width: Int, height: Int) -> ScoreboardPosition?,
) : JDialog(owner, tr("points.scoreboardSettings"), Dialog.ModalityType.APPLICATION_MODAL) {

    companion object {
        private const val DIALOG_WIDTH = 1120
        private const val DIALOG_HEIGHT = 800
        private const val SIDE_WIDTH = 340

        /** "Start" and "End" are short in all languages: the lists get the room for "20 s after the last point". */
        private const val TIMING_LABEL_WIDTH = 48
        private const val STYLE_COLUMNS = 4

        /** The time between two pictures of the narrator preview. */
        private const val NARRATOR_STEP_MS = 33
        private const val THUMB_HEIGHT = 64
        private const val THUMBNAIL_SCALE = 0.42
        private const val THUMBNAIL_MAX_WIDTH = 150.0
        private const val THUMBNAIL_MAX_HEIGHT = 54.0
        internal val CREDIT_REQUEST_TITLE: String get() = tr("scoreboard.credit.title")
        internal val CREDIT_REQUEST_TEXT: String get() = tr("scoreboard.credit.text")

        /**
         * Shows the dialog and waits until it closes. Returns the new settings after Save,
         * or null after Cancel. [sample] is the score that the previews show. When the sample has no server,
         * the previews show player 1 as the server, so that the "Serve indicator" option has a visible result.
         * [loadFrame] reads the video frame for the previews and calls its argument with the frame, or with null.
         * Until the frame is there, the previews show a drawn court.
         * [takeCreditRequest] returns true when the dialog must ask the user to keep the app credit line,
         * and then marks the request as done. The dialog asks when the user turns the line off.
         * The previews show the texts in [videoLanguage] (B-11 E5-T4).
         * [timing] gives the preview position for "Use the current position", and the points for the timing hint.
         * [sport] sets the text of the badge option: table tennis has the game point and match point badges.
         * [watermarkCorner] gives the corner of the watermark (B-101) in a video of that size with the settings of the last
         * [onPreview], or null when the video has no watermark.
         */
        fun show(
            parent: Component,
            initial: ScoreboardSettingsV1,
            sample: ScoreboardDisplay,
            loadFrame: ((BufferedImage?) -> Unit) -> Unit = {},
            takeCreditRequest: () -> Boolean = { false },
            videoLanguage: AppLanguage = I18n.language,
            timing: TimingContext = TimingContext(),
            sport: Sport = sample.sport,
            watermarkCorner: (width: Int, height: Int) -> ScoreboardPosition? = { _, _ -> null },
            onPreview: (ScoreboardSettingsV1) -> Unit = {},
        ): ScoreboardSettingsV1? {
            val previewSample = if (sample.server == 0) sample.copy(server = 1) else sample
            val dialog = ScoreboardSettingsDialog(
                SwingUtilities.getWindowAncestor(parent), initial.normalized(), previewSample, loadFrame, takeCreditRequest, onPreview, videoLanguage,
                timing, sport, watermarkCorner,
            )
            DialogKit.centerOnScreen(dialog)
            dialog.isVisible = true
            return dialog.result
        }

        /** The dialog with [sample] and no video, for the tests and the pictures. It is not visible. */
        internal fun create(owner: Window?, initial: ScoreboardSettingsV1, sample: ScoreboardDisplay, onPreview: (ScoreboardSettingsV1) -> Unit = {}) =
            ScoreboardSettingsDialog(
                owner, initial.normalized(), sample, {}, { false }, onPreview, I18n.language, TimingContext(), sample.sport, { _, _ -> null },
            )
    }

    private var settings = initial
    private var result: ScoreboardSettingsV1? = null
    private var updatingControls = false

    /** The tabs of the dialog. */
    private enum class Page { SCOREBOARD, NARRATOR }

    private var page = Page.SCOREBOARD
    private val pageChoice = SegmentedChoice(
        "scoreboard-page",
        listOf(
            SegmentedChoice.Option(Page.SCOREBOARD, tr("narrator.page.scoreboard")),
            SegmentedChoice.Option(Page.NARRATOR, tr("narrator.page.narrator")),
        ),
    ).apply {
        selected = Page.SCOREBOARD
        onChange { open(it) }
    }
    private val narrator = NarratorSettingsPage(sample, sport, videoLanguage) { change -> update(change) }
    private val sideCards = CardLayout()
    private val side = JPanel(sideCards).apply { isOpaque = false }

    // The narrator preview plays sample moments while its tab is open.
    private var narratorStart = System.nanoTime()
    private val narratorTimer = Timer(NARRATOR_STEP_MS) { framePreview.repaint() }

    private val styleCards = ScoreboardStyleId.entries.associateWith { StyleCard(it) }
    private val styleGroup = DialogGroup(tr("scoreboard.style"), Material2MZ.STYLE, "scoreboard-style-group")
    private val positionChoice = SegmentedChoice(
        "scoreboard-position",
        ScoreboardPosition.entries.map { position ->
            SegmentedChoice.Option(position, "", tooltip = position.title, glyph = CornerGlyph(position))
        },
    ).apply { onChange { position -> update { it.copy(position = position) } } }

    /** The video frame under the previews, or null while it loads or when ffmpeg cannot read it. */
    private var frame: BufferedImage? = null

    /** A small copy of [frame] for the style cards, so that the cards do not scale the large frame on each paint. */
    private var cardFrame: BufferedImage? = null
    private val titleField = JTextField(16).apply {
        name = "scoreboard-title"
        (document as? AbstractDocument)?.documentFilter = MaxLengthFilter(ScoreboardSettingsV1.MAX_TITLE_LENGTH)
        toolTipText = tr("scoreboard.title.tooltip")
        getAccessibleContext().accessibleName = tr("scoreboard.title")
        // A default title is "not set" (B-11 E3-T18): the field is empty and shows the default title of the app language.
        putClientProperty("JTextField.placeholderText", ScoreboardSettingsV1.DEFAULT_TITLE)
    }
    private val showTitle = SwitchBox(tr("scoreboard.title")).apply {
        name = "scoreboard-show-title"
    }
    private val showPlayerColors = SwitchBox(tr("scoreboard.playerColors")).apply {
        name = "scoreboard-show-player-colors"
        toolTipText = tr("scoreboard.playerColors.tooltip")
    }
    private val showServe = SwitchBox(tr("scoreboard.serve")).apply {
        name = "scoreboard-show-serve"
        toolTipText = tr("scoreboard.serve.tooltip")
    }
    // The same setting turns the badges of each sport on or off: the deciding point in tennis, padel, and beach tennis,
    // and the game point and match point in table tennis.
    private val showDecidingPoint = SwitchBox(
        if (sport.usesRallyScoring) tr("scoreboard.stakesBadge") else tr("scoreboard.decidingPoint"),
    ).apply {
        name = "scoreboard-show-deciding-point"
        toolTipText = if (sport.usesRallyScoring) tr("scoreboard.stakesBadge.tooltip") else tr("scoreboard.decidingPoint.tooltip")
    }
    private val showAppCredit = SwitchBox(tr("scoreboard.appCredit", "credit" to ScoreboardSettingsV1.APP_CREDIT)).apply {
        name = "scoreboard-show-app-credit"
        toolTipText = tr("scoreboard.appCredit.tooltip")
    }
    private val showWatermark = SwitchBox(tr("scoreboard.watermark")).apply {
        name = "scoreboard-show-watermark"
        toolTipText = tr("scoreboard.watermark.tooltip")
    }
    private val fontChoice = JComboBox(ScoreboardFont.entries.map { Option(it, it.title) }.toTypedArray()).apply {
        name = "scoreboard-font"
        DialogKit.styleCombo(this)
        toolTipText = tr("scoreboard.font.tooltip")
        getAccessibleContext().accessibleName = tr("scoreboard.font")
        maximumRowCount = ScoreboardFont.entries.size
        renderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(list: JList<*>?, value: Any?, index: Int, selected: Boolean, focus: Boolean): Component =
                super.getListCellRendererComponent(list, value, index, selected, focus).also { cell ->
                    // Each font shows in its own letters. "Font of the style" uses the font of the list.
                    val family = ((value as? Option<*>)?.value as? ScoreboardFont)?.family
                    if (family != null && list != null) cell.font = Font(family, Font.PLAIN, list.font.size)
                }
        }
    }
    private val sizeRow = SliderValueRow(
        "scoreboard-size", tr("scoreboard.size"), tr("scoreboard.size.tooltip"),
        ScoreboardSettingsV1.MIN_SIZE_PERCENT, ScoreboardSettingsV1.MAX_SIZE_PERCENT, ScoreboardSettingsV1().sizePercent,
        emptyList(), DisplayFormats.percent(ScoreboardSettingsV1.MIN_SIZE_PERCENT), null, DisplayFormats.percent(ScoreboardSettingsV1.MAX_SIZE_PERCENT),
        percentFormat(), first = false,
    )
    private val sizeSlider = sizeRow.slider
    private val opacityRow = SliderValueRow(
        "scoreboard-opacity", tr("scoreboard.background"), tr("scoreboard.background.tooltip"),
        ScoreboardSettingsV1.MIN_OPACITY_PERCENT, 100, ScoreboardLayouts.defaults(initial.style).backgroundOpacityPercent,
        emptyList(), DisplayFormats.percent(ScoreboardSettingsV1.MIN_OPACITY_PERCENT), null, DisplayFormats.percent(100),
        percentFormat(), first = false,
    )
    private val opacitySlider = opacityRow.slider
    private val accentButton = UiButton(tr("comment.color.change")).apply {
        name = "scoreboard-accent"
        toolTipText = tr("scoreboard.accent.tooltip")
    }
    private val accentDefault = UiButton(tr("scoreboard.accent.default"), kind = UiButton.Kind.QUIET).apply {
        name = "scoreboard-accent-default"
        toolTipText = tr("scoreboard.accent.default.tooltip")
    }
    private val accentNote = WrapText("", UiKit.font(11.5f), Palette.FG_3, 1.45f, SIDE_WIDTH - 28)
    private val framePreview = FramePreview()

    private val startChoice = JComboBox(ScoreboardStart.entries.map { Option(it, it.title) }.toTypedArray()).apply {
        name = "scoreboard-start"
        DialogKit.styleCombo(this)
        getAccessibleContext().accessibleName = tr("scoreboard.start")
    }
    private val endChoice = JComboBox(ScoreboardEnd.entries.map { Option(it, it.title) }.toTypedArray()).apply {
        name = "scoreboard-end"
        DialogKit.styleCombo(this)
        getAccessibleContext().accessibleName = tr("scoreboard.end")
    }
    private val startField = timeField("scoreboard-start-time", tr("scoreboard.start"))
    private val endField = timeField("scoreboard-end-time", tr("scoreboard.end"))
    private val startNow = UiButton(tr("scoreboard.time.useCurrent"), kind = UiButton.Kind.QUIET).apply {
        name = "scoreboard-start-use-current"
        toolTipText = tr("scoreboard.time.useCurrent.tooltip", "time" to ScoreboardTimeText.format(timing.positionMs))
    }
    private val endNow = UiButton(tr("scoreboard.time.useCurrent"), kind = UiButton.Kind.QUIET).apply {
        name = "scoreboard-end-use-current"
        toolTipText = tr("scoreboard.time.useCurrent.tooltip", "time" to ScoreboardTimeText.format(timing.positionMs))
    }
    private val timingNote = WrapText("", UiKit.font(11.5f), Palette.FG_3, 1.45f, SIDE_WIDTH - 28).apply {
        name = "scoreboard-timing-note"
    }
    private lateinit var saveButton: UiButton

    // The rows with the time field. They show only for "Fixed time".
    private var startTimeRow: JComponent? = null
    private var endTimeRow: JComponent? = null

    init {
        name = "scoreboard-settings-dialog"
        defaultCloseOperation = DISPOSE_ON_CLOSE

        titleField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = onTitleChanged()
            override fun removeUpdate(e: DocumentEvent) = onTitleChanged()
            override fun changedUpdate(e: DocumentEvent) = onTitleChanged()
        })
        showTitle.addActionListener { update { it.copy(showTitle = showTitle.isSelected) } }
        showAppCredit.addActionListener {
            // The first time the user turns the line off, the app author asks to keep it. The answer applies at once.
            if (!showAppCredit.isSelected && takeCreditRequest()) {
                showAppCredit.isSelected = MessageDialog.confirm(
                    this, CREDIT_REQUEST_TITLE, CREDIT_REQUEST_TEXT,
                    confirmLabel = tr("scoreboard.credit.keep"), cancelLabel = tr("scoreboard.credit.remove"), glyph = Feather.HEART,
                    portrait = AuthorPortrait.image,
                )
            }
            update { it.copy(showAppCredit = showAppCredit.isSelected) }
        }
        showWatermark.addActionListener { update { it.copy(showWatermark = showWatermark.isSelected) } }
        showPlayerColors.addActionListener { update { it.copy(showPlayerColors = showPlayerColors.isSelected) } }
        showServe.addActionListener { update { it.copy(showServe = showServe.isSelected) } }
        showDecidingPoint.addActionListener { update { it.copy(showDecidingPoint = showDecidingPoint.isSelected) } }
        fontChoice.addActionListener {
            val chosen = (fontChoice.selectedItem as? Option<*>)?.value as? ScoreboardFont ?: return@addActionListener
            update { it.copy(font = chosen) }
        }
        sizeSlider.addChangeListener { update { it.copy(sizePercent = sizeSlider.value) } }
        opacitySlider.addChangeListener { update { it.copy(backgroundOpacityPercent = opacitySlider.value) } }
        accentButton.addActionListener {
            val chosen = ColorPickerDialog.pick(this, tr("scoreboard.accent.pick"), Color(accentRgb()))
            if (chosen != null) update { it.copy(accentColorHex = ColorPickerDialog.hex(chosen)) }
        }
        accentDefault.addActionListener { update { it.copy(accentColorHex = null) } }
        startChoice.addActionListener {
            val chosen = (startChoice.selectedItem as? Option<*>)?.value as? ScoreboardStart ?: return@addActionListener
            update { it.copy(start = chosen, startMs = if (chosen == ScoreboardStart.FIXED_TIME) it.startMs ?: currentPositionMs() else it.startMs) }
        }
        endChoice.addActionListener {
            val chosen = (endChoice.selectedItem as? Option<*>)?.value as? ScoreboardEnd ?: return@addActionListener
            update { it.copy(end = chosen, endMs = if (chosen == ScoreboardEnd.FIXED_TIME) it.endMs ?: currentPositionMs() else it.endMs) }
        }
        startNow.addActionListener { update { it.copy(startMs = currentPositionMs()) }.also { showTime(startField, settings.startMs) } }
        endNow.addActionListener { update { it.copy(endMs = currentPositionMs()) }.also { showTime(endField, settings.endMs) } }
        onTyped(startField) { ms -> update { it.copy(startMs = ms) } }
        onTyped(endField) { ms -> update { it.copy(endMs = ms) } }

        saveButton = UiButton(tr("common.save"), kind = UiButton.Kind.LIME).apply {
            name = "scoreboard-save"
            addActionListener {
                // A time that is not valid, or a fixed start after the fixed end, does not save.
                if (timingError() == null) {
                    result = settings.normalized()
                    dispose()
                }
            }
        }
        val cancelButton = UiButton(tr("common.cancel")).apply {
            name = "scoreboard-cancel"
            addActionListener { cancel() }
        }
        val resetButton = UiButton(tr("scoreboard.reset"), Feather.ROTATE_CCW, UiButton.Kind.QUIET).apply {
            name = "scoreboard-reset"
            toolTipText = tr("scoreboard.reset.tooltip")
            addActionListener {
                // The button resets the open tab. The settings of the other tab stay.
                val defaults = ScoreboardSettingsV1()
                if (page == Page.NARRATOR) {
                    update { it.copy(narratorLevel = defaults.narratorLevel, narratorTag = defaults.narratorTag, narratorPopup = defaults.narratorPopup) }
                } else {
                    update { defaults.copy(narratorLevel = it.narratorLevel, narratorTag = it.narratorTag, narratorPopup = it.narratorPopup) }
                    showTime(startField, null)
                    showTime(endField, null)
                }
            }
        }

        side.add(sidePanel(), Page.SCOREBOARD.name)
        side.add(scrollPanel(narrator.side), Page.NARRATOR.name)
        val leftColumn = LeftColumn()
        pageChoice.onChange { leftColumn.revalidate() }
        val body = JPanel(BorderLayout(16, 0)).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(8, DialogKit.PAD_X, 16, DialogKit.PAD_X)
            add(leftColumn, BorderLayout.CENTER)
            add(side, BorderLayout.EAST)
        }
        contentPane = JPanel(BorderLayout()).apply {
            background = Palette.OVERLAY
            add(head(), BorderLayout.NORTH)
            add(body, BorderLayout.CENTER)
            add(DialogKit.footer(right = listOf(resetButton, DialogKit.gap(16), cancelButton, saveButton)), BorderLayout.SOUTH)
        }
        rootPane.defaultButton = saveButton
        DialogKit.onEscape(this) { cancel() }

        showTime(startField, settings.startMs)
        showTime(endField, settings.endMs)
        syncControls()
        pack()
        setSize(fitToScreen(size.height))
        minimumSize = Dimension(900, 620)
        loadFrame { image ->
            if (image != null && isDisplayable) {
                frame = image
                cardFrame = scaledCopy(image, CARD_FRAME_WIDTH)
                framePreview.repaint()
                styleCards.values.forEach { it.repaint() }
            }
        }
        // Show the selected style when the list is longer than the visible part.
        SwingUtilities.invokeLater {
            styleCards[settings.style]?.let { it.scrollRectToVisible(Rectangle(0, 0, it.width, it.height)) }
            saveButton.requestFocusInWindow()
        }
    }

    /**
     * The dialog size: 1120 × 800, or less on a small screen. When the side panel needs more than 800 px
     * and the screen has the space, the dialog is taller, so that the side panel does not scroll.
     * [packedHeight] is the height that shows all of the side panel.
     */
    private fun fitToScreen(packedHeight: Int): Dimension {
        val height = max(DIALOG_HEIGHT, packedHeight)
        return runCatching {
            val config = graphicsConfiguration ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            val insets = toolkit.getScreenInsets(config)
            Dimension(
                min(DIALOG_WIDTH, config.bounds.width - insets.left - insets.right - 40),
                min(height, config.bounds.height - insets.top - insets.bottom - 40),
            )
        }.getOrDefault(Dimension(DIALOG_WIDTH, height))
    }

    /** Opens [next]. The narrator preview starts from its first moment. */
    private fun open(next: Page) {
        page = next
        sideCards.show(side, next.name)
        styleGroup.isVisible = next == Page.SCOREBOARD
        narrator.gallery.isVisible = next == Page.NARRATOR
        narratorStart = System.nanoTime()
        playNarrator()
        framePreview.repaint()
    }

    private fun playNarrator() {
        val play = page == Page.NARRATOR && narrator.isPlaying
        if (play && !narratorTimer.isRunning) narratorTimer.start()
        if (!play) narratorTimer.stop()
    }

    override fun dispose() {
        narratorTimer.stop()
        super.dispose()
    }

    /** A copy of [image] that is [width] px wide. It scales in steps of one half, so the small copy stays sharp. */
    private fun scaledCopy(image: BufferedImage, width: Int): BufferedImage {
        var current = image
        while (current.width > width) {
            val w = max(width, current.width / 2)
            val h = max(1, (current.height.toLong() * w / current.width).toInt())
            val next = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            val g = next.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.drawImage(current, 0, 0, w, h, null)
            } finally {
                g.dispose()
            }
            current = next
        }
        return current
    }

    /** The title with a line that tells how the preview works, and the tabs at the right. */
    private fun head(): JComponent = JPanel(BorderLayout()).apply {
        isOpaque = false
        add(titleLine(), BorderLayout.CENTER)
        add(
            JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
                isOpaque = false
                border = BorderFactory.createEmptyBorder(12, 0, 2, DialogKit.PAD_X)
                add(pageChoice)
            },
            BorderLayout.EAST,
        )
    }

    private fun titleLine(): JComponent = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        (layout as FlowLayout).alignOnBaseline = true
        border = BorderFactory.createEmptyBorder(16, DialogKit.PAD_X, 6, DialogKit.PAD_X)
        add(JLabel(tr("points.scoreboardSettings")).apply {
            font = UiKit.font(15f, UiKit.Weight.SEMIBOLD)
            foreground = Palette.FG
        })
        add(JLabel("   " + tr("scoreboard.preview.note")).apply {
            font = UiKit.font(12f)
            foreground = Palette.FG_3
        })
    }

    private fun sidePanel(): JComponent {
        val onBoard = DialogGroup(tr("scoreboard.onBoard"), Material2MZ.TEXT_FIELDS, labelWidth = 92).apply {
            wide(showTitle)
            indented(DialogKit.inputBox(titleField, 32), left = 54)
            wide(showPlayerColors, line = true)
            wide(showServe)
            wide(showDecidingPoint)
            wide(showAppCredit)
            wide(showWatermark)
            row(tr("scoreboard.font"), fontChoice, line = true)
        }
        val place = DialogGroup(tr("scoreboard.placeAndSize"), Material2MZ.PICTURE_IN_PICTURE, labelWidth = 92).apply {
            row(tr("scoreboard.position"), positionChoice)
            custom(sizeRow)
            custom(opacityRow)
        }
        val accent = DialogGroup(tr("scoreboard.accent"), Material2MZ.PALETTE, labelWidth = 92).apply {
            wide(JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
                isOpaque = false
                (layout as FlowLayout).hgap = 0
                add(accentButton)
                add(DialogKit.gap(8))
                add(accentDefault)
            })
            text(accentNote, top = 0)
        }
        val shown = DialogGroup(tr("scoreboard.timing"), Material2MZ.SCHEDULE, "scoreboard-timing-group", labelWidth = TIMING_LABEL_WIDTH).apply {
            row(tr("scoreboard.start"), startChoice)
            startTimeRow = indented(timeRow(startField, startNow), left = 14)
            row(tr("scoreboard.end"), endChoice, line = true)
            endTimeRow = indented(timeRow(endField, endNow), left = 14)
            text(timingNote, top = 0)
        }
        val column = Stack().apply {
            add(onBoard, gapAfter = 12)
            add(shown, gapAfter = 12)
            add(place, gapAfter = 12)
            add(accent)
        }
        return scrollPanel(column)
    }

    private fun scrollPanel(column: JComponent): JComponent = DialogKit.scrollBody(column).apply {
        // The preferred height shows all groups. The dialog uses it when the screen is tall enough.
        preferredSize = Dimension(SIDE_WIDTH + 8, heightAtWidth(column, SIDE_WIDTH + 8) + 2)
        viewport.background = Palette.OVERLAY
    }

    /** A field for a fixed time, with a red border while its text is not a time. */
    private fun timeField(componentName: String, label: String) = JTextField(8).apply {
        name = componentName
        toolTipText = tr("scoreboard.time.tooltip")
        getAccessibleContext().accessibleName = label
        putClientProperty("JTextField.placeholderText", "hh:mm:ss")
    }

    /** The time field and the "Use the current position" button of a fixed time. */
    private fun timeRow(field: JTextField, useCurrent: UiButton): JComponent = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        add(DialogKit.inputBox(field, 32, hasError = { field.isEnabled && ScoreboardTimeText.parse(field.text) == null }).apply {
            preferredSize = Dimension(100, preferredSize.height)
        })
        add(DialogKit.gap(8))
        add(useCurrent)
    }

    /** Calls [onTime] with the time of each typed text that is a time. */
    private fun onTyped(field: JTextField, onTime: (Long) -> Unit) {
        field.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = typed()
            override fun removeUpdate(e: DocumentEvent) = typed()
            override fun changedUpdate(e: DocumentEvent) = typed()

            private fun typed() {
                if (updatingControls) return
                val ms = ScoreboardTimeText.parse(field.text)
                if (ms != null) onTime(ms) else syncControls()
                field.parent?.repaint()
            }
        })
    }

    /** Puts [ms] into [field] without a change of the settings. A null time leaves the field empty. */
    private fun showTime(field: JTextField, ms: Long?) {
        val text = ms?.let(ScoreboardTimeText::format).orEmpty()
        if (field.text == text) return
        updatingControls = true
        try {
            field.text = text
        } finally {
            updatingControls = false
        }
        syncControls()
    }

    /** The preview position when the dialog opened, in whole seconds, so that the field shows the same time. */
    private fun currentPositionMs(): Long = timing.positionMs.coerceAtLeast(0L) / 1000 * 1000

    /** The error of the start and the end settings, or null when the dialog can save them. */
    private fun timingError(): String? {
        val fixedStart = settings.start == ScoreboardStart.FIXED_TIME
        val fixedEnd = settings.end == ScoreboardEnd.FIXED_TIME
        if ((fixedStart && ScoreboardTimeText.parse(startField.text) == null) || (fixedEnd && ScoreboardTimeText.parse(endField.text) == null)) {
            return tr("scoreboard.time.invalid")
        }
        if (settings.hasFixedStartAfterEnd()) return tr("scoreboard.time.startAfterEnd")
        return null
    }

    /** The hint when some points have no board, or null when all points have it. */
    private fun timingHint(): String? {
        val startMs = settings.startMs?.takeIf { settings.start == ScoreboardStart.FIXED_TIME }
        val endMs = settings.endMs?.takeIf { settings.end == ScoreboardEnd.FIXED_TIME }
        val lateStart = startMs != null && timing.firstPointStartMs != null && startMs > timing.firstPointStartMs
        val earlyEnd = endMs != null && timing.lastPointEndMs != null && endMs < timing.lastPointEndMs
        // The hint tells which setting hides the board: a late start, an early end, or both.
        val texts = listOfNotNull(
            tr("scoreboard.time.lateStart").takeIf { lateStart },
            tr("scoreboard.time.earlyEnd").takeIf { earlyEnd },
        )
        return texts.joinToString(" ").ifEmpty { null }
    }

    private fun percentFormat() = SliderValueFormat(
        unit = "%",
        step = 1,
        toText = { it.toString() },
        fromText = { SliderValueFormat.parse(it, "%")?.roundToInt() },
    )

    private fun onTitleChanged() {
        val text = titleField.text
        update { it.copy(title = if (ScoreboardSettingsV1.isDefaultTitle(text)) ScoreboardSettingsV1.DEFAULT_TITLE else text) }
    }

    /** Closes without a result. The caller restores the saved settings on the video. */
    private fun cancel() = dispose()

    /** Applies [change] to the settings, then refreshes the controls and the previews. */
    private fun update(change: (ScoreboardSettingsV1) -> ScoreboardSettingsV1) {
        if (updatingControls) return
        settings = change(settings)
        syncControls()
        onPreview(settings.normalized())
    }

    private fun syncControls() {
        updatingControls = true
        try {
            val defaults = ScoreboardLayouts.defaults(settings.style)
            styleCards.forEach { (style, card) -> card.isSelected = style == settings.style }
            styleGroup.showNote(settings.style.title)
            positionChoice.selected = settings.position
            // The field stays empty for a default title. A typed default text stays as typed until the next open.
            val shownTitle = if (settings.hasDefaultTitle()) "" else settings.title
            val sameValue = settings.hasDefaultTitle() && ScoreboardSettingsV1.isDefaultTitle(titleField.text)
            if (!sameValue && titleField.text != shownTitle) titleField.text = shownTitle
            showTitle.isSelected = settings.showTitle
            titleField.isEnabled = settings.showTitle
            showAppCredit.isSelected = settings.showAppCredit
            showWatermark.isSelected = settings.showWatermark
            showPlayerColors.isSelected = settings.showPlayerColors
            showServe.isSelected = settings.showServe
            showDecidingPoint.isSelected = settings.showDecidingPoint
            fontChoice.selectedItem = fontChoice.options().first { it.value == settings.font }
            sizeSlider.value = settings.sizePercent
            // The default of the background slider is the opacity of the style.
            opacityRow.default = defaults.backgroundOpacityPercent
            opacitySlider.value = settings.backgroundOpacityPercent ?: defaults.backgroundOpacityPercent
            val accent = Color(accentRgb())
            accentButton.swatch = accent
            accentButton.detail = ColorPickerDialog.hex(accent)
            accentDefault.isEnabled = settings.accentColorHex != null
            startChoice.selectedItem = startChoice.options().first { it.value == settings.start }
            endChoice.selectedItem = endChoice.options().first { it.value == settings.end }
            val fixedStart = settings.start == ScoreboardStart.FIXED_TIME
            val fixedEnd = settings.end == ScoreboardEnd.FIXED_TIME
            startField.isEnabled = fixedStart
            startNow.isEnabled = fixedStart
            endField.isEnabled = fixedEnd
            endNow.isEnabled = fixedEnd
            showRow(startTimeRow, fixedStart)
            showRow(endTimeRow, fixedEnd)
            if (fixedStart && startField.text.isEmpty()) settings.startMs?.let { startField.text = ScoreboardTimeText.format(it) }
            if (fixedEnd && endField.text.isEmpty()) settings.endMs?.let { endField.text = ScoreboardTimeText.format(it) }
            val error = timingError()
            val hint = timingHint()
            timingNote.runs = listOf(
                // An error is red, a hint about points with no board is a warning, and the note is gray.
                TextRun(
                    error ?: hint ?: tr("scoreboard.time.note"),
                    UiKit.font(11.5f),
                    when {
                        error != null -> Palette.RED
                        hint != null -> Palette.YELLOW
                        else -> Palette.FG_3
                    },
                ),
            )
            if (::saveButton.isInitialized) saveButton.isEnabled = error == null
            val styleHex = MachineFormats.format("#%06X", defaults.accentRgb and 0xFFFFFF)
            accentNote.runs = listOf(
                TextRun(
                    if (settings.normalized().accentColorHex != null) tr("scoreboard.accent.own", "style" to settings.style.title, "color" to styleHex)
                    else tr("scoreboard.accent.style", "style" to settings.style.title),
                    UiKit.font(11.5f),
                    Palette.FG_3,
                ),
            )
            styleCards.forEach { (style, card) ->
                // A style card shows that style with the other current settings.
                val cardSettings = settings.copy(style = style, backgroundOpacityPercent = null, sizePercent = 100)
                val scene = I18n.inVideo(videoLanguage) { ScoreboardLayouts.scene(sample, cardSettings) }
                // Wide or tall styles get a smaller thumbnail, so that every card has the same size.
                val scale = minOf(THUMBNAIL_SCALE, THUMBNAIL_MAX_WIDTH / scene.width, THUMBNAIL_MAX_HEIGHT / scene.height)
                card.thumbnail = ScoreboardSceneImage.render(scene, scale)
            }
            narrator.sync(settings)
            playNarrator()
            framePreview.repaint()
        } finally {
            updatingControls = false
        }
    }

    /** Shows or hides a time row, and lays out the group again when the row changes. */
    private fun showRow(row: JComponent?, visible: Boolean) {
        if (row == null || row.isVisible == visible) return
        row.isVisible = visible
        row.parent?.let {
            it.revalidate()
            it.repaint()
        }
    }

    private fun <T> JComboBox<Option<T>>.options(): List<Option<T>> = (0 until itemCount).map { getItemAt(it) }

    private fun accentRgb(): Int {
        val hex = settings.normalized().accentColorHex
        return hex?.removePrefix("#")?.toIntOrNull(16) ?: ScoreboardLayouts.defaults(settings.style).accentRgb
    }

    /** The preview on the top and the style gallery under it. The preview keeps 16:9. */
    private inner class LeftColumn : JPanel(null) {
        private val stage = Stage()
        private val gallery = GalleryPanel().apply {
            ScoreboardStyleId.entries.forEach { add(styleCards.getValue(it)) }
        }
        private val galleryScroll = JScrollPane(gallery).apply {
            name = "scoreboard-style-list"
            border = BorderFactory.createEmptyBorder()
            isOpaque = false
            viewport.isOpaque = false
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 24
            runCatching { applyDarkScrollbar(this, Palette.CARD) }
        }

        init {
            isOpaque = false
            styleGroup.fill(galleryScroll)
            add(stage)
            add(styleGroup)
            add(narrator.gallery)
            narrator.gallery.isVisible = false
        }

        override fun doLayout() {
            val stageHeight = min(width * 9 / 16, height - GAP - MIN_GALLERY).coerceAtLeast(120)
            stage.setBounds(0, 0, width, stageHeight)
            styleGroup.setBounds(0, stageHeight + GAP, width, max(0, height - stageHeight - GAP))
            narrator.gallery.bounds = styleGroup.bounds
        }

        override fun getPreferredSize() = Dimension(600, 600)
    }

    /** The black stage with the 16:9 frame in its middle, like the video area of the tabs. */
    private inner class Stage : JPanel(null) {
        init {
            isOpaque = false
            add(framePreview)
        }

        override fun doLayout() {
            val frameWidth = min(width.toDouble(), height * 16.0 / 9.0)
            val frameHeight = frameWidth * 9.0 / 16.0
            framePreview.setBounds(
                ((width - frameWidth) / 2).roundToInt(), ((height - frameHeight) / 2).roundToInt(),
                frameWidth.roundToInt(), frameHeight.roundToInt(),
            )
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                UiKit.paintBox(g2, 0, 0, width, height, 6, Palette.VIDEO_BG, Palette.LINE)
            } finally {
                g2.dispose()
            }
        }
    }

    /** The style cards in 4 columns. The panel follows the width of the scroll pane. */
    private class GalleryPanel : JPanel(GridLayout(0, STYLE_COLUMNS, 8, 8)), Scrollable {
        init {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(4, 12, 12, 12)
        }

        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = 24
        override fun getScrollableBlockIncrement(visibleRect: Rectangle, orientation: Int, direction: Int) = max(24, visibleRect.height - 24)
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }

    /** One style of the gallery: the thumbnail of the board and the style name. */
    private inner class StyleCard(private val style: ScoreboardStyleId) : JButton(style.title) {
        var thumbnail: BufferedImage? = null
            set(value) {
                field = value
                repaint()
            }

        init {
            name = "scoreboard-style-${style.name.lowercase().replace('_', '-')}"
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isOpaque = false
            isRolloverEnabled = true
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            toolTipText = style.title
            addActionListener { update { it.copy(style = style) } }
        }

        override fun getPreferredSize() = Dimension(150, 6 + THUMB_HEIGHT + 6 + 16 + 7)

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val hover = model.isRollover
                val fill = when {
                    isSelected -> Palette.LIME_ROW
                    hover -> Palette.OVERLAY
                    else -> Palette.PANEL_DIM
                }
                UiKit.paintBox(g2, 0, 0, width, height, 6, fill, if (isSelected) Palette.LIME else Palette.LINE)
                if (isSelected) UiKit.paintBox(g2, 1, 1, width - 2, height - 2, 5, null, Palette.LIME)
                if (isFocusOwner && !isSelected) UiKit.paintBox(g2, 0, 0, width, height, 6, null, Palette.LIME_LINE)
                val thumbX = 6
                val thumbW = width - 12
                val clip = RoundRectangle2D.Double(thumbX.toDouble(), 6.0, thumbW.toDouble(), THUMB_HEIGHT.toDouble(), 8.0, 8.0)
                g2.paint = GradientPaint(0f, 6f, Palette.COURT_GRASS, 0f, 6f + THUMB_HEIGHT, Palette.COURT_GRASS_DARK)
                g2.fill(clip)
                val old = g2.clip
                g2.clip(clip)
                // The video frame fills the thumbnail, and the parts outside the thumbnail are cut off.
                cardFrame?.let { image ->
                    val scale = max(thumbW.toDouble() / image.width, THUMB_HEIGHT.toDouble() / image.height)
                    val w = (image.width * scale).roundToInt()
                    val h = (image.height * scale).roundToInt()
                    g2.drawImage(image, thumbX + (thumbW - w) / 2, 6 + (THUMB_HEIGHT - h) / 2, w, h, null)
                }
                thumbnail?.let { image ->
                    val scale = min(1.0, min((thumbW - 8.0) / image.width, (THUMB_HEIGHT - 8.0) / image.height))
                    val w = (image.width * scale).roundToInt()
                    val h = (image.height * scale).roundToInt()
                    g2.drawImage(image, thumbX + (thumbW - w) / 2, 6 + (THUMB_HEIGHT - h) / 2, w, h, null)
                }
                g2.clip = old
                val font = UiKit.font(12f, UiKit.Weight.SEMIBOLD)
                val label = UiKit.ellipsize(style.title, font, width - 12f)
                UiKit.drawText(
                    g2, label, font, if (isSelected || hover) Palette.FG else Palette.FG_2,
                    (width - UiKit.textWidth(label, font)) / 2f, 6f + THUMB_HEIGHT + 4f, 16f,
                )
            } finally {
                g2.dispose()
            }
        }
    }

    /** A small 16:9 frame with the board in one corner, for a segment of the Position choice. */
    private class CornerGlyph(private val position: ScoreboardPosition) : SegmentedChoice.Glyph {
        override fun paint(g2: Graphics2D, area: Rectangle, color: Color, selected: Boolean) {
            g2.color = color
            g2.stroke = BasicStroke(1.2f)
            g2.draw(RoundRectangle2D.Double(area.x + 0.5, area.y + 0.5, area.width - 1.0, area.height - 1.0, 4.0, 4.0))
            val w = (area.width * 0.42).roundToInt()
            val h = (area.height * 0.40).roundToInt()
            val left = position.name.endsWith("LEFT")
            val top = position.name.startsWith("TOP")
            val x = if (left) area.x + CORNER_INSET else area.x + area.width - CORNER_INSET - w
            val y = if (top) area.y + CORNER_INSET else area.y + area.height - CORNER_INSET - h
            g2.color = if (selected) Palette.LIME else color
            g2.fill(RoundRectangle2D.Double(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble(), 2.0, 2.0))
        }
    }

    /** A 16:9 frame with the video frame, or a drawn court while there is no frame. It places the board with the same rules as the video. */
    private inner class FramePreview : JComponent() {
        init {
            name = "scoreboard-frame-preview"
        }

        override fun paintComponent(g: Graphics) {
            val g2 = UiKit.smooth(g)
            try {
                val w = width.toDouble()
                val h = height.toDouble()
                val image = frame
                if (image != null) {
                    // The frame fits in the 16:9 area. The export also keeps the frame whole.
                    g2.color = Palette.VIDEO_BG
                    g2.fillRect(0, 0, width, height)
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    val scale = min(w / image.width, h / image.height)
                    val iw = (image.width * scale).roundToInt()
                    val ih = (image.height * scale).roundToInt()
                    g2.drawImage(image, (width - iw) / 2, (height - ih) / 2, iw, ih, null)
                } else {
                    paintCourt(g2, w, h)
                }

                val current = settings.normalized()
                val narratorMs = (System.nanoTime() - narratorStart) / 1_000_000L
                val tag = if (page == Page.NARRATOR) narrator.tagAt(narratorMs) else null
                // The badges of the sample score stay out of the way of the narrator samples.
                val shown = if (page == Page.NARRATOR) sample.copy(badge = null, serveMark = null, tag = tag?.first) else sample
                val scene = I18n.inVideo(videoLanguage) { ScoreboardLayouts.scene(shown, current) }
                val placement = ScoreboardAss.place(scene, current, 0.0, 0.0, w, h)
                ScoreboardSceneImage.draw(g2, scene, placement.x, placement.y, placement.scale, tag?.second)
                watermarkCorner(width, height)?.let { WatermarkAss.draw(g2, it, w, h) }
                if (page == Page.NARRATOR) narrator.paintPopup(g2, w, h, narratorMs)
            } finally {
                g2.dispose()
            }
        }

        /** A green court with lines in perspective, so the area reads as a match video. */
        private fun paintCourt(g2: Graphics2D, w: Double, h: Double) {
            g2.paint = GradientPaint(0f, 0f, Palette.COURT_GRASS, 0f, h.toFloat(), Palette.COURT_GRASS_DARK)
            g2.fillRect(0, 0, width, height)
            g2.color = Palette.COURT_LINE
            g2.stroke = BasicStroke(2f)
            g2.draw(Line2D.Double(w * 0.22, h * 0.95, w * 0.36, h * 0.30))
            g2.draw(Line2D.Double(w * 0.78, h * 0.95, w * 0.64, h * 0.30))
            g2.draw(Line2D.Double(w * 0.36, h * 0.30, w * 0.64, h * 0.30))
            g2.draw(Line2D.Double(w * 0.28, h * 0.70, w * 0.72, h * 0.70))
            g2.draw(Line2D.Double(w * 0.50, h * 0.70, w * 0.50, h * 0.30))
            g2.color = Palette.COURT_LINE_2
            g2.stroke = BasicStroke(3f)
            g2.draw(Line2D.Double(w * 0.14, h * 0.52, w * 0.86, h * 0.52))
        }
    }
}

private const val GAP = 12
private const val MIN_GALLERY = 200
private const val CORNER_INSET = 2

/** The width of the small frame copy for the style cards. It is about two times the card width, for high-DPI screens. */
private const val CARD_FRAME_WIDTH = 320

/**
 * The video facts for the start and the end settings (B-63). [positionMs] is the preview position when the dialog
 * opens. [firstPointStartMs] is the start of the first point and [lastPointEndMs] the end of the last point,
 * or null without points.
 */
data class TimingContext(
    val positionMs: Long = 0L,
    val firstPointStartMs: Long? = null,
    val lastPointEndMs: Long? = null,
)

/** A value of a combo box with its shown text. */
private data class Option<T>(val value: T, val label: String) {
    override fun toString(): String = label
}
