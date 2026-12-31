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

enum class InboxItemKind(val wireName: String) {
    BRIEFING("briefing"),
    RESEARCH("research"),
    ARTIFACT("artifact"),
    ALERT("alert");

    companion object {
        fun fromWireName(value: String?): InboxItemKind = when (value?.trim()?.lowercase()) {
            "briefing" -> BRIEFING
            "research" -> RESEARCH
            "artifact" -> ARTIFACT
            "alert" -> ALERT
            else -> BRIEFING
        }
    }
}

enum class InboxItemStatus(val wireName: String) {
    UNREAD("unread"),
    READ("read"),
    DONE("done");

    companion object {
        fun fromWireName(value: String?): InboxItemStatus = when (value?.trim()?.lowercase()) {
            "unread" -> UNREAD
            "read" -> READ
            "done" -> DONE
            else -> UNREAD
        }
    }
}

internal data class AgentInboxItem(
    val id: String,
    val kind: InboxItemKind,
    val title: String,
    val summary: String,
    val conversationId: String? = null,
    val taskId: String? = null,
    val artifactPath: String? = null,
    val sourceCount: Int = 0,
    val createdAtMillis: Long,
    val status: InboxItemStatus = InboxItemStatus.UNREAD,
)

internal object AgentInboxCodec {
    const val MAX_ITEMS = 80
    const val MAX_TITLE_BYTES = 128
    const val MAX_SUMMARY_BYTES = 640
    const val MAX_STORE_BYTES = 256 * 1024

    private val mapper = ObjectMapper()
    private val ITEM_ID_REGEX = Regex("inbox_[a-f0-9]{16}")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")
    private val MARKDOWN_INLINE_REGEX = Regex("[*`_~]+")
    private val MARKDOWN_BLOCK_REGEX = Regex("^[#>]+\\s*")

    fun newItemId(): String = "inbox_" + UUID.randomUUID().toString().replace("-", "").take(16)

    fun cleanSummaryPreview(markdown: String, maxChars: Int = 180): String {
        val noLinks = MARKDOWN_LINK_REGEX.replace(markdown, "$1")
        val noInline = MARKDOWN_INLINE_REGEX.replace(noLinks, "")
        val collapsed = noInline
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { line ->
                MARKDOWN_BLOCK_REGEX.replace(line.trim(), "")
                    .replace(Regex("^[-•+]\\s+"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { it.isNotEmpty() && !it.startsWith("|---") && !it.startsWith("---") }
            .joinToString(" · ")
        val trimmed = collapsed.trim()
        return if (trimmed.length > maxChars) trimmed.take(maxChars).trimEnd() + "…" else trimmed
    }

    fun isSameLocalDay(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Boolean {
        val a = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }
        val b = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    fun formatRelativeTime(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val diff = (nowMillis - timestampMillis).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            isSameLocalDay(timestampMillis, nowMillis, timeZone) -> {
                val fmt = SimpleDateFormat("今天 HH:mm", Locale.CHINA).apply { this.timeZone = timeZone }
                fmt.format(Date(timestampMillis))
            }
            else -> {
                val fmt = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).apply { this.timeZone = timeZone }
                fmt.format(Date(timestampMillis))
            }
        }
    }

    fun encode(items: List<AgentInboxItem>): ByteArray {
        val bounded = items.take(MAX_ITEMS)
        val root = mapper.createObjectNode()
        root.put("schema", 1)
        val arr = root.putArray("items")
        bounded.forEach { item ->
            require(ITEM_ID_REGEX.matches(item.id)) { "INVALID_INBOX_ID" }
            val node = arr.addObject()
            node.put("id", item.id)
            node.put("kind", item.kind.wireName)
            node.put("title", WebSearchClient.truncateUtf8(item.title.trim().ifEmpty { "动态更新" }, MAX_TITLE_BYTES).first)
            node.put("summary", WebSearchClient.truncateUtf8(item.summary.trim(), MAX_SUMMARY_BYTES).first)
            if (!item.conversationId.isNullOrBlank()) node.put("conversationId", item.conversationId)
            if (!item.taskId.isNullOrBlank()) node.put("taskId", item.taskId)
            if (!item.artifactPath.isNullOrBlank()) node.put("artifactPath", item.artifactPath)
            node.put("sourceCount", item.sourceCount.coerceAtLeast(0))
            node.put("createdAtMillis", item.createdAtMillis.coerceAtLeast(0L))
            node.put("status", item.status.wireName)
        }
        return utf8(mapper.writeValueAsString(root)).also {
            require(it.size <= MAX_STORE_BYTES) { "INBOX_STORE_BUDGET" }
        }
    }

    fun decode(bytes: ByteArray): List<AgentInboxItem> {
        require(bytes.size in 1..MAX_STORE_BYTES) { "INBOX_STORE_BUDGET" }
        val json = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
        val root = mapper.readTree(json)
        require(root.isObject && root.path("schema").intValue() == 1) { "INVALID_INBOX_SCHEMA" }
        val arr = root.path("items")
        require(arr.isArray) { "INVALID_INBOX_ITEMS" }
        val out = ArrayList<AgentInboxItem>(minOf(arr.size(), MAX_ITEMS))
        for (node in arr) {
            if (out.size >= MAX_ITEMS) break
            if (!node.isObject) continue
            val id = node.path("id").asText()
            if (!ITEM_ID_REGEX.matches(id)) continue
            out += AgentInboxItem(
                id = id,
                kind = InboxItemKind.fromWireName(node.path("kind").asText()),
                title = node.path("title").asText("动态更新"),
                summary = node.path("summary").asText(""),
                conversationId = node.path("conversationId").takeIf { !it.isMissingNode && !it.isNull }?.asText()?.ifBlank { null },
                taskId = node.path("taskId").takeIf { !it.isMissingNode && !it.isNull }?.asText()?.ifBlank { null },
                artifactPath = node.path("artifactPath").takeIf { !it.isMissingNode && !it.isNull }?.asText()?.ifBlank { null },
                sourceCount = node.path("sourceCount").asInt(0).coerceAtLeast(0),
                createdAtMillis = node.path("createdAtMillis").asLong(0L).coerceAtLeast(0L),
                status = InboxItemStatus.fromWireName(node.path("status").asText()),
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
 * Encrypted persistent Agent Inbox storing briefings, web research digests,
 * file outputs, and alerts waiting for user review or action.
 */
internal class AgentInboxStore(
    context: Context,
    private val alias: String = ALIAS,
) : Closeable {
    private val file = AtomicFile(File(context.noBackupFilesDir, "agent_inbox.bin"))
    private var closed = false

    fun list(): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        loadLocked()
    }

    fun add(item: AgentInboxItem): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().toMutableList()
        // Deduplicate same conversation + kind so repeated updates stay clean
        if (!item.conversationId.isNullOrBlank()) {
            current.removeAll { it.conversationId == item.conversationId && it.kind == item.kind && it.taskId == item.taskId }
        }
        current.add(0, item)
        val trimmed = current.take(AgentInboxCodec.MAX_ITEMS)
        writeLocked(trimmed)
        trimmed
    }

    fun markStatus(id: String, status: InboxItemStatus): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx < 0) return current.toList()
        current[idx] = current[idx].copy(status = status)
        writeLocked(current)
        current.toList()
    }

    fun markConversationRead(conversationId: String): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().toMutableList()
        var mutated = false
        for (i in current.indices) {
            if (current[i].conversationId == conversationId && current[i].status == InboxItemStatus.UNREAD) {
                current[i] = current[i].copy(status = InboxItemStatus.READ)
                mutated = true
            }
        }
        if (mutated) writeLocked(current)
        current.toList()
    }

    fun markAllRead(): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().map {
            if (it.status == InboxItemStatus.UNREAD) it.copy(status = InboxItemStatus.READ) else it
        }
        writeLocked(current)
        current
    }

    fun delete(id: String): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().filterNot { it.id == id }
        writeLocked(current)
        current
    }

    fun clearDone(): List<AgentInboxItem> = synchronized(LOCK) {
        checkOpen()
        val current = loadLocked().filterNot { it.status == InboxItemStatus.DONE }
        writeLocked(current)
        current
    }

    private fun loadLocked(): List<AgentInboxItem> {
        return try {
            val plaintext = EncryptedSnapshotFile.read(file, alias, AAD, AgentInboxCodec.MAX_STORE_BYTES)
                ?: return emptyList()
            try {
                AgentInboxCodec.decode(plaintext)
            } finally {
                plaintext.fill(0)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeLocked(items: List<AgentInboxItem>) {
        val plaintext = AgentInboxCodec.encode(items)
        try {
            EncryptedSnapshotFile.write(file, alias, AAD, plaintext, AgentInboxCodec.MAX_STORE_BYTES)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun checkOpen() {
        check(!closed) { "AGENT_INBOX_STORE_CLOSED" }
    }

    override fun close() = synchronized(LOCK) { closed = true }

    companion object {
        private const val ALIAS = "pocketrun.agent_inbox.v1"
        private val AAD = "pocketrun.agent_inbox.v1".toByteArray(Charsets.UTF_8)
        private val LOCK = Any()
    }
}
