package io.github.kkkhs.pocketrun.taskhost

import android.content.Context
import android.util.AtomicFile
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

enum class ScheduleKind(val wireName: String) {
    DAILY("daily"),
    INTERVAL_HOURS("interval_hours"),
    ONCE("once");

    companion object {
        fun fromWireName(value: String?): ScheduleKind = when (value?.trim()?.lowercase()) {
            "daily" -> DAILY
            "interval_hours" -> INTERVAL_HOURS
            "once" -> ONCE
            else -> throw IllegalArgumentException("INVALID_SCHEDULE_KIND")
        }
    }
}

internal data class ScheduledTask(
    val id: String,
    val title: String,
    val prompt: String,
    val scheduleKind: ScheduleKind,
    val hour: Int,
    val minute: Int,
    val intervalHours: Int,
    val enabled: Boolean,
    val createdAtMillis: Long,
    val nextRunAtMillis: Long,
    val lastRunAtMillis: Long? = null,
    val lastStatus: String = "idle",
    val lastSummary: String = "",
    val lastConversationId: String? = null,
)

internal interface ScheduledTaskRepository {
    fun list(): List<ScheduledTask>
    fun get(id: String): ScheduledTask?
    fun create(
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): ScheduledTask

    fun setEnabled(id: String, enabled: Boolean, nowMillis: Long = System.currentTimeMillis()): List<ScheduledTask>
    fun update(
        id: String,
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): ScheduledTask
    fun markRunning(id: String, nowMillis: Long = System.currentTimeMillis()): List<ScheduledTask>
    fun recordCompletion(
        id: String,
        succeeded: Boolean,
        summary: String,
        conversationId: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ): List<ScheduledTask>

    fun delete(id: String): List<ScheduledTask>
}

internal object ScheduledTaskClock {
    private const val HOUR_MILLIS = 3_600_000L

    fun computeNextRunMillis(
        kind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val safeInterval = intervalHours.coerceIn(1, 24)
        return when (kind) {
            ScheduleKind.INTERVAL_HOURS -> nowMillis + safeInterval * HOUR_MILLIS
            ScheduleKind.DAILY, ScheduleKind.ONCE -> {
                val cal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = nowMillis
                    set(Calendar.HOUR_OF_DAY, safeHour)
                    set(Calendar.MINUTE, safeMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (cal.timeInMillis <= nowMillis + 1_000L) {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                cal.timeInMillis
            }
        }
    }

    fun formatScheduleLabel(task: ScheduledTask): String {
        val hhmm = String.format(Locale.US, "%02d:%02d", task.hour.coerceIn(0, 23), task.minute.coerceIn(0, 59))
        return when (task.scheduleKind) {
            ScheduleKind.DAILY -> "每天 $hhmm"
            ScheduleKind.INTERVAL_HOURS -> "每 ${task.intervalHours.coerceIn(1, 24)} 小时"
            ScheduleKind.ONCE -> "单次 $hhmm"
        }
    }

    fun formatNextRunLabel(
        task: ScheduledTask,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (!task.enabled || task.nextRunAtMillis <= 0L) return "已暂停"
        val delta = task.nextRunAtMillis - nowMillis
        if (delta <= 60_000L) return "即将运行"
        val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val nextCal = Calendar.getInstance(timeZone).apply { timeInMillis = task.nextRunAtMillis }
        val hhmm = SimpleDateFormat("HH:mm", Locale.CHINA).apply { this.timeZone = timeZone }
            .format(Date(task.nextRunAtMillis))
        val sameYear = nowCal.get(Calendar.YEAR) == nextCal.get(Calendar.YEAR)
        val dayDiff = nextCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "今天 $hhmm"
            sameYear && dayDiff == 1 -> "明天 $hhmm"
            else -> SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).apply { this.timeZone = timeZone }
                .format(Date(task.nextRunAtMillis))
        }
    }
}

internal object ScheduledTaskCodec {
    const val MAX_TASKS = 32
    const val MAX_TITLE_BYTES = 96
    const val MAX_PROMPT_BYTES = 1_024
    const val MAX_SUMMARY_BYTES = 512
    const val MAX_STORE_BYTES = 128 * 1024

    private val mapper = ObjectMapper()
    private val TASK_ID_REGEX = Regex("sched_[a-f0-9]{16}")
    private val ALLOWED_STATUSES = setOf("idle", "running", "succeeded", "failed")

    fun newTaskId(): String = "sched_" + UUID.randomUUID().toString().replace("-", "").take(16)

    fun validateTaskId(id: String) {
        require(TASK_ID_REGEX.matches(id)) { "INVALID_SCHEDULED_TASK_ID" }
    }

    fun validateTitle(title: String): String {
        val cleaned = title.replace('\r', ' ').replace('\n', ' ').trim()
        require(cleaned.isNotEmpty() && utf8(cleaned).size <= MAX_TITLE_BYTES) { "INVALID_SCHEDULED_TASK_TITLE" }
        return cleaned
    }

    fun validatePrompt(prompt: String): String {
        val cleaned = prompt.trim()
        require(cleaned.isNotEmpty() && !cleaned.contains('\u0000') && utf8(cleaned).size <= MAX_PROMPT_BYTES) {
            "INVALID_SCHEDULED_TASK_PROMPT"
        }
        return cleaned
    }

    fun encode(tasks: List<ScheduledTask>): ByteArray {
        require(tasks.size <= MAX_TASKS) { "SCHEDULED_TASK_BUDGET" }
        val seen = HashSet<String>(tasks.size)
        val root = mapper.createObjectNode()
        root.put("schema", 1)
        val array = root.putArray("tasks")
        tasks.forEach { task ->
            validateTaskId(task.id)
            require(seen.add(task.id)) { "DUPLICATE_SCHEDULED_TASK_ID" }
            val title = validateTitle(task.title)
            val prompt = validatePrompt(task.prompt)
            require(task.hour in 0..23 && task.minute in 0..59 && task.intervalHours in 1..24) {
                "INVALID_SCHEDULE_TIME"
            }
            require(task.lastStatus in ALLOWED_STATUSES) { "INVALID_SCHEDULE_STATUS" }
            val node = array.addObject()
            node.put("id", task.id)
            node.put("title", title)
            node.put("prompt", prompt)
            node.put("scheduleKind", task.scheduleKind.wireName)
            node.put("hour", task.hour)
            node.put("minute", task.minute)
            node.put("intervalHours", task.intervalHours)
            node.put("enabled", task.enabled)
            node.put("createdAtMillis", task.createdAtMillis)
            node.put("nextRunAtMillis", task.nextRunAtMillis)
            if (task.lastRunAtMillis != null) node.put("lastRunAtMillis", task.lastRunAtMillis)
            node.put("lastStatus", task.lastStatus)
            node.put("lastSummary", WebSearchClient.truncateUtf8(task.lastSummary, MAX_SUMMARY_BYTES).first)
            if (!task.lastConversationId.isNullOrBlank()) node.put("lastConversationId", task.lastConversationId)
        }
        return utf8(mapper.writeValueAsString(root)).also {
            require(it.size <= MAX_STORE_BYTES) { "SCHEDULED_TASK_STORE_BUDGET" }
        }
    }

    fun decode(bytes: ByteArray): List<ScheduledTask> {
        require(bytes.size in 1..MAX_STORE_BYTES) { "SCHEDULED_TASK_STORE_BUDGET" }
        val json = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
        val root = mapper.readTree(json)
        require(root.isObject && root.path("schema").isInt && root.path("schema").intValue() == 1) {
            "INVALID_SCHEDULE_SCHEMA"
        }
        val listNode = root.path("tasks")
        require(listNode.isArray && listNode.size() <= MAX_TASKS) { "SCHEDULED_TASK_BUDGET" }
        val seen = HashSet<String>(listNode.size())
        val out = ArrayList<ScheduledTask>(listNode.size())
        for (node in listNode) {
            require(node.isObject) { "INVALID_SCHEDULE_ENTRY" }
            val id = node.path("id").asText()
            validateTaskId(id)
            require(seen.add(id)) { "DUPLICATE_SCHEDULED_TASK_ID" }
            val title = validateTitle(node.path("title").asText())
            val prompt = validatePrompt(node.path("prompt").asText())
            val kind = ScheduleKind.fromWireName(node.path("scheduleKind").asText())
            val hour = node.path("hour").asInt(8).coerceIn(0, 23)
            val minute = node.path("minute").asInt(0).coerceIn(0, 59)
            val intervalHours = node.path("intervalHours").asInt(4).coerceIn(1, 24)
            val enabled = node.path("enabled").asBoolean(true)
            val createdAt = node.path("createdAtMillis").asLong(0L).coerceAtLeast(0L)
            val nextRunAt = node.path("nextRunAtMillis").asLong(0L).coerceAtLeast(0L)
            val lastRunAt = if (node.hasNonNull("lastRunAtMillis")) node.path("lastRunAtMillis").asLong() else null
            val lastStatus = node.path("lastStatus").asText("idle").takeIf { it in ALLOWED_STATUSES } ?: "idle"
            val lastSummary = node.path("lastSummary").asText("")
            val lastConvId = node.path("lastConversationId").takeIf { !it.isMissingNode && !it.isNull }?.asText()?.ifBlank { null }
            out += ScheduledTask(
                id = id,
                title = title,
                prompt = prompt,
                scheduleKind = kind,
                hour = hour,
                minute = minute,
                intervalHours = intervalHours,
                enabled = enabled,
                createdAtMillis = createdAt,
                nextRunAtMillis = nextRunAt,
                lastRunAtMillis = lastRunAt,
                lastStatus = lastStatus,
                lastSummary = lastSummary,
                lastConversationId = lastConvId,
            )
        }
        return out
    }

    private fun utf8(text: String): ByteArray {
        val buf = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(text))
        return ByteArray(buf.remaining()).also { buf.get(it) }
    }
}

/**
 * Encrypted persistent store for user & agent scheduled tasks.
 */
internal class ScheduledTaskStore(
    context: Context,
    private val alias: String = ALIAS,
    private val onChanged: ((List<ScheduledTask>) -> Unit)? = null,
) : ScheduledTaskRepository, Closeable {
    private val file = AtomicFile(File(context.noBackupFilesDir, "scheduled_tasks.bin"))
    private var closed = false

    override fun list(): List<ScheduledTask> = synchronized(LOCK) {
        checkOpen()
        loadLocked()
    }

    override fun get(id: String): ScheduledTask? = synchronized(LOCK) {
        checkOpen()
        ScheduledTaskCodec.validateTaskId(id)
        loadLocked().firstOrNull { it.id == id }
    }

    override fun create(
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int,
        nowMillis: Long,
    ): ScheduledTask {
        val created = synchronized(LOCK) {
            checkOpen()
            val current = loadLocked().toMutableList()
            require(current.size < ScheduledTaskCodec.MAX_TASKS) { "定时任务已达上限（最多 ${ScheduledTaskCodec.MAX_TASKS} 个）。" }
            val safeTitle = ScheduledTaskCodec.validateTitle(title)
            val safePrompt = ScheduledTaskCodec.validatePrompt(prompt)
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            val safeInterval = intervalHours.coerceIn(1, 24)
            val nextRun = ScheduledTaskClock.computeNextRunMillis(
                kind = scheduleKind,
                hour = safeHour,
                minute = safeMinute,
                intervalHours = safeInterval,
                nowMillis = nowMillis,
            )
            val task = ScheduledTask(
                id = ScheduledTaskCodec.newTaskId(),
                title = safeTitle,
                prompt = safePrompt,
                scheduleKind = scheduleKind,
                hour = safeHour,
                minute = safeMinute,
                intervalHours = safeInterval,
                enabled = true,
                createdAtMillis = nowMillis,
                nextRunAtMillis = nextRun,
            )
            current.add(0, task)
            writeLocked(current)
            task to current.toList()
        }
        onChanged?.invoke(created.second)
        return created.first
    }

    override fun setEnabled(id: String, enabled: Boolean, nowMillis: Long): List<ScheduledTask> {
        val updated = synchronized(LOCK) {
            checkOpen()
            ScheduledTaskCodec.validateTaskId(id)
            val current = loadLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            require(idx >= 0) { "SCHEDULED_TASK_NOT_FOUND" }
            val task = current[idx]
            val nextRun = if (enabled) {
                ScheduledTaskClock.computeNextRunMillis(
                    kind = task.scheduleKind,
                    hour = task.hour,
                    minute = task.minute,
                    intervalHours = task.intervalHours,
                    nowMillis = nowMillis,
                )
            } else {
                0L
            }
            current[idx] = task.copy(enabled = enabled, nextRunAtMillis = nextRun)
            writeLocked(current)
            current.toList()
        }
        onChanged?.invoke(updated)
        return updated
    }

    override fun update(
        id: String,
        title: String,
        prompt: String,
        scheduleKind: ScheduleKind,
        hour: Int,
        minute: Int,
        intervalHours: Int,
        nowMillis: Long,
    ): ScheduledTask {
        val result = synchronized(LOCK) {
            checkOpen()
            ScheduledTaskCodec.validateTaskId(id)
            val current = loadLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            require(idx >= 0) { "SCHEDULED_TASK_NOT_FOUND" }
            val existing = current[idx]
            val safeTitle = ScheduledTaskCodec.validateTitle(title)
            val safePrompt = ScheduledTaskCodec.validatePrompt(prompt)
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            val safeInterval = intervalHours.coerceIn(1, 24)
            val nextRun = if (existing.enabled) {
                ScheduledTaskClock.computeNextRunMillis(
                    kind = scheduleKind,
                    hour = safeHour,
                    minute = safeMinute,
                    intervalHours = safeInterval,
                    nowMillis = nowMillis,
                )
            } else {
                0L
            }
            val updatedTask = existing.copy(
                title = safeTitle,
                prompt = safePrompt,
                scheduleKind = scheduleKind,
                hour = safeHour,
                minute = safeMinute,
                intervalHours = safeInterval,
                nextRunAtMillis = nextRun,
            )
            current[idx] = updatedTask
            writeLocked(current)
            updatedTask to current.toList()
        }
        onChanged?.invoke(result.second)
        return result.first
    }

    override fun markRunning(id: String, nowMillis: Long): List<ScheduledTask> {
        val updated = synchronized(LOCK) {
            checkOpen()
            ScheduledTaskCodec.validateTaskId(id)
            val current = loadLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized current.toList()
            current[idx] = current[idx].copy(lastStatus = "running", lastRunAtMillis = nowMillis)
            writeLocked(current)
            current.toList()
        }
        onChanged?.invoke(updated)
        return updated
    }

    override fun recordCompletion(
        id: String,
        succeeded: Boolean,
        summary: String,
        conversationId: String?,
        nowMillis: Long,
    ): List<ScheduledTask> {
        val updated = synchronized(LOCK) {
            checkOpen()
            ScheduledTaskCodec.validateTaskId(id)
            val current = loadLocked().toMutableList()
            val idx = current.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized current.toList()
            val task = current[idx]
            val keepEnabled = task.enabled && task.scheduleKind != ScheduleKind.ONCE
            val nextRun = if (keepEnabled) {
                ScheduledTaskClock.computeNextRunMillis(
                    kind = task.scheduleKind,
                    hour = task.hour,
                    minute = task.minute,
                    intervalHours = task.intervalHours,
                    nowMillis = nowMillis,
                )
            } else {
                0L
            }
            val cleanSummary = summary.replace('\r', ' ').replace('\n', ' ').trim()
            current[idx] = task.copy(
                enabled = keepEnabled,
                nextRunAtMillis = nextRun,
                lastRunAtMillis = nowMillis,
                lastStatus = if (succeeded) "succeeded" else "failed",
                lastSummary = WebSearchClient.truncateUtf8(cleanSummary, ScheduledTaskCodec.MAX_SUMMARY_BYTES).first,
                lastConversationId = conversationId ?: task.lastConversationId,
            )
            writeLocked(current)
            current.toList()
        }
        onChanged?.invoke(updated)
        return updated
    }

    override fun delete(id: String): List<ScheduledTask> {
        val updated = synchronized(LOCK) {
            checkOpen()
            ScheduledTaskCodec.validateTaskId(id)
            val current = loadLocked().toMutableList()
            val removed = current.removeAll { it.id == id }
            require(removed) { "SCHEDULED_TASK_NOT_FOUND" }
            writeLocked(current)
            current.toList()
        }
        onChanged?.invoke(updated)
        return updated
    }

    private fun loadLocked(): List<ScheduledTask> {
        return try {
            val plaintext = EncryptedSnapshotFile.read(file, alias, AAD, ScheduledTaskCodec.MAX_STORE_BYTES)
                ?: return emptyList()
            try {
                ScheduledTaskCodec.decode(plaintext)
            } finally {
                plaintext.fill(0)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeLocked(tasks: List<ScheduledTask>) {
        val plaintext = ScheduledTaskCodec.encode(tasks)
        try {
            EncryptedSnapshotFile.write(file, alias, AAD, plaintext, ScheduledTaskCodec.MAX_STORE_BYTES)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun checkOpen() {
        check(!closed) { "SCHEDULED_TASK_STORE_CLOSED" }
    }

    override fun close() = synchronized(LOCK) { closed = true }

    companion object {
        private const val ALIAS = "pocketrun.scheduled_tasks.v1"
        private val AAD = "pocketrun.scheduled_tasks.v1".toByteArray(Charsets.UTF_8)
        private val LOCK = Any()
    }
}
