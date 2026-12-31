package io.github.kkkhs.pocketrun.domain.workspace

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pure sanitizer for user-created and imported workspace text document filenames. */
internal object WorkspaceFileNameSanitizer {
    fun sanitize(rawName: String, fallbackPrefix: String = "note"): String {
        val base = rawName.trim()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
            .replace(Regex("_+"), "_")
            .replace("..", "_")
            .trimStart('.', '_')
            .trimEnd('.')
        if (base.isEmpty()) {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            return "${fallbackPrefix}_$stamp.md"
        }
        val dotIdx = base.lastIndexOf('.')
        val (stemRaw, extRaw) = if (dotIdx in 1 until base.lastIndex) {
            base.substring(0, dotIdx) to base.substring(dotIdx)
        } else {
            base to ".md"
        }
        val ext = if (extRaw.toByteArray(Charsets.UTF_8).size <= 12) extRaw else ".md"
        val maxStemBytes = 80 - ext.toByteArray(Charsets.UTF_8).size
        val sb = StringBuilder()
        var usedBytes = 0
        for (ch in stemRaw) {
            val chBytes = ch.toString().toByteArray(Charsets.UTF_8).size
            if (usedBytes + chBytes > maxStemBytes) break
            sb.append(ch)
            usedBytes += chBytes
        }
        val stem = sb.toString().trimEnd('.', '_')
        return if (stem.isNotEmpty()) {
            "$stem$ext"
        } else {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            "${fallbackPrefix}_$stamp.md"
        }
    }
}
