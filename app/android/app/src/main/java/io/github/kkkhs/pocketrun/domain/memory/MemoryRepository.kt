package io.github.kkkhs.pocketrun.domain.memory

import io.github.kkkhs.pocketrun.taskhost.MemoryCodec
import io.github.kkkhs.pocketrun.taskhost.MemorySelection
import io.github.kkkhs.pocketrun.taskhost.MemorySnapshot
import io.github.kkkhs.pocketrun.taskhost.MemoryStore
import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Narrow encrypted memory storage contract for pure-JVM testing of [MemoryRepository]. */
internal interface MemoryStorage : Closeable {
    fun snapshot(): MemorySnapshot
    fun save(expectedRevision: String, id: String, text: String, beforeCommit: () -> Unit): MemorySnapshot
    fun delete(expectedRevision: String, id: String, beforeCommit: () -> Unit): MemorySnapshot
    fun clear(expectedRevision: String, beforeCommit: () -> Unit): MemorySnapshot
}

internal class AndroidMemoryStorage(
    private val store: MemoryStore,
) : MemoryStorage {
    override fun snapshot(): MemorySnapshot = store.snapshot()
    override fun save(
        expectedRevision: String,
        id: String,
        text: String,
        beforeCommit: () -> Unit,
    ): MemorySnapshot = store.save(expectedRevision, id, text, beforeCommit)

    override fun delete(
        expectedRevision: String,
        id: String,
        beforeCommit: () -> Unit,
    ): MemorySnapshot = store.delete(expectedRevision, id, beforeCommit)

    override fun clear(expectedRevision: String, beforeCommit: () -> Unit): MemorySnapshot =
        store.clear(expectedRevision, beforeCommit)

    override fun close() = store.close()
}

/**
 * Domain repository managing user memory snapshots, CRUD edits, prompt memory selection,
 * and agent-initiated `memory.remember` persistence.
 */
internal class MemoryRepository(
    private val storage: MemoryStorage,
    private val onBeforeMemoryMutation: () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    private val mutex = Mutex()

    private val _memory = MutableStateFlow(MemorySnapshot(revision = "0", notes = emptyList()))
    val memory: StateFlow<MemorySnapshot> = _memory.asStateFlow()

    suspend fun refresh(): MemorySnapshot = withContext(ioDispatcher) {
        mutex.withLock {
            runCatching { storage.snapshot() }
                .getOrDefault(MemorySnapshot("0", emptyList()))
                .also { _memory.value = it }
        }
    }

    fun selectForPrompt(includeMemory: Boolean): MemorySelection? {
        if (!includeMemory) return null
        val snap = storage.snapshot()
        return if (snap.notes.isNotEmpty()) {
            MemoryCodec.select(snap, snap.notes.takeLast(MemoryCodec.MAX_SELECTED).map { it.id })
        } else {
            null
        }
    }

    suspend fun saveNote(noteId: String, text: String): MemorySnapshot = withContext(ioDispatcher) {
        mutex.withLock {
            val current = storage.snapshot()
            storage.save(current.revision, noteId, text, beforeCommit = onBeforeMemoryMutation)
                .also { _memory.value = it }
        }
    }

    suspend fun deleteNote(noteId: String): MemorySnapshot = withContext(ioDispatcher) {
        mutex.withLock {
            val current = storage.snapshot()
            storage.delete(current.revision, noteId, beforeCommit = onBeforeMemoryMutation)
                .also { _memory.value = it }
        }
    }

    suspend fun clear(): MemorySnapshot = withContext(ioDispatcher) {
        mutex.withLock {
            val current = storage.snapshot()
            storage.clear(current.revision, beforeCommit = onBeforeMemoryMutation)
                .also { _memory.value = it }
        }
    }

    /** Called synchronously by `memory.remember` tool execution inside TaskHost. */
    fun rememberFromAgent(rawNote: String): Pair<String, Int> {
        val clean = rawNote.trim().replace('\r', ' ')
        val snap = storage.snapshot()
        if (snap.notes.any { it.text.equals(clean, ignoreCase = true) }) {
            return "already_saved" to snap.notes.size
        }
        val targetId = if (snap.notes.size >= MemoryCodec.MAX_NOTES) snap.notes.first().id else ""
        val updated = storage.save(snap.revision, targetId, clean, beforeCommit = {})
        _memory.value = updated
        return (if (targetId.isEmpty()) "saved" else "updated_oldest") to updated.notes.size
    }

    override fun close() {
        storage.close()
    }
}
