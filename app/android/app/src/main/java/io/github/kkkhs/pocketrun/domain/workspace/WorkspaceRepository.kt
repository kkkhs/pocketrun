package io.github.kkkhs.pocketrun.domain.workspace

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.kkkhs.pocketrun.WorkspaceFileContentUi
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.taskhost.AndroidTaskCapabilities
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Narrow workspace storage contract for pure-JVM testing of [WorkspaceRepository]. */
internal interface WorkspaceStorage {
    fun listFileSummaries(): List<Pair<String, Long>>
    fun readFile(relativePath: String): WorkspaceFileContentUi
    fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi
    fun deleteFile(relativePath: String): Boolean
}

internal class AndroidWorkspaceStorage(
    private val adapter: AndroidTaskCapabilities,
) : WorkspaceStorage {
    override fun listFileSummaries(): List<Pair<String, Long>> =
        adapter.listWorkspaceFileSummaries()

    override fun readFile(relativePath: String): WorkspaceFileContentUi {
        val read = adapter.readWorkspaceFileDirect(relativePath)
        return WorkspaceFileContentUi(read.relativePath, read.content, read.bytes, read.sha256)
    }

    override fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi {
        val written = adapter.writeWorkspaceFileDirect(relativePath, content)
        val read = adapter.readWorkspaceFileDirect(written.relativePath)
        return WorkspaceFileContentUi(read.relativePath, read.content, read.bytes, read.sha256)
    }

    override fun deleteFile(relativePath: String): Boolean =
        adapter.deleteWorkspaceFileDirect(relativePath)
}

internal data class ImportedDocumentData(
    val displayName: String,
    val bytes: ByteArray,
)

/** Narrow reader abstracting Android [android.content.ContentResolver] document import. */
internal fun interface TextDocumentImporter {
    fun readDocument(uri: Uri, maxBytes: Int): ImportedDocumentData
}

internal class AndroidTextDocumentImporter(
    private val context: Context,
) : TextDocumentImporter {
    override fun readDocument(uri: Uri, maxBytes: Int): ImportedDocumentData {
        val rawName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法读取所选文档。")
        val rawBytes = stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalStateException("文本文档超过 12 KB 上限，请精简后再导入。")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        return ImportedDocumentData(rawName, rawBytes)
    }
}

/**
 * Domain repository managing app-private workspace files, CRUD operations, and text document import.
 */
internal class WorkspaceRepository(
    private val storage: WorkspaceStorage,
    private val documentImporter: TextDocumentImporter? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileItem>> = _workspaceFiles.asStateFlow()

    suspend fun refresh(): List<WorkspaceFileItem> = withContext(ioDispatcher) {
        mutex.withLock { refreshLocked() }
    }

    fun summaryForPrompt(limit: Int = 20): String = runCatching {
        storage.listFileSummaries().take(limit).joinToString(",") { it.first }
    }.getOrDefault("")

    suspend fun readFile(relativePath: String): WorkspaceFileContentUi = withContext(ioDispatcher) {
        mutex.withLock { storage.readFile(relativePath) }
    }

    suspend fun writeFile(relativePath: String, content: String): WorkspaceFileContentUi = withContext(ioDispatcher) {
        mutex.withLock {
            val result = storage.writeFile(relativePath, content)
            refreshLocked()
            result
        }
    }

    suspend fun deleteFile(relativePath: String) = withContext(ioDispatcher) {
        mutex.withLock {
            storage.deleteFile(relativePath)
            refreshLocked()
        }
    }

    suspend fun importTextDocument(uri: Uri): WorkspaceFileContentUi = withContext(ioDispatcher) {
        mutex.withLock {
            val importer = documentImporter ?: throw IllegalStateException("文档导入未配置。")
            val imported = importer.readDocument(uri, MAX_IMPORT_TEXT_BYTES)
            importTextBytesLocked(imported.displayName, imported.bytes)
        }
    }

    internal suspend fun importTextBytes(rawName: String, rawBytes: ByteArray): WorkspaceFileContentUi =
        withContext(ioDispatcher) {
            mutex.withLock { importTextBytesLocked(rawName, rawBytes) }
        }

    private fun importTextBytesLocked(rawName: String, rawBytes: ByteArray): WorkspaceFileContentUi {
        if (rawBytes.size > MAX_IMPORT_TEXT_BYTES) {
            throw IllegalStateException("文本文档超过 12 KB 上限，请精简后再导入。")
        }
        if (rawBytes.isEmpty()) throw IllegalStateException("所选文件内容为空。")
        if (rawBytes.any { it == 0.toByte() }) {
            throw IllegalStateException("暂仅支持纯文本文件（.md / .txt / .csv / .json）。")
        }
        val safeName = WorkspaceFileNameSanitizer.sanitize(rawName, fallbackPrefix = "import")
        val text = String(rawBytes, Charsets.UTF_8)
        val result = storage.writeFile(safeName, text)
        refreshLocked()
        return result
    }

    private fun refreshLocked(): List<WorkspaceFileItem> {
        val files = runCatching {
            storage.listFileSummaries().map { (path, size) -> WorkspaceFileItem(path, size) }
        }.getOrDefault(emptyList())
        _workspaceFiles.value = files
        return files
    }

    companion object {
        const val MAX_IMPORT_TEXT_BYTES = 12 * 1024
    }
}
