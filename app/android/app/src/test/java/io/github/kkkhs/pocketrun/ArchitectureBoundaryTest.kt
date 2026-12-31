package io.github.kkkhs.pocketrun

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM static architecture boundary guard for `app/src/main/java/io/github/kkkhs/pocketrun/`.
 * Enforces the v2 refactoring invariants so legacy monolith couplings, magic display IDs,
 * blocking service calls, and Android leakage into pure-JVM taskhost logic cannot regress.
 */
class ArchitectureBoundaryTest {
    companion object {
        private val ALLOWED_TASKHOST_ANDROID_ADAPTERS = setOf(
            "AgentInboxStore.kt",
            "AndroidTaskCapabilities.kt",
            "ConversationStore.kt",
            "EncryptedSnapshotFile.kt",
            "MemoryStore.kt",
            "ModelCredentialStore.kt",
            "ScheduledTaskStore.kt",
            "TaskJournal.kt",
        )

        private val FORBIDDEN_UI_SYMBOLS = listOf(
            "PocketRunRuntime",
            "PocketRunController",
            "TaskHostDisplayPortRegistry",
            "PocketRunAccessibilityService",
            "MainActivity",
        )

        private val UI_LINE_LIMIT_EXEMPTIONS = setOf(
            "PocketRunIcons.kt",
            "MarkdownContent.kt",
        )

        private const val UI_MAX_LINES = 500
    }

    @Test
    fun pureJvmTaskHostFilesHaveZeroAndroidImportsAndZeroBuildConfigReferences() {
        val mainRoot = locateMainPackageRoot()
        val taskHostDir = File(mainRoot, "taskhost")
        assertTrue("Expected taskhost directory at ${taskHostDir.path}", taskHostDir.isDirectory)

        val kotlinFiles = taskHostDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.name }
            .toList()

        val actualFileNames = kotlinFiles.map { it.name }.toSet()
        for (adapter in ALLOWED_TASKHOST_ANDROID_ADAPTERS) {
            assertTrue(
                "Expected Android adapter '$adapter' to exist under taskhost/",
                adapter in actualFileNames,
            )
        }

        val pureJvmFiles = kotlinFiles.filter { it.name !in ALLOWED_TASKHOST_ANDROID_ADAPTERS }
        assertEquals(
            "Expected exactly 23 pure-JVM taskhost files outside the 8 allowed Android adapters",
            23,
            pureJvmFiles.size,
        )

        val violations = mutableListOf<String>()
        val androidImportRegex = Regex("""^\s*import\s+android\.""")
        val buildConfigRegex = Regex("""\bBuildConfig\b""")

        for (file in pureJvmFiles) {
            val code = stripKotlinComments(file.readText())
            code.lines().forEachIndexed { idx, line ->
                if (androidImportRegex.containsMatchIn(line)) {
                    violations += "${file.name}:${idx + 1} imports android.* -> ${line.trim()}"
                }
                if (buildConfigRegex.containsMatchIn(line)) {
                    violations += "${file.name}:${idx + 1} references BuildConfig -> ${line.trim()}"
                }
            }
        }

        assertTrue(
            "Pure-JVM taskhost boundary violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun uiLayerHasZeroLegacyStaticReferencesAndZeroDirectRuntimeCalls() {
        val mainRoot = locateMainPackageRoot()
        val uiDir = File(mainRoot, "ui")
        assertTrue("Expected ui directory at ${uiDir.path}", uiDir.isDirectory)

        val uiFiles = uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
        assertTrue("Expected Kotlin files under ui/", uiFiles.isNotEmpty())

        val forbiddenSymbolRegex = Regex("""\b(${FORBIDDEN_UI_SYMBOLS.joinToString("|")})\b""")
        val composeRuntimeImportRegex = Regex("""^\s*import\s+androidx\.compose\.runtime\.""")
        val directRuntimeCallRegex = Regex("""\bruntime\.""")

        val violations = mutableListOf<String>()
        for (file in uiFiles) {
            val relPath = file.relativeTo(mainRoot).path
            val code = stripKotlinComments(file.readText())
            code.lines().forEachIndexed { idx, line ->
                val symbolMatch = forbiddenSymbolRegex.find(line)
                if (symbolMatch != null) {
                    violations += "$relPath:${idx + 1} references forbidden symbol '${symbolMatch.value}' -> ${line.trim()}"
                }
                if (!composeRuntimeImportRegex.containsMatchIn(line) && directRuntimeCallRegex.containsMatchIn(line)) {
                    violations += "$relPath:${idx + 1} directly accesses runtime.* -> ${line.trim()}"
                }
            }
        }

        assertTrue(
            "UI layer coupling violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun mainSourcesContainZeroAccessibilityDisplayMagicNumbersAndZeroRunBlockingCalls() {
        val mainRoot = locateMainPackageRoot()
        val mainFiles = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
        assertTrue("Expected Kotlin files under main package", mainFiles.isNotEmpty())

        val magicDisplayRegex = Regex("""\bACCESSIBILITY_DISPLAY_ID\b|\b900_001\b|\b900001\b""")
        val runBlockingRegex = Regex("""\brunBlocking\s*\(""")

        val violations = mutableListOf<String>()
        for (file in mainFiles) {
            val relPath = file.relativeTo(mainRoot).path
            val code = stripKotlinComments(file.readText())
            code.lines().forEachIndexed { idx, line ->
                val magicMatch = magicDisplayRegex.find(line)
                if (magicMatch != null) {
                    violations += "$relPath:${idx + 1} contains forbidden display magic '${magicMatch.value}' -> ${line.trim()}"
                }
                if (runBlockingRegex.containsMatchIn(line)) {
                    violations += "$relPath:${idx + 1} calls runBlocking( -> ${line.trim()}"
                }
            }
        }

        assertTrue(
            "Forbidden main-source constructs detected:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun uiFilesRespectFiveHundredLineLimitOutsideExemptions() {
        val mainRoot = locateMainPackageRoot()
        val uiDir = File(mainRoot, "ui")
        assertTrue("Expected ui directory at ${uiDir.path}", uiDir.isDirectory)

        val uiFiles = uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
        assertTrue("Expected Kotlin files under ui/", uiFiles.isNotEmpty())

        val violations = mutableListOf<String>()
        for (file in uiFiles) {
            if (file.name in UI_LINE_LIMIT_EXEMPTIONS) continue
            val lineCount = file.readLines().size
            if (lineCount > UI_MAX_LINES) {
                val relPath = file.relativeTo(mainRoot).path
                violations += "$relPath has $lineCount lines (limit: $UI_MAX_LINES)"
            }
        }

        assertTrue(
            "UI file line-count limit exceeded:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    private fun locateMainPackageRoot(): File {
        val explicit = System.getProperty("pocketrun.main.src")?.let(::File)
        val candidates = listOfNotNull(
            explicit,
            File("app/android/app/src/main/java/io/github/kkkhs/pocketrun"),
            File("app/src/main/java/io/github/kkkhs/pocketrun"),
            File("src/main/java/io/github/kkkhs/pocketrun"),
        )
        val dir = candidates.firstOrNull { it.isDirectory && File(it, "taskhost").isDirectory }
        assertNotNull("Could not locate main package root io/github/kkkhs/pocketrun", dir)
        return dir!!
    }

    /** Strips line and nested block comments while preserving line numbers and string literals. */
    private fun stripKotlinComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inString = false
        var inTripleString = false
        var inChar = false
        var blockDepth = 0

        while (i < source.length) {
            val c = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            val next2 = if (i + 2 < source.length) source[i + 2] else '\u0000'

            when {
                blockDepth > 0 -> {
                    if (c == '/' && next == '*') {
                        blockDepth++
                        i += 2
                    } else if (c == '*' && next == '/') {
                        blockDepth--
                        i += 2
                    } else {
                        if (c == '\n') out.append('\n')
                        i++
                    }
                }
                inTripleString -> {
                    if (c == '"' && next == '"' && next2 == '"') {
                        out.append("\"\"\"")
                        inTripleString = false
                        i += 3
                    } else {
                        out.append(c)
                        i++
                    }
                }
                inString -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(next)
                        i += 2
                    } else {
                        if (c == '"') inString = false
                        i++
                    }
                }
                inChar -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(next)
                        i += 2
                    } else {
                        if (c == '\'') inChar = false
                        i++
                    }
                }
                c == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') i++
                }
                c == '/' && next == '*' -> {
                    blockDepth = 1
                    i += 2
                }
                c == '"' && next == '"' && next2 == '"' -> {
                    out.append("\"\"\"")
                    inTripleString = true
                    i += 3
                }
                c == '"' -> {
                    out.append(c)
                    inString = true
                    i++
                }
                c == '\'' -> {
                    out.append(c)
                    inChar = true
                    i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }
}
