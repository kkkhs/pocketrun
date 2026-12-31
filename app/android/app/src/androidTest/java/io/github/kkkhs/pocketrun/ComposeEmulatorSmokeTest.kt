package io.github.kkkhs.pocketrun

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-screen API 36 emulator smoke and visual evidence test (zero real API keys).
 * Launches [MainActivity] via [ActivityScenario], walks through Onboarding, Chat, Tasks,
 * and Settings, asserts core UI surfaces render cleanly without crashing, and writes
 * redacted PNG screenshots into the app external cache directory for CI artifact archival.
 */
@RunWith(AndroidJUnit4::class)
class ComposeEmulatorSmokeTest {
    private lateinit var device: UiDevice
    private lateinit var screenshotDir: File

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        val targetContext = instrumentation.targetContext
        val cacheBase = targetContext.externalCacheDir ?: targetContext.cacheDir
        screenshotDir = File(cacheBase, SCREENSHOT_DIR_NAME).apply {
            if (exists()) {
                listFiles()?.forEach { it.delete() }
            } else {
                mkdirs()
            }
        }
        runShellCommand("rm -rf $PERSISTED_SCREENSHOT_DIR")
        runShellCommand("mkdir -p $PERSISTED_SCREENSHOT_DIR")
    }

    @Test
    fun launchesMainActivityTraversesCoreScreensAndCapturesScreenshots() {
        val capturedFiles = mutableListOf<File>()

        ActivityScenario.launch(MainActivity::class.java).use {
            device.waitForIdle(IDLE_TIMEOUT_MS)

            // 1. Fresh zero-credential install lands on Onboarding welcome -> model setup -> skip
            val onOnboarding = device.wait(Until.hasObject(By.text("你好，我是 PocketRun")), LAUNCH_TIMEOUT_MS)
            if (onOnboarding) {
                assertNotNull(
                    "Onboarding primary CTA must render",
                    device.wait(Until.findObject(By.text("1 分钟连上 AI 开始使用")), UI_TIMEOUT_MS),
                )
                capturedFiles += captureScreen("01-onboarding-welcome")

                device.findObject(By.text("1 分钟连上 AI 开始使用")).click()
                assertTrue(
                    "Model setup step must appear after tapping primary CTA",
                    device.wait(Until.hasObject(By.text("连接你的大模型")), UI_TIMEOUT_MS),
                )
                capturedFiles += captureScreen("02-onboarding-model")

                val skipNode = device.wait(Until.findObject(By.text("跳过")), UI_TIMEOUT_MS)
                    ?: run {
                        device.swipe(540, 1500, 540, 500, 12)
                        device.wait(Until.findObject(By.text("跳过")), UI_TIMEOUT_MS)
                    }
                assertNotNull("Skip action must be reachable on model setup screen", skipNode)
                skipNode!!.click()
            }

            // 2. Chat welcome stage
            val drawerButton = device.wait(Until.findObject(By.desc("打开侧边栏")), LAUNCH_TIMEOUT_MS)
            assertNotNull("Chat top bar drawer anchor must render", drawerButton)
            assertNotNull(
                "Chat new-conversation button must render",
                device.wait(Until.findObject(By.desc("新建对话")), UI_TIMEOUT_MS),
            )
            capturedFiles += captureScreen("03-chat-welcome")

            // 3. Open navigation drawer -> Tasks screen (Inbox + Schedules tabs)
            drawerButton!!.click()
            val tasksEntry = device.wait(Until.findObject(By.textContains("今日动态与任务")), UI_TIMEOUT_MS)
            assertNotNull("Navigation drawer must expose Tasks entry", tasksEntry)
            tasksEntry!!.click()

            assertTrue(
                "Tasks header must render",
                device.wait(Until.hasObject(By.text("动态与任务")), UI_TIMEOUT_MS),
            )
            assertNotNull(
                "Tasks screen must expose Schedules tab",
                device.wait(Until.findObject(By.res("tasks_tab_schedules")), UI_TIMEOUT_MS),
            )
            capturedFiles += captureScreen("04-tasks-screen")

            val schedulesTab = device.wait(Until.findObject(By.res("tasks_tab_schedules")), UI_TIMEOUT_MS)
            assertNotNull("Schedules tab must remain reachable before click", schedulesTab)
            schedulesTab!!.click()
            assertTrue(
                "Schedules tab must display built-in templates section",
                device.wait(Until.hasObject(By.text("一键启用常用定时助手")), UI_TIMEOUT_MS),
            )
            capturedFiles += captureScreen("04b-tasks-schedules")

            // Return to Chat via system back
            device.pressBack()
            val drawerAfterTasks = device.wait(Until.findObject(By.desc("打开侧边栏")), UI_TIMEOUT_MS)
            assertNotNull("Back navigation from Tasks must return to Chat", drawerAfterTasks)

            // 4. Open navigation drawer -> Settings screen
            drawerAfterTasks!!.click()
            val settingsEntry = device.wait(Until.findObject(By.text("设置与模型")), UI_TIMEOUT_MS)
            assertNotNull("Navigation drawer must expose Settings entry", settingsEntry)
            settingsEntry!!.click()

            assertTrue(
                "Settings model section must render",
                device.wait(Until.hasObject(By.text("添加或更新模型（Android Keystore 加密）")), UI_TIMEOUT_MS),
            )
            capturedFiles += captureScreen("05-settings-screen")
        }

        assertTrue(
            "Expected at least 4 core screen captures (Chat, Tasks Inbox, Tasks Schedules, Settings), got ${capturedFiles.size}",
            capturedFiles.size >= 4,
        )
        for (file in capturedFiles) {
            assertValidLocalPng(file)
        }
    }

    private fun captureScreen(name: String): File {
        device.waitForIdle(IDLE_TIMEOUT_MS)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull("uiAutomation.takeScreenshot() returned null for $name", bitmap)
        val target = File(screenshotDir, "$name.png")
        try {
            FileOutputStream(target).use { out ->
                assertTrue(
                    "Failed to encode PNG screenshot for $name",
                    bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, out),
                )
            }
        } finally {
            bitmap?.recycle()
        }
        assertValidLocalPng(target)
        persistScreenshotForHostPull(target, name)
        return target
    }

    private fun assertValidLocalPng(file: File) {
        assertTrue("Screenshot missing: ${file.absolutePath}", file.isFile)
        assertTrue("Screenshot unexpectedly tiny (${file.length()} B): ${file.name}", file.length() > MIN_PNG_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        assertTrue(
            "Decoded PNG dimensions invalid for ${file.name}: ${bounds.outWidth}x${bounds.outHeight}",
            bounds.outWidth > 0 && bounds.outHeight > 0,
        )
    }

    private fun persistScreenshotForHostPull(source: File, name: String) {
        val persistedPath = "$PERSISTED_SCREENSHOT_DIR/$name.png"
        runShellCommand("mkdir -p $PERSISTED_SCREENSHOT_DIR")
        runCatching { runShellCommand("cp ${source.absolutePath} $persistedPath") }
        var persistedBytes = readRemoteFileSize(persistedPath)
        if (persistedBytes <= MIN_PNG_BYTES) {
            runShellCommand("screencap -p $persistedPath")
            persistedBytes = readRemoteFileSize(persistedPath)
        }
        assertTrue(
            "Persisted emulator screenshot missing or tiny ($persistedBytes B): $persistedPath",
            persistedBytes > MIN_PNG_BYTES,
        )
    }

    private fun readRemoteFileSize(remotePath: String): Long {
        val output = runShellCommand("wc -c $remotePath").trim()
        return output.split(Regex("\\s+")).firstOrNull()?.toLongOrNull() ?: 0L
    }

    private fun runShellCommand(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    companion object {
        private const val SCREENSHOT_DIR_NAME = "emulator-screenshots"
        private const val PERSISTED_SCREENSHOT_DIR = "/data/local/tmp/pocketrun-emulator-screenshots"
        private const val MIN_PNG_BYTES = 1024L
        private const val LAUNCH_TIMEOUT_MS = 15_000L
        private const val UI_TIMEOUT_MS = 8_000L
        private const val IDLE_TIMEOUT_MS = 3_000L
    }
}
