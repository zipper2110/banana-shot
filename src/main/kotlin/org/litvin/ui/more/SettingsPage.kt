package org.litvin.ui.more

import org.kordamp.ikonli.material2.Material2AL
import org.kordamp.ikonli.material2.Material2MZ
import org.litvin.i18n.AppLanguage
import org.litvin.i18n.tr
import org.litvin.ui.commons.ColorPickerDialog
import org.litvin.ui.commons.DialogKit
import org.litvin.ui.commons.Palette
import org.litvin.ui.commons.SectionPage
import org.litvin.ui.commons.SegmentedChoice
import org.litvin.ui.commons.SwatchButton
import org.litvin.ui.commons.SwitchBox
import org.litvin.ui.commons.ThemeSettings
import org.litvin.ui.commons.UiButton
import org.litvin.ui.commons.UiFonts
import org.litvin.ui.commons.ThemeSwitch
import org.litvin.ui.commons.UiKit
import java.awt.Dimension
import java.io.File
import javax.swing.JButton
import javax.swing.JComboBox

/**
 * The Settings section of the More window.
 * [themeSettings] saves and applies the theme and the accent color that the user selects.
 * [onShowHintsAgain] makes all hints show again, and [onOpenFolder] opens a folder in the file manager.
 * The Theme card is the first card.
 * [language] adds the Language card. It comes directly after the Theme card, so that a user who cannot read the
 * current language finds it (B-11, "Path back to English").
 * [scoringMode] adds the Scoring card with the default scoring mode of new tennis projects (B-68).
 * [askErrorKind] adds the default of the option "Ask error kind" of advanced mode to the Scoring card (B-68).
 * [serveClips] adds the default of the export option "Include serve faults and lets" to the Scoring card (B-68).
 * [preventSleep] adds the Export card with the option that keeps the computer awake while an export runs.
 * [alwaysSoftware] adds the option to export only with the software encoder to the Export card.
 */
internal class SettingsPage(
    dataFolder: File,
    private val themeSettings: ThemeSettings,
    private val onShowHintsAgain: () -> Unit,
    private val onOpenFolder: (File) -> Boolean,
    language: LanguageSetting? = null,
    scoringMode: ChoiceSetting? = null,
    serveClips: FlagSetting? = null,
    askErrorKind: FlagSetting? = null,
    preventSleep: FlagSetting? = null,
    alwaysSoftware: FlagSetting? = null,
) : SectionPage(TITLE) {
    init {
        name = "more-settings"
        themeCard()
        if (language != null) languageCard(language)
        if (scoringMode != null) scoringCard(scoringMode, serveClips, askErrorKind)
        if (preventSleep != null) exportCard(preventSleep, alwaysSoftware)

        subheading(tr("settings.hints"))
        paragraph(tr("settings.hints.text"))
        lateinit var hintsStatus: StatusLine
        buttonRow(secondaryButton(tr("settings.hints.showAgain"), Material2MZ.RESTORE) {
            onShowHintsAgain()
            hintsStatus.text = tr("settings.hints.shown")
        }.apply { name = "more-settings-show-hints" })
        hintsStatus = statusLine(Palette.SAGE)

        subheading(tr("settings.data"))
        paragraph(tr("settings.data.text"))
        valueRow(tr("settings.data.folder"), dataFolder.absolutePath)
        lateinit var folderStatus: StatusLine
        buttonRow(secondaryButton(tr("settings.data.openFolder"), Material2AL.FOLDER_OPEN) {
            folderStatus.text = if (onOpenFolder(dataFolder)) "" else tr("settings.data.openFailed")
        }.apply { name = "more-settings-open-data-folder" })
        folderStatus = statusLine()
    }

    private fun themeCard() {
        subheading(tr("settings.theme"))
        paragraph(tr("settings.theme.text"))
        addItem(ThemeSwitch("more-settings-theme", themeSettings))
        paragraph(tr("settings.accent.text"))
        lateinit var defaultAccent: JButton
        // The swatch paints the live accent token, so it always shows the current accent.
        val accentSwatch = SwatchButton(Palette.LIME_FILL, Dimension(SWATCH_WIDTH, UiButton.SMALL_HEIGHT)).apply {
            name = "more-settings-accent"
            toolTipText = tr("settings.accent.tooltip")
            addActionListener {
                val before = Palette.accent
                val picked = ColorPickerDialog.pick(this, tr("settings.accent.pick"), before, onLiveChange = themeSettings::previewAccent)
                if (picked != null) {
                    themeSettings.selectAccent(picked)
                    defaultAccent.isEnabled = true
                }
            }
        }
        defaultAccent = secondaryButton(tr("settings.accent.default"), Material2MZ.RESTORE) {
            themeSettings.selectAccent(null)
            defaultAccent.isEnabled = false
        }.apply {
            name = "more-settings-accent-default"
            toolTipText = tr("settings.accent.default.tooltip")
            isEnabled = themeSettings.customAccent != null
        }
        themeSettings.onChange { defaultAccent.isEnabled = themeSettings.customAccent != null }
        buttonRow(accentSwatch, defaultAccent)
    }

    private fun scoringCard(setting: ChoiceSetting, serveClips: FlagSetting?, askErrorKind: FlagSetting?) {
        subheading(tr("settings.scoring"))
        paragraph(tr("settings.scoring.text"))
        val choice = SegmentedChoice(
            "more-settings-scoring-mode",
            setting.options.map { SegmentedChoice.Option(it.id, it.label, tooltip = it.tooltip) },
        ).apply {
            selected = setting.load()
            onChange(setting.save)
        }
        buttonRow(choice)
        if (askErrorKind != null) {
            paragraph(tr("settings.scoring.askErrorKind.text"))
            buttonRow(
                SwitchBox(tr("settings.scoring.askErrorKind")).apply {
                    name = "more-settings-ask-error-kind"
                    isSelected = askErrorKind.load()
                    addActionListener { askErrorKind.save(isSelected) }
                },
            )
        }
        if (serveClips == null) return
        paragraph(tr("settings.scoring.serveClips.text"))
        val switch = SwitchBox(tr("settings.scoring.serveClips")).apply {
            name = "more-settings-serve-clips"
            isSelected = serveClips.load()
            addActionListener { serveClips.save(isSelected) }
        }
        buttonRow(switch)
    }

    private fun exportCard(preventSleep: FlagSetting, alwaysSoftware: FlagSetting?) {
        subheading(tr("settings.export"))
        paragraph(tr("settings.export.preventSleep.text"))
        buttonRow(
            SwitchBox(tr("settings.export.preventSleep")).apply {
                name = "more-settings-prevent-sleep"
                isSelected = preventSleep.load()
                addActionListener { preventSleep.save(isSelected) }
            },
        )
        if (alwaysSoftware == null) return
        paragraph(tr("settings.export.software.text"))
        buttonRow(
            SwitchBox(tr("settings.export.software")).apply {
                name = "more-settings-software-encoder"
                isSelected = alwaysSoftware.load()
                addActionListener { alwaysSoftware.save(isSelected) }
                // The app can turn it on after a failed export, while the closed window keeps this page.
                addHierarchyListener { if (isShowing) isSelected = alwaysSoftware.load() }
            },
        )
    }

    /** One entry of the language list. The list shows each language in its own language. */
    private class LanguageOption(val language: AppLanguage?, private val label: String) {
        override fun toString() = label
    }

    private fun languageCard(setting: LanguageSetting) {
        // The heading has a globe icon. A translated heading also has the English word "Language".
        subheading(tr("settings.language")).apply {
            name = "more-settings-language-heading"
            icon = UiKit.icon(Material2AL.LANGUAGE, 16, Palette.FG_2)
            iconTextGap = 8
        }
        paragraph(tr("settings.language.text"))
        val options = listOf<AppLanguage?>(null) + AppLanguage.entries
        val combo = JComboBox(
            options.map { language ->
                LanguageOption(language, language?.nativeName ?: tr("settings.language.system", "language" to setting.systemLanguage.nativeName))
            }.toTypedArray(),
        ).apply {
            name = "more-settings-language"
            DialogKit.styleCombo(this)
            // "日本語" needs a Japanese font also when the app is in another language.
            UiFonts.showLanguageNames(this) { it.language ?: setting.systemLanguage }
            selectedIndex = options.indexOf(setting.choice).coerceAtLeast(0)
        }
        val restart = setting.restart
        val restartButton = secondaryButton(tr("settings.language.restart"), Material2MZ.REFRESH) { restart?.invoke() }.apply {
            name = "more-settings-language-restart"
            isVisible = false
        }
        buttonRow(combo, restartButton)
        val status = statusLine(Palette.SAGE).apply { name = "more-settings-language-status" }
        combo.addActionListener {
            val choice = (combo.selectedItem as LanguageOption).language
            if (!setting.save(choice)) {
                status.color = BAD
                status.text = tr("settings.language.saveFailed")
                restartButton.isVisible = false
                return@addActionListener
            }
            val changes = (choice ?: setting.systemLanguage) != setting.running
            status.color = Palette.SAGE
            status.text = when {
                !changes -> ""
                restart != null -> tr("settings.language.afterRestart")
                else -> tr("settings.language.closeAndStart")
            }
            restartButton.isVisible = changes && restart != null
            restartButton.parent?.revalidate()
        }
    }

    companion object {
        /** The ID of the section in the More window. */
        const val ID = "settings"
        val TITLE: String get() = tr("more.settings")
        private const val SWATCH_WIDTH = 40
    }
}

/**
 * A setting with a few choices, for example the default scoring mode of new projects (B-68). The Settings page knows no
 * domain types: `app` gives the IDs, the labels, and the store. [load] and [save] use the [Option.id] values.
 */
/** An on/off setting, for example the default of an export option for new projects (B-68). */
class FlagSetting(
    val load: () -> Boolean,
    val save: (Boolean) -> Unit,
)

class ChoiceSetting(
    val options: List<Option>,
    val load: () -> String,
    val save: (String) -> Unit,
) {
    data class Option(val id: String, val label: String, val tooltip: String? = null)
}
