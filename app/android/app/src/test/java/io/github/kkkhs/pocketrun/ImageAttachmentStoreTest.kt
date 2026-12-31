package io.github.kkkhs.pocketrun

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageAttachmentStoreTest {
    private lateinit var context: Context
    private lateinit var attachmentsDir: File
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        attachmentsDir = File(context.filesDir, "chat_attachments")
        attachmentsDir.deleteRecursively()
        tempDir = File(context.cacheDir, "img_store_test").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        attachmentsDir.deleteRecursively()
        tempDir.deleteRecursively()
    }

    @Test
    fun importFromBitmapDownscalesOversizedImageWithin1280pxAnd240KiBBudget() {
        val oversized = createComplexBitmap(width = 2560, height = 1440)
        try {
            val attachment = ImageAttachmentStore.importFromBitmap(context, oversized, maxEdge = 1280)
            assertTrue("Longest edge must be <= 1280, was ${attachment.width}x${attachment.height}", maxOf(attachment.width, attachment.height) <= 1280)
            assertTrue("Compressed bytes must be <= 240 KiB, was ${attachment.bytes}", attachment.bytes in 1..(240 * 1024))
            assertTrue("Base64 payload must not be empty", attachment.base64Data.isNotBlank())
            assertTrue("Saved JPEG file must exist", File(attachment.localPath).isFile)
        } finally {
            oversized.recycle()
        }
    }

    @Test
    fun importFromUriDownscalesLargePhotoAndRejectsEmptyOrCorruptInputs() {
        val sourceFile = File(tempDir, "large_source.png")
        val largeBitmap = createComplexBitmap(width = 2400, height = 1600)
        try {
            FileOutputStream(sourceFile).use { out ->
                assertTrue(largeBitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            largeBitmap.recycle()
        }

        val imported = ImageAttachmentStore.importFromUri(context, Uri.fromFile(sourceFile))
        assertTrue(maxOf(imported.width, imported.height) <= 1280)
        assertTrue(imported.bytes in 1..(240 * 1024))
        assertTrue(File(imported.localPath).exists())

        // Empty file rejected
        val emptyFile = File(tempDir, "empty.jpg").apply { writeBytes(ByteArray(0)) }
        try {
            ImageAttachmentStore.importFromUri(context, Uri.fromFile(emptyFile))
            fail("Expected empty image to be rejected")
        } catch (err: IllegalStateException) {
            assertTrue(err.message.orEmpty().contains("空"))
        }

        // Corrupt non-image payload rejected
        val corruptFile = File(tempDir, "corrupt.jpg").apply { writeText("not-a-valid-image-stream") }
        try {
            ImageAttachmentStore.importFromUri(context, Uri.fromFile(corruptFile))
            fail("Expected corrupt image payload to be rejected")
        } catch (err: IllegalArgumentException) {
            assertTrue(err.message.orEmpty().contains("有效图片"))
        }
    }

    @Test
    fun importingBeyondFortyAttachmentsPrunesOldestFiles() {
        attachmentsDir.mkdirs()
        val baseTime = 1_700_000_000_000L
        val seeded = (0 until 42).map { index ->
            File(attachmentsDir, "old_${index.toString().padStart(2, '0')}.jpg").apply {
                writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), index.toByte()))
                setLastModified(baseTime + index * 1_000L)
            }
        }

        val small = createComplexBitmap(width = 320, height = 240)
        val newest = try {
            ImageAttachmentStore.importFromBitmap(context, small, maxEdge = 1280)
        } finally {
            small.recycle()
        }

        val remaining = attachmentsDir.listFiles()?.filter { it.isFile }.orEmpty()
        assertEquals("Attachment directory must keep at most 40 files", 40, remaining.size)
        assertFalse("Oldest file 00 should be pruned", seeded[0].exists())
        assertFalse("Oldest file 01 should be pruned", seeded[1].exists())
        assertFalse("Oldest file 02 should be pruned", seeded[2].exists())
        assertTrue("Newer seeded files should remain", seeded[41].exists())
        assertTrue("Newly imported attachment should remain", File(newest.localPath).exists())
    }

    @Test
    fun loadFromLocalPathReadsValidImageAndRejectsMissingEmptyOrOversizedFiles() {
        val sample = createComplexBitmap(width = 400, height = 300)
        val saved = try {
            ImageAttachmentStore.importFromBitmap(context, sample, maxEdge = 1280)
        } finally {
            sample.recycle()
        }

        val reloaded = ImageAttachmentStore.loadFromLocalPath(saved.localPath)
        assertNotNull(reloaded)
        assertEquals(saved.bytes, reloaded!!.bytes)
        assertEquals(saved.width, reloaded.width)
        assertEquals(saved.height, reloaded.height)
        assertEquals(saved.base64Data, reloaded.base64Data)

        assertNull(ImageAttachmentStore.loadFromLocalPath(File(tempDir, "missing.jpg").absolutePath))

        val empty = File(tempDir, "zero.jpg").apply { writeBytes(ByteArray(0)) }
        assertNull(ImageAttachmentStore.loadFromLocalPath(empty.absolutePath))

        val oversized = File(tempDir, "oversized.jpg").apply { writeBytes(ByteArray(240 * 1024 + 1) { 1 }) }
        assertNull(
            "Files exceeding 240 KiB hard budget must be rejected",
            ImageAttachmentStore.loadFromLocalPath(oversized.absolutePath),
        )
    }

    private fun createComplexBitmap(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        for (band in 0 until 8) {
            paint.color = Color.rgb((band * 37) % 255, (band * 73) % 255, (band * 113) % 255)
            val top = (height * band) / 8f
            val bottom = (height * (band + 1)) / 8f
            canvas.drawRect(0f, top, width.toFloat(), bottom, paint)
        }
        return bmp
    }
}
