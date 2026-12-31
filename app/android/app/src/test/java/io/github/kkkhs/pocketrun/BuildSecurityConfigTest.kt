package io.github.kkkhs.pocketrun

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static security contract tests for app/android/app/build.gradle and app/android/.gitignore.
 * Prevents release APKs from silently falling back to debug.keystore or bundling default model credentials.
 */
class BuildSecurityConfigTest {
    companion object {
        private val DEFAULT_MODEL_FIELDS = listOf(
            "POCKETRUN_DEFAULT_MODEL_ENDPOINT",
            "POCKETRUN_DEFAULT_MODEL_NAME",
            "POCKETRUN_DEFAULT_MODEL_API_KEY",
            "POCKETRUN_DEFAULT_MODEL_PROTOCOL",
        )
    }

    @Test
    fun defaultModelCredentialsAreNotDeclaredInDefaultConfig() {
        val code = stripGroovyComments(readAppBuildGradle())
        val defaultConfigBlock = extractNamedBlock(code, "defaultConfig")
        for (field in DEFAULT_MODEL_FIELDS) {
            assertFalse(
                "$field must not be declared inside defaultConfig (would leak into release builds)",
                defaultConfigBlock.contains(field),
            )
        }
    }

    @Test
    fun releaseBuildTypeNeverFallsBackToDebugSigningConfig() {
        val code = stripGroovyComments(readAppBuildGradle())
        val buildTypesBlock = extractNamedBlock(code, "buildTypes")
        val releaseBlock = extractNamedBlock(buildTypesBlock, "release")

        assertFalse(
            "release buildType must never reference signingConfigs.debug",
            Regex("""signingConfigs\s*\.\s*debug\b""").containsMatchIn(releaseBlock),
        )
        assertFalse(
            "release buildType must never look up debug signingConfig by name",
            Regex("""signingConfigs\s*\.\s*getByName\s*\(\s*["']debug["']\s*\)""").containsMatchIn(releaseBlock),
        )
        assertFalse(
            "release buildType must never reference debug.keystore",
            releaseBlock.contains("debug.keystore"),
        )
        assertTrue(
            "release buildType must assign signingConfig conditionally to signingConfigs.release or null",
            Regex("""signingConfig\s*=\s*hasValidReleaseSigning\s*\?\s*signingConfigs\.release\s*:\s*null""")
                .containsMatchIn(releaseBlock),
        )
    }

    @Test
    fun releaseBuildTypeHardcodesAllDefaultModelFieldsToEmptyString() {
        val code = stripGroovyComments(readAppBuildGradle())
        val buildTypesBlock = extractNamedBlock(code, "buildTypes")
        val releaseBlock = extractNamedBlock(buildTypesBlock, "release")

        for (field in DEFAULT_MODEL_FIELDS) {
            val exactEmptyDecl = Regex(
                """buildConfigField\s+["']String["']\s*,\s*["']$field["']\s*,\s*(?:"\\"\\""|'""')""",
            )
            assertTrue(
                "release buildType must hardcode $field to empty string \"\"",
                exactEmptyDecl.containsMatchIn(releaseBlock),
            )
        }

        assertFalse(
            "release buildType must not read local.properties or -P properties for BuildConfig",
            Regex("""\b(localProps|findProperty|resolveDebugModelOpt|resolveOpt)\b""").containsMatchIn(releaseBlock),
        )
    }

    @Test
    fun debugBuildTypeRetainsOptionalDefaultModelInjection() {
        val code = stripGroovyComments(readAppBuildGradle())
        val buildTypesBlock = extractNamedBlock(code, "buildTypes")
        val debugBlock = extractNamedBlock(buildTypesBlock, "debug")

        for (field in DEFAULT_MODEL_FIELDS) {
            assertTrue(
                "debug buildType should retain optional BuildConfig injection for $field",
                debugBlock.contains(field),
            )
        }
    }

    @Test
    fun releaseSigningSupportsEnvLocalPropertiesAndFailFastFlag() {
        val code = stripGroovyComments(readAppBuildGradle())

        val requiredEnvKeys = listOf(
            "POCKETRUN_RELEASE_STORE_FILE",
            "POCKETRUN_RELEASE_STORE_PASSWORD",
            "POCKETRUN_RELEASE_KEY_ALIAS",
            "POCKETRUN_RELEASE_KEY_PASSWORD",
        )
        for (envKey in requiredEnvKeys) {
            assertTrue("Missing env key $envKey in build.gradle", code.contains("\"$envKey\""))
        }

        val requiredLocalPropKeys = listOf(
            "pocketrun.releaseStoreFile",
            "pocketrun.releaseStorePassword",
            "pocketrun.releaseKeyAlias",
            "pocketrun.releaseKeyPassword",
        )
        for (propKey in requiredLocalPropKeys) {
            assertTrue("Missing local.properties key $propKey in build.gradle", code.contains("\"$propKey\""))
        }

        assertTrue(
            "build.gradle must support -PpocketrunRequireReleaseSigning=true fail-fast guard",
            code.contains("pocketrunRequireReleaseSigning") && code.contains("GradleException"),
        )
    }

    @Test
    fun androidGitignoreIgnoresReleaseKeystoreSecrets() {
        val gitignore = readAndroidGitignore()
        val lines = gitignore.lines().map { it.trim() }
        assertTrue("app/android/.gitignore must ignore *.jks", lines.contains("*.jks"))
        assertTrue("app/android/.gitignore must ignore release.keystore", lines.contains("release.keystore"))
        assertTrue("app/android/.gitignore must ignore keystore.properties", lines.contains("keystore.properties"))
    }

    private fun readAppBuildGradle(): String {
        val explicit = System.getProperty("pocketrun.app.build.gradle")?.let(::File)
        val candidates = listOfNotNull(
            explicit,
            File("app/android/app/build.gradle"),
            File("app/build.gradle"),
            File("build.gradle"),
        )
        val file = candidates.firstOrNull {
            it.isFile && Regex("""namespace\s*=?\s*["']io\.github\.kkkhs\.pocketrun["']""").containsMatchIn(it.readText())
        }
        assertNotNull("app/android/app/build.gradle was not found", file)
        return file!!.readText()
    }

    private fun readAndroidGitignore(): String {
        val candidates = listOf(
            File("app/android/.gitignore"),
            File(".gitignore"),
            File("../.gitignore"),
        )
        val file = candidates.firstOrNull { it.isFile && it.readText().contains("keystore.properties") }
        assertNotNull("app/android/.gitignore was not found", file)
        return file!!.readText()
    }

    private fun stripGroovyComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inSingle = false
        var inDouble = false
        while (i < source.length) {
            val c = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inSingle -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(next)
                        i += 2
                        continue
                    }
                    if (c == '\'') inSingle = false
                    i++
                }
                inDouble -> {
                    out.append(c)
                    if (c == '\\' && i + 1 < source.length) {
                        out.append(next)
                        i += 2
                        continue
                    }
                    if (c == '"') inDouble = false
                    i++
                }
                c == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') i++
                }
                c == '/' && next == '*' -> {
                    i += 2
                    while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) i++
                    i = (i + 2).coerceAtMost(source.length)
                }
                c == '\'' -> {
                    inSingle = true
                    out.append(c)
                    i++
                }
                c == '"' -> {
                    inDouble = true
                    out.append(c)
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

    private fun extractNamedBlock(source: String, blockName: String): String {
        val match = Regex("""\b$blockName\s*\{""").find(source)
        assertNotNull("Expected Groovy block '$blockName { ... }' was not found", match)
        val openBraceIndex = source.indexOf('{', match!!.range.first)
        var depth = 0
        var inSingle = false
        var inDouble = false
        var i = openBraceIndex
        while (i < source.length) {
            val c = source[i]
            when {
                inSingle -> {
                    if (c == '\\' && i + 1 < source.length) {
                        i += 2
                        continue
                    }
                    if (c == '\'') inSingle = false
                }
                inDouble -> {
                    if (c == '\\' && i + 1 < source.length) {
                        i += 2
                        continue
                    }
                    if (c == '"') inDouble = false
                }
                c == '\'' -> inSingle = true
                c == '"' -> inDouble = true
                c == '{' -> depth++
                c == '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBraceIndex + 1, i)
                    }
                }
            }
            i++
        }
        throw AssertionError("Unclosed Groovy block '$blockName'")
    }
}
