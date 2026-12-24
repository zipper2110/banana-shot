package org.litvin.ui.hotkeys

import org.litvin.ui.flow.hotkeys.HotkeyRobotChecks
import org.litvin.ui.help.HelpCatalog
import org.litvin.ui.help.HelpPage
import java.io.File
import javax.swing.KeyStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * B-88 part 1: [HotkeyInventory] is equal to the code, to the Help, and to the robot suite.
 * - Each binding site of the main sources has a row. A new key binding fails the test until it has a row.
 * - Each row has a robot check (HotkeysUiFlowIT), or a written reason why it has none.
 * - Each key that a Help page names is in a row of that page, and each row is in the Help or has a reason.
 */
class HotkeyInventoryTest {
    private val rows = HotkeyInventory.ROWS
    private val ids = rows.map { it.id }.toSet()
    private val isMac = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    /** The keys of [row] on this system: the Help shows the keys of this system. */
    private fun keysHere(row: HotkeyRow) = if (isMac) row.mac else row.keys

    @Test
    fun `the rows have unique ids and valid key strokes`() {
        assertEquals(rows.size, ids.size, "two rows have the same id")
        val bad = rows.flatMap { row -> (row.keys + row.mac).filter { KeyStroke.getKeyStroke(it) == null }.map { "${row.id}: $it" } }
        assertEquals(emptyList(), bad)
    }

    @Test
    fun `each key binding of the code has a row`() {
        val found = scanSites(File("src/main/kotlin"))
        val known = HotkeyInventory.SITES.keys
        val missing = found.filter { it !in known }
        val stale = known.filter { it !in found }
        assertEquals(emptyList(), missing, "new key bindings: add them to HotkeyInventory.SITES and give them a row")
        assertEquals(emptyList(), stale, "sites that the code no longer has: remove them from HotkeyInventory.SITES")
        val unknownRows = HotkeyInventory.SITES.values.flatten().filter { it !in ids && !HotkeyInventory.isHelper(listOf(it)) }
        assertEquals(emptyList(), unknownRows, "SITES names rows that are not in ROWS")
        val used = HotkeyInventory.SITES.values.flatten().toSet()
        assertEquals(emptyList(), rows.map { it.id }.filter { it !in used }, "rows with no binding site in the code")
    }

    @Test
    fun `each row has a robot check or a reason`() {
        val checked = HotkeyRobotChecks.ROW_IDS
        val noCheck = rows.filter { it.noRobot == null && it.id !in checked }.map { it.id }
        assertEquals(emptyList(), noCheck, "rows with no robot check: add a check to HotkeyRobotChecks, or a reason")
        assertEquals(emptyList(), checked.filter { it !in ids }, "HotkeyRobotChecks names rows that are not in ROWS")
        val both = rows.filter { it.noRobot != null && it.id in checked }.map { it.id }
        assertEquals(emptyList(), both, "rows with a robot check and a reason: remove the reason")
    }

    @Test
    fun `each key of a robot check is a key of its row on this system`() {
        val byId = rows.associateBy { it.id }
        val wrong = HotkeyRobotChecks.ALL.flatMap { plan -> plan.keys + plan.probes }.mapNotNull { key ->
            val row = byId[key.rowId] ?: return@mapNotNull null
            "${key.rowId}: ${key.stroke} (row keys ${keysHere(row)})".takeIf { key.stroke !in keysHere(row) }
        }.distinct()
        assertEquals(emptyList(), wrong, "robot checks that press a key of another system, for example Ctrl+Z on macOS")
    }

    @Test
    fun `each key that the Help names is in the code`() {
        val problems = HelpCatalog.pages(advanced = true).flatMap { content ->
            val page = content.page
            val onPage = rows.filter { page in it.screen.helpPages }.flatMap(::keysHere).toSet()
            helpStrokes(content).filter { it !in onPage && it !in HotkeyInventory.HELP_WITHOUT_CODE[page].orEmpty() }
                .map { "${page.name}: the Help names $it" }
        }
        assertEquals(emptyList(), problems, "keys that the Help names and the code does not have")
        // A fixed Help or new code: then the known gap must go away
        val fixed = HotkeyInventory.HELP_WITHOUT_CODE.flatMap { (page, keys) ->
            val content = HelpCatalog.pages(advanced = true).first { it.page == page }
            keys.filter { it !in helpStrokes(content) }.map { "${page.name}: $it" }
        }
        assertEquals(emptyList(), fixed, "HELP_WITHOUT_CODE names keys that the Help no longer names")
    }

    @Test
    fun `each key of the code is in the Help or has a reason`() {
        val help = HelpCatalog.pages(advanced = true).associate { it.page to helpStrokes(it) }
        val problems = rows.filter { it.notInHelp == null && it.screen.helpPages.isNotEmpty() }.flatMap { row ->
            val pages = if (row.screen == HotkeyScreen.MAIN_WINDOW) HelpPage.entries.toSet() else row.screen.helpPages
            keysHere(row).filter { key -> pages.none { key in help[it].orEmpty() } }.map { "${row.id}: $it" }
        }
        assertEquals(emptyList(), problems, "keys that the Help does not name: add them to the Help, or a reason (notInHelp)")
        val dialogsWithHelp = rows.filter { it.screen.helpPages.isEmpty() && it.notInHelp != null }.map { it.id }
        assertEquals(emptyList(), dialogsWithHelp, "a row of a screen with no Help page needs no notInHelp reason")
    }

    @Test
    fun `the scan finds each kind of binding site`() {
        val source = """
            bind("SPACE") { togglePlay() }
            fun bind(key: String, action: () -> Unit) {
            bindStepKey("UP", 1)
            valueField.bind(slider, format)
            key(KeyEvent.VK_0, Action.FIT)
            add(ScoringKey(AppShortcuts.LET.keyStroke, "points.let", onLet))
            internal data class ScoringKey(val stroke: String)
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "intro-play")
            DialogKit.onEscape(this) { dispose() }
            fun onEscape(dialog: JDialog, action: () -> Unit) {
            rootPane.defaultButton = saveButton
            addKeyListener(object : KeyAdapter() {
            trimEditor.installKeys(this, "adjust")
            private fun installKeys() {
            // bind("X") in a comment
        """.trimIndent()
        assertEquals(
            listOf(
                "bind(\"SPACE\") { togglePlay() }",
                "bindStepKey(\"UP\", 1)",
                "key(KeyEvent.VK_0, Action.FIT)",
                "add(ScoringKey(AppShortcuts.LET.keyStroke, \"points.let\", onLet))",
                "getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(\"SPACE\"), \"intro-play\")",
                "DialogKit.onEscape(this) { dispose() }",
                "rootPane.defaultButton = saveButton",
                "addKeyListener(object : KeyAdapter() {",
                "trimEditor.installKeys(this, \"adjust\")",
            ),
            siteLines(source),
        )
    }

    @Test
    fun `the Mac forms of the delete and undo rows are the macOS keys`() {
        val byId = rows.associateBy { it.id }
        listOf("points-delete", "review-delete", "replay-delete-comment").forEach {
            assertEquals(org.litvin.ui.commons.AppShortcuts.deleteStrokes(mac = true), assertNotNull(byId[it]).mac, it)
        }
        assertTrue(assertNotNull(byId["review-undo"]).mac == listOf("meta Z"))
    }

    /** The key strokes of the shortcut table of a Help page. A zoom row of the timeline has no [org.litvin.ui.commons.AppShortcut]. */
    private fun helpStrokes(content: org.litvin.ui.help.HelpContent): Set<String> = content.shortcuts.flatMap { shortcut ->
        val menu = if (isMac) "meta" else "ctrl"
        // On macOS the Help shows Help as ⌘? (MacIntegration binds Cmd+Shift+/), and Delete as ⌫, which also stands
        // for the forward Delete key of an external keyboard (AppShortcuts.alsoBound).
        shortcut.shortcut?.let { listOf(it.keyStroke) + macForms(it) } ?: when (shortcut.keys.last().removePrefix("\u2318")) {
            "+" -> listOf("$menu EQUALS")
            "-" -> listOf("$menu MINUS")
            "0" -> listOf("$menu 0")
            else -> listOf("? ${shortcut.keys}")
        }
    }.toSet()

    private fun macForms(shortcut: org.litvin.ui.commons.AppShortcut): List<String> = when {
        !isMac -> emptyList()
        shortcut == org.litvin.ui.commons.AppShortcuts.HELP -> listOf("meta shift SLASH")
        shortcut == org.litvin.ui.commons.AppShortcuts.DELETE -> org.litvin.ui.commons.AppShortcuts.alsoBound(shortcut)
        else -> emptyList()
    }

    internal companion object {
        /** A line that binds a key, sets a default button, or installs the keys of a part. */
        val SITE = Regex(
            """(?:(?<![.\w])bind(?:StepKey)?\(|\bkey\(KeyEvent\.|\bScoringKey\(|\.put\(\s*(?:javax\.swing\.)?KeyStroke\.getKeyStroke|""" +
                """\bonEscape\((?:this|dialog)\b|\bdefaultButton\s*=|addKeyEventDispatcher|addKeyListener|\baccelerator\s*=|""" +
                """\binstallKeys\(|\bKeybindings\(|TimelineZoomKeys\.install\()""",
        )

        /** The definition of a helper, a class, or a comment: not a site. */
        val NOT_SITE = Regex("""\bfun\s+(?:bind|bindStepKey|key|onEscape|installKeys|install)\b|\bclass\s+\w+\(|^\s*(?://|\*|/\*)""")

        fun siteLines(source: String): List<String> = source.lines()
            .filter { SITE.containsMatchIn(it) && !NOT_SITE.containsMatchIn(it) }
            .map { it.trim().split(Regex("\\s+")).joinToString(" ") }

        fun scanSites(root: File): List<String> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> siteLines(file.readText(Charsets.UTF_8)).map { "${file.name}: $it" } }
            .sorted().toList()
    }
}
