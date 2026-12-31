package io.github.kkkhs.pocketrun

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import io.github.kkkhs.pocketrun.taskhost.ChatImageAttachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Pure-Android photo/screenshot attachment helper.
 * Downscales arbitrary phone photos / screenshots to <= 1280px longest edge and <= 200 KiB JPEG
 * for fast multimodal upload while preserving sharp text readability on receipts, menus, and UI captures.
 */
internal object ImageAttachmentStore {
    private const val MAX_EDGE_PX = 1280
    private const val TARGET_BYTES = 180 * 1024
    private const val HARD_MAX_BYTES = 240 * 1024
    private const val MAX_STORED_FILES = 40

    fun createCameraCaptureFileAndUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        // Clean stale temp captures older than 2 hours
        val cutoff = System.currentTimeMillis() - 2 * 3_600_000L
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        val file = File(dir, "cap_${UUID.randomUUID().toString().replace("-", "").take(12)}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    private const val MAX_IMPORT_BYTES = 25 * 1024 * 1024L

    fun importFromUri(context: Context, uri: Uri): ChatImageAttachment {
        val resolver = context.contentResolver
        val tmpDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val tmpFile = File(tmpDir, "imp_${UUID.randomUUID().toString().replace("-", "").take(12)}.tmp")
        try {
            val stream = resolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取所选图片。")
            stream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_IMPORT_BYTES) {
                            throw IllegalStateException("图片体积过大（超过 25 MB）。")
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
            if (!tmpFile.exists() || tmpFile.length() <= 0L) {
                throw IllegalStateException("所选图片内容为空。")
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmpFile.absolutePath, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            require(rawW > 0 && rawH > 0) { "所选文件不是有效图片。" }

            var sample = 1
            while (maxOf(rawW / sample, rawH / sample) > MAX_EDGE_PX * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(tmpFile.absolutePath, decodeOpts)
                ?: throw IllegalStateException("图片解码失败。")

            val oriented = applyExifOrientation(tmpFile, decoded)
            val scaled = scaleDownIfNeeded(oriented, MAX_EDGE_PX)
            if (oriented !== decoded) decoded.recycle()
            if (scaled !== oriented) oriented.recycle()

            val jpegBytes = try {
                compressWithinBudget(scaled)
            } finally {
                scaled.recycle()
            }

            val dir = File(context.filesDir, "chat_attachments").apply { mkdirs() }
            val outFile = File(dir, "img_${UUID.randomUUID().toString().replace("-", "").take(16)}.jpg")
            FileOutputStream(outFile).use { it.write(jpegBytes) }
            pruneOldAttachments(dir)

            val finalBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, finalBounds)
            return ChatImageAttachment(
                localPath = outFile.canonicalPath,
                width = finalBounds.outWidth.coerceAtLeast(1),
                height = finalBounds.outHeight.coerceAtLeast(1),
                bytes = jpegBytes.size,
                base64Data = Base64.encodeToString(jpegBytes, Base64.NO_WRAP),
            )
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    fun importFromBitmap(context: Context, source: Bitmap, maxEdge: Int = 1080): ChatImageAttachment {
        val scaled = scaleDownIfNeeded(source, maxEdge)
        val jpegBytes = try {
            compressWithinBudget(scaled)
        } finally {
            if (scaled !== source) scaled.recycle()
        }
        val dir = File(context.filesDir, "chat_attachments").apply { mkdirs() }
        val outFile = File(dir, "scr_${UUID.randomUUID().toString().replace("-", "").take(16)}.jpg")
        FileOutputStream(outFile).use { it.write(jpegBytes) }
        pruneOldAttachments(dir)
        val finalBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, finalBounds)
        return ChatImageAttachment(
            localPath = outFile.canonicalPath,
            width = finalBounds.outWidth.coerceAtLeast(1),
            height = finalBounds.outHeight.coerceAtLeast(1),
            bytes = jpegBytes.size,
            base64Data = Base64.encodeToString(jpegBytes, Base64.NO_WRAP),
        )
    }

    fun loadFromLocalPath(localPath: String): ChatImageAttachment? = runCatching {
        val file = File(localPath)
        if (!file.exists() || !file.isFile || file.length() !in 1..HARD_MAX_BYTES) return null
        val bytes = file.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        ChatImageAttachment(
            localPath = file.canonicalPath,
            width = bounds.outWidth.coerceAtLeast(1),
            height = bounds.outHeight.coerceAtLeast(1),
            bytes = bytes.size,
            base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP),
        )
    }.getOrNull()

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun compressWithinBudget(bitmap: Bitmap): ByteArray {
        val qualities = intArrayOf(82, 70, 58, 46)
        var best = ByteArray(0)
        for (q in qualities) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, q, out)
            best = out.toByteArray()
            if (best.size <= TARGET_BYTES) return best
        }
        if (best.size <= HARD_MAX_BYTES) return best
        // Last resort: scale down to 800px so even ultra-detailed images fit cleanly
        val smaller = scaleDownIfNeeded(bitmap, 800)
        return try {
            val out = ByteArrayOutputStream()
            smaller.compress(Bitmap.CompressFormat.JPEG, 65, out)
            out.toByteArray()
        } finally {
            if (smaller !== bitmap) smaller.recycle()
        }
    }

    private fun pruneOldAttachments(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return
        if (files.size <= MAX_STORED_FILES) return
        files.drop(MAX_STORED_FILES).forEach { runCatching { it.delete() } }
    }
}
