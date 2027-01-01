package org.litvin.ui.tabs.export

import org.litvin.export.EncoderCapabilities
import org.litvin.export.ExportEncoder
import org.litvin.export.ExportFrameRateChoice
import org.litvin.export.ExportQualityLevel
import org.litvin.export.ExportResolutionChoice
import org.litvin.export.ExportSimplePreset
import org.litvin.export.ExportSourceInfo
import org.litvin.export.ExportVideoOptions
import org.litvin.export.ExportVideoTarget
import org.litvin.export.RenderFormatting
import org.litvin.ui.commons.Palette
import org.litvin.ui.tabs.export.ExportUi.Weight
import java.awt.Dimension
import javax.swing.ButtonGroup
import javax.swing.JPanel
import org.litvin.i18n.tr

/** The video settings and the encoder that the next export uses. */
data class ExportQualitySelection(
    val target: ExportVideoTarget,
    val encoder: ExportEncoder,
)

/**
 * The content of the "Quality and file size" step. The Simple mode has three quality tiles and a table of details.
 * The Advanced mode has resolution, frame rate, bitrate and encoder controls. The selected mode decides
 * which settings the export uses. [modeControl] is the Simple / Advanced control; the step header shows it.
 */
internal class ExportQualityPanel(
    private val settings: ExportSettingsPreferences,
) : Stack(0) {
    private val saved = settings.load()
    private var source = ExportSourceInfo.UNKNOWN
    private var outputDurationMs: Long? = null
    private var encoders: EncoderCapabilities? = null

    /** Called when a setting or an estimate changes, so that the footer can show the new values. */
    var onChange: (() -> Unit)? = null

    private val simpleTab = SegmentButton("export-mode-simple", tr("export.mode.simple"), compact = true)
    private val advancedTab = SegmentButton("export-mode-advanced", tr("export.mode.advanced"), compact = true)
    val modeControl = SegmentedControl().apply {
        addSegment(simpleTab)
        addSegment(advancedTab)
    }

    // Simple mode
    private val simpleTiles = ExportSimplePreset.entries.associateWith { QualityTile("export-quality-${it.id}") }
    private val spec = SpecTable()
    private val resolutionSpec = spec.row(tr("export.resolution"))
    private val fpsSpec = spec.row("FPS")
    private val bitrateSpec = spec.row(tr("export.bitrate"))
    private val sizeSpec = spec.row(tr("export.fileSize"))
    private val timeSpec = spec.row(tr("export.exportTime"))
    private val simpleEncoderText = encoderLine("export-simple-encoder")
    private val simplePanel = Stack(0)

    // Advanced mode
    private val resolutionControl = SegmentedControl()
    private val frameRateControl = SegmentedControl()
    private var resolutionButtons: List<Pair<ExportResolutionChoice, SegmentButton>> = emptyList()
    private var frameRateButtons: List<Pair<ExportFrameRateChoice, SegmentButton>> = emptyList()
    private val bitrateSlider = ExportSliderUI.slider("export-bitrate")
    private val bitrateValueText = WrapText(emptyList(), align = WrapText.Align.RIGHT).apply { name = "export-bitrate-value" }
    private val bitrateNoteText = WrapText("", ExportUi.font(11f), Palette.FG_3).apply { name = "export-bitrate-note" }
    private val encoderControl = SegmentedControl()
    private var encoderButtons: List<Pair<ExportEncoder, SegmentButton>> = emptyList()
    private var chosenEncoderId: String? = saved.encoderId
    private var alwaysSoftware = settings.loadAlwaysSoftware()
    private val encoderDescriptionText = WrapText("", ExportUi.font(11.5f), Palette.FG_2)
    private val advancedGpuText = encoderLine("export-advanced-gpu")
    private val advancedPanel = Stack(0)

    init {
        name = "export-quality"
        simpleTab.addActionListener { showMode(advanced = false) }
        advancedTab.addActionListener { showMode(advanced = true) }

        val tiles = GridRows(3, 6, 6)
        val simpleGroup = ButtonGroup()
        simpleTiles.forEach { (preset, tile) ->
            simpleGroup.add(tile)
            tile.setTexts(preset.title, preset.summary)
            tile.addActionListener {
                settings.saveSimplePreset(preset.id)
                updateSimpleDetails()
                changed()
            }
            tiles.add(tile)
        }
        val simplePreset = ExportSimplePreset.fromId(saved.simplePresetId) ?: ExportSimplePreset.BEST
        simpleTiles.getValue(simplePreset).isSelected = true
        simplePanel.add(tiles)
        simplePanel.add(VGap(8))
        simplePanel.add(spec)
        simplePanel.add(VGap(8))
        simplePanel.add(simpleEncoderText)

        advancedPanel.add(field(tr("export.resolution"), resolutionControl))
        advancedPanel.add(VGap(14))
        advancedPanel.add(field(tr("export.frameRate"), frameRateControl))
        advancedPanel.add(VGap(14))
        val scale = GridRows(2, 0, 0).apply {
            add(WrapText(tr("export.bitrate.worst"), ExportUi.font(11f), Palette.FG_3).apply { name = "export-bitrate-worst" })
            add(WrapText(tr("export.bitrate.best"), ExportUi.font(11f), Palette.FG_3, align = WrapText.Align.RIGHT).apply { name = "export-bitrate-best" })
        }
        advancedPanel.add(Stack(0).apply {
            add(FieldHead(tr("export.bitrate"), bitrateValueText))
            add(VGap(6))
            add(bitrateSlider)
            add(scale)
            add(VGap(3))
            add(bitrateNoteText)
        })
        advancedPanel.add(VGap(14))
        advancedPanel.add(Stack(0).apply {
            add(FieldHead(tr("export.encoder")))
            add(VGap(6))
            add(encoderControl)
            add(VGap(6))
            add(encoderDescriptionText)
            add(VGap(8))
            add(advancedGpuText)
        })
        bitrateSlider.addChangeListener {
            updateBitrateLabels()
            changed()
        }
        add(simplePanel)
        add(advancedPanel)

        applySource()
        applyEncoders()
        if (saved.advancedMode) advancedTab.isSelected = true else simpleTab.isSelected = true
        showMode(saved.advancedMode, save = false)
    }

    /** Shows the options for a new source video. The Advanced mode goes back to the source values. */
    fun setSource(info: ExportSourceInfo) {
        source = info
        applySource()
        changed()
    }

    /** Duration of the exported video, for the file size estimate. Null when it is not known. */
    fun setOutputDurationMs(durationMs: Long?) {
        outputDurationMs = durationMs
        updateSimpleDetails()
        updateBitrateLabels()
        changed()
    }

    /** Shows the encoders that passed the test encode. Until this call, the export uses the software encoder. */
    fun setEncoders(capabilities: EncoderCapabilities) {
        encoders = capabilities
        applyEncoders()
        changed()
    }

    fun isAdvancedMode(): Boolean = advancedTab.isSelected

    fun selection(): ExportQualitySelection {
        val capabilities = encoders ?: EncoderCapabilities.NONE
        if (!isAdvancedMode()) {
            val target = ExportVideoOptions.simpleTarget(selectedSimplePreset(), source)
            return ExportQualitySelection(target, defaultEncoder(capabilities).forSize(target.resolution.width, target.resolution.height))
        }
        val resolution = resolutionButtons.firstOrNull { it.second.isSelected }?.first
            ?: ExportVideoOptions.defaultResolution(resolutionButtons.map { it.first })
        val frameRate = frameRateButtons.firstOrNull { it.second.isSelected }?.first
            ?: ExportVideoOptions.defaultFrameRate(frameRateButtons.map { it.first })
        val encoder = encoderButtons.firstOrNull { it.second.isSelected }?.first ?: defaultEncoder(capabilities)
        return ExportQualitySelection(
            ExportVideoTarget(ExportVideoOptions.CUSTOM_PRESET_ID, resolution.resolution, frameRate.frameRate, bitrateSlider.value),
            encoder.forSize(resolution.resolution.width, resolution.resolution.height),
        )
    }

    /** The estimated file size of the current selection, for example "~9.72 GB", or "unknown". */
    fun selectedSize(): String = estimatedSize(selection().target.bitrateK)

    /** The resolution and the frame rate of the current selection, for example "4K · 60 fps". */
    fun selectedVideoSummary(): String {
        val target = selection().target
        return listOfNotNull(
            ExportVideoOptions.displayResolution(target.resolution.width, target.resolution.height),
            // The catalog text has a no-break space, so the number and "fps" stay on one line.
            target.frameRate?.let { ExportVideoOptions.frameRateText(it.displayFps) },
        ).joinToString(" · ")
    }

    private fun selectedSimplePreset(): ExportSimplePreset =
        simpleTiles.entries.firstOrNull { it.value.isSelected }?.key ?: ExportSimplePreset.BEST

    private fun showMode(advanced: Boolean, save: Boolean = true) {
        simplePanel.isVisible = !advanced
        advancedPanel.isVisible = advanced
        if (save) settings.saveAdvancedMode(advanced)
        revalidate()
        repaint()
        changed()
    }

    /** Reads the option "Always use the software encoder" again, after the app or the Settings page changed it. */
    fun reloadEncoderSetting() {
        alwaysSoftware = settings.loadAlwaysSoftware()
        applyEncoders()
        changed()
    }

    private fun defaultEncoder(capabilities: EncoderCapabilities): ExportEncoder =
        if (alwaysSoftware) ExportEncoder.SOFTWARE else capabilities.best

    private fun changed() {
        updateEncoderTexts()
        onChange?.invoke()
    }

    private fun applySource() {
        val resolutionChoices = ExportVideoOptions.resolutionChoices(source.resolution)
        val defaultResolution = ExportVideoOptions.defaultResolution(resolutionChoices)
        resolutionControl.removeSegments()
        resolutionButtons = resolutionChoices.map { choice ->
            val button = SegmentButton(resolutionButtonName(choice), choice.title).apply {
                setSmall(levelParts(choice.level, if (choice.isSource) ORIGINAL else null))
                isEnabled = choice.available
                isSelected = choice == defaultResolution
                addActionListener { changed() }
            }
            resolutionControl.addSegment(button)
            choice to button
        }

        val frameRateChoices = ExportVideoOptions.frameRateChoices(source.frameRate)
        val defaultFrameRate = ExportVideoOptions.defaultFrameRate(frameRateChoices)
        frameRateControl.removeSegments()
        frameRateButtons = frameRateChoices.map { choice ->
            val note = when {
                !choice.isSource -> null
                source.variableFrameRate -> tr("export.original.variable")
                else -> ORIGINAL
            }
            val button = SegmentButton(frameRateButtonName(choice), choice.title).apply {
                setSmall(levelParts(choice.level, note))
                isEnabled = choice.available
                isSelected = choice == defaultFrameRate
                addActionListener { changed() }
            }
            frameRateControl.addSegment(button)
            choice to button
        }

        val range = ExportVideoOptions.bitrateRange(source)
        bitrateSlider.minimum = range.minK
        bitrateSlider.maximum = range.maxK
        bitrateSlider.value = range.maxK
        bitrateNoteText.setText(
            if (range.estimated) {
                tr("export.bitrate.estimated")
            } else {
                tr("export.bitrate.source")
            },
            ExportUi.font(11f),
            Palette.FG_3,
        )
        updateSimpleDetails()
        updateBitrateLabels()
        revalidate()
        repaint()
    }

    /** "low", "medium" or "high", and a green note after it, for example "high · original". */
    private fun levelParts(level: ExportQualityLevel?, note: String?): List<Pair<String, Boolean>> = when {
        level != null && note != null -> listOf("${level.label} · " to false, note to true)
        level != null -> listOf(level.label to false)
        note != null -> listOf(note to true)
        else -> listOf(" " to false)
    }

    private fun updateSimpleDetails() {
        simpleTiles.forEach { (preset, tile) ->
            tile.setValue(estimatedSize(ExportVideoOptions.simpleTarget(preset, source).bitrateK))
        }
        val preset = selectedSimplePreset()
        val target = ExportVideoOptions.simpleTarget(preset, source)
        val sameResolution = source.resolution?.let { it.width == target.resolution.width && it.height == target.resolution.height } == true
        resolutionSpec.set(
            ExportVideoOptions.displayResolution(target.resolution.width, target.resolution.height),
            ORIGINAL.takeIf { sameResolution },
        )
        val averageRate = source.averageFrameRate?.takeIf { source.variableFrameRate }
        fpsSpec.set(
            target.frameRate?.displayFps ?: tr("export.unknown"),
            ORIGINAL.takeIf { target.frameRate != null },
            note = averageRate?.let { tr("export.frameRate.variable", "fps" to it.displayFps) },
        )
        when {
            source.bitrate == null -> bitrateSpec.set(ExportVideoOptions.formatBitrate(target.bitrateK))
            preset.bitrateFactor >= 1.0 -> bitrateSpec.set(ExportVideoOptions.formatBitrate(target.bitrateK), ORIGINAL)
            else -> bitrateSpec.set(
                ExportVideoOptions.formatBitrate(target.bitrateK),
                tr("export.bitrate.percentOfOriginal", "percent" to (preset.bitrateFactor * 100).toInt()),
                mutedTag = true,
            )
        }
        sizeSpec.set(estimatedSize(target.bitrateK))
        timeSpec.set(preset.exportTime)
    }

    private fun updateBitrateLabels() {
        val bold = ExportUi.font(12.5f, Weight.BOLD)
        val regular = ExportUi.font(12.5f)
        bitrateValueText.runs = listOf(
            TextRun(ExportVideoOptions.formatBitrate(bitrateSlider.value), bold, Palette.FG),
            TextRun(" · ${tr("export.bitrate.fileSize")} ", regular, Palette.FG),
            TextRun(estimatedSize(bitrateSlider.value), bold, Palette.FG),
        )
    }

    private fun applyEncoders() {
        val capabilities = encoders
        encoderControl.removeSegments()
        if (capabilities == null) {
            simpleEncoderText.runs = listOf(
                TextRun(tr("export.encoder.detecting") + "\n" + tr("export.encoder.detecting.note"), ENCODER_FONT, Palette.FG_2),
            )
            advancedGpuText.runs = listOf(TextRun(tr("export.encoder.detecting"), ENCODER_FONT, Palette.FG_2))
            encoderButtons = emptyList()
            encoderControl.isVisible = false
            encoderDescriptionText.isVisible = false
            revalidate()
            return
        }
        val best = capabilities.best
        advancedGpuText.runs = gpuRuns(capabilities.gpuNames)
        val selected = if (alwaysSoftware) ExportEncoder.SOFTWARE else capabilities.options.firstOrNull { it.id == chosenEncoderId } ?: best
        encoderButtons = capabilities.options.map { encoder ->
            val button = SegmentButton("export-encoder-${encoder.id}", encoder.title).apply {
                setSmall(listOf(if (encoder == best) tr("export.encoder.best") to true else " " to false))
                toolTipText = encoder.description
                isSelected = encoder == selected
                addActionListener {
                    chosenEncoderId = encoder.id
                    settings.saveEncoder(encoder.id)
                    // The user goes back to the graphics card: the software option of the app is off again.
                    if (encoder.hardware && alwaysSoftware) {
                        alwaysSoftware = false
                        settings.saveAlwaysSoftware(false)
                    }
                    changed()
                }
            }
            encoderControl.addSegment(button)
            encoder to button
        }
        encoderControl.isVisible = true
        encoderDescriptionText.isVisible = true
        updateEncoderTexts()
        revalidate()
        repaint()
    }

    /** The encoder that the export really uses, and why it is not the one that the user expects. */
    private fun updateEncoderTexts() {
        val capabilities = encoders ?: return
        val used = selection().encoder
        val default = defaultEncoder(capabilities)
        val simpleNote = when {
            used != default -> tr("export.encoder.size", "encoder" to default.title)
            alwaysSoftware && capabilities.best.hardware -> tr("export.encoder.always")
            !default.hardware -> tr("export.encoder.noHardware")
            else -> null
        }
        simpleEncoderText.runs = listOfNotNull(
            TextRun(tr("export.encoder.selected"), ENCODER_BOLD_FONT, Palette.FG),
            TextRun(" ${used.title}", ENCODER_FONT, Palette.FG_2),
            simpleNote?.let { TextRun("\n$it", ENCODER_FONT, Palette.FG_2) },
            TextRun("\n", ENCODER_FONT, Palette.FG_2),
        ) + gpuRuns(capabilities.gpuNames)

        val chosen = encoderButtons.firstOrNull { it.second.isSelected }?.first ?: return
        val advancedNote = when {
            used != chosen -> tr("export.encoder.size", "encoder" to chosen.title)
            alwaysSoftware && capabilities.best.hardware -> tr("export.encoder.always")
            else -> null
        }
        encoderDescriptionText.setText(listOfNotNull(chosen.description, advancedNote).joinToString("\n"), ExportUi.font(11.5f), Palette.FG_2)
    }

    /** "Detected GPUs:" and the GPU names in one line. */
    private fun gpuRuns(gpuNames: List<String>): List<TextRun> {
        val heading = tr("export.gpus", "count" to gpuNames.size)
        return listOf(
            TextRun(heading, ENCODER_BOLD_FONT, Palette.FG),
            TextRun(" " + gpuNames.ifEmpty { listOf(tr("export.gpus.none")) }.joinToString(", "), ENCODER_FONT, Palette.FG_2),
        )
    }

    private fun estimatedSize(bitrateK: Int): String =
        outputDurationMs?.let { "~" + RenderFormatting.formatSize(ExportVideoOptions.estimatedBytes(bitrateK, it)) } ?: tr("export.unknown")

    // The component names use fixed ids, not the display texts, so they are the same in each language (B-11 E3-T4).
    private fun resolutionButtonName(choice: ExportResolutionChoice): String =
        "export-resolution-" + when (choice.level) {
            null -> "source"
            ExportQualityLevel.LOW -> "720p"
            ExportQualityLevel.MEDIUM -> "1080p"
            ExportQualityLevel.HIGH -> "4k"
        }

    private fun frameRateButtonName(choice: ExportFrameRateChoice): String =
        "export-fps-" + if (choice.level == null) "source" else when (choice.level) {
            ExportQualityLevel.LOW -> "24"
            ExportQualityLevel.MEDIUM -> "30"
            ExportQualityLevel.HIGH -> "60"
        }

    private fun encoderLine(componentName: String) = WrapText(emptyList(), lineHeight = 1.6f).apply { name = componentName }

    /** A field of the Advanced mode: a bold label, and the control under it. */
    private fun field(label: String, control: SegmentedControl): Stack = Stack(0).apply {
        add(FieldHead(label))
        add(VGap(6))
        add(control)
    }

    /** The head of a field: a bold label on the left and an optional value on the right. */
    private class FieldHead(label: String, private val value: WrapText? = null) : JPanel(null), HeightForWidth {
        private val labelText = WrapText(label, ExportUi.font(12.5f, Weight.SEMIBOLD), Palette.FG)

        init {
            isOpaque = false
            add(labelText)
            value?.let(::add)
        }

        override fun heightForWidth(width: Int): Int = maxOf(labelText.heightForWidth(width), value?.heightForWidth(valueWidth(width)) ?: 0)

        override fun getPreferredSize() = Dimension(300, heightForWidth(if (width > 0) width else 380))

        private fun valueWidth(width: Int) = (width - labelText.naturalWidth() - 8).coerceAtLeast(0)

        override fun doLayout() {
            val labelWidth = labelText.naturalWidth()
            labelText.setBounds(0, 0, labelWidth, labelText.heightForWidth(labelWidth))
            value?.let { it.setBounds(width - valueWidth(width), 0, valueWidth(width), it.heightForWidth(valueWidth(width))) }
        }
    }

    private companion object {
        val ORIGINAL: String get() = tr("export.original")
        val ENCODER_FONT = ExportUi.font(11.5f)
        val ENCODER_BOLD_FONT = ExportUi.font(11.5f, Weight.SEMIBOLD)
    }
}
