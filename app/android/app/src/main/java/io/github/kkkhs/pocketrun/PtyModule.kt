package io.github.kkkhs.pocketrun

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Pure-Kotlin PTY input/output/dimension policy retained after React Native bridge removal. */
object PtyModule {
    const val NAME = "PocketRunPty"
    const val MAX_OUTPUT_BYTES = 64 * 1024
    const val DEFAULT_TIMEOUT_MS = 120_000L
    private val TOKEN = Regex("[a-zA-Z0-9_.:-]{1,64}")
    private val CONTROLS = mapOf(
        "interrupt" to PtySession.Control.INTERRUPT,
        "eof" to PtySession.Control.END_OF_INPUT,
        "form-feed" to PtySession.Control.FORM_FEED,
        "suspend" to PtySession.Control.SUSPEND,
        "quit" to PtySession.Control.QUIT,
    )

    internal fun supportsRuntime(sdk: Int, app64Bit: Boolean, arm64: Boolean) = sdk >= 34 && app64Bit && arm64

    internal fun validateStart(token: String, columns: Double, rows: Double): Pair<Int, Int> {
        require(TOKEN.matches(token)) { "PTY token 无效。" }
        return validateDimensions(columns, rows)
    }

    internal fun validateDimensions(columns: Double, rows: Double): Pair<Int, Int> {
        require(columns.isFinite() && rows.isFinite() && columns == columns.toInt().toDouble() && rows == rows.toInt().toDouble()) {
            "PTY 尺寸必须是整数。"
        }
        val width = columns.toInt()
        val height = rows.toInt()
        require(width in PtySession.MIN_CELLS..PtySession.MAX_CELLS && height in PtySession.MIN_CELLS..PtySession.MAX_CELLS) {
            "PTY 尺寸必须在 16..400。"
        }
        return width to height
    }

    internal fun scheduleTimeout(scheduler: ScheduledExecutorService, timeoutMillis: Long, action: () -> Unit): ScheduledFuture<*> {
        require(timeoutMillis in 1..DEFAULT_TIMEOUT_MS)
        return scheduler.schedule(action, timeoutMillis, TimeUnit.MILLISECONDS)
    }

    internal fun isGone(directory: File, inspect: (File) -> Unit = { file ->
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        Unit
    }): Boolean = try {
        inspect(directory)
        false
    } catch (_: NoSuchFileException) {
        true
    }

    internal fun cleanupFailureMessage(error: Throwable): String {
        val message = error.message ?: error.javaClass.simpleName
        return if (message.startsWith("cleanup_unproven:")) message else "cleanup_unproven: $message"
    }

    internal fun classifyStatus(timedOut: Boolean, cancelled: Boolean, exit: PtyExit?): String = when {
        timedOut -> "timed_out"
        cancelled -> "cancelled"
        exit?.kind == PtyExit.Kind.EXITED -> "exited"
        exit?.kind == PtyExit.Kind.SIGNALED -> "signaled"
        else -> "failed"
    }

    internal fun interaction(text: String, control: String): Pair<ByteArray?, PtySession.Control?> {
        require((text.isNotEmpty()) xor control.isNotEmpty()) { "每次只能发送文本或一个控制字符。" }
        if (text.isNotEmpty()) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            require(bytes.size in 1..PtySession.MAX_INPUT_BYTES) { "PTY 文本 UTF-8 输入上限为 4 KiB。" }
            return bytes to null
        }
        return null to requireNotNull(CONTROLS[control]) { "PTY 控制字符不在固定白名单。" }
    }

    internal fun appendBounded(output: StringBuilder, currentBytes: Int, text: String): Int {
        if (text.isEmpty() || currentBytes >= MAX_OUTPUT_BYTES) return currentBytes
        val remaining = MAX_OUTPUT_BYTES - currentBytes
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= remaining) {
            output.append(text)
            return currentBytes + bytes.size
        }
        var used = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            val encoded = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
            if (used + encoded > remaining) break
            output.appendCodePoint(codePoint)
            used += encoded
            index += Character.charCount(codePoint)
        }
        return currentBytes + used
    }
}
