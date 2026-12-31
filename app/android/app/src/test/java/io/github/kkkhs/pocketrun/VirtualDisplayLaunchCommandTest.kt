package io.github.kkkhs.pocketrun

import android.content.Context
import android.hardware.display.VirtualDisplay
import android.hardware.display.VirtualDisplayConfig
import android.media.projection.MediaProjection
import android.os.Handler
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class VirtualDisplayLaunchCommandTest {
    @Suppress("unused")
    private class Api34Global {
        fun createVirtualDisplay(
            context: Context,
            projection: MediaProjection?,
            config: VirtualDisplayConfig,
            callback: VirtualDisplay.Callback?,
            executor: Executor?,
        ): VirtualDisplay? = null
    }

    @Suppress("unused")
    private class Api33Global {
        fun createVirtualDisplay(
            context: Context,
            projection: MediaProjection?,
            config: VirtualDisplayConfig,
            callback: VirtualDisplay.Callback?,
            executor: Executor?,
            windowContext: Context?,
        ): VirtualDisplay? = null
    }

    @Suppress("unused")
    private class LegacyGlobal {
        fun createVirtualDisplay(
            context: Context,
            projection: MediaProjection?,
            name: String,
            width: Int,
            height: Int,
            densityDpi: Int,
            surface: Surface?,
            flags: Int,
            callback: VirtualDisplay.Callback?,
            handler: Handler?,
            uniqueId: String?,
        ): VirtualDisplay? = null
    }

    @Test fun buildsOnlyTheFixedDemoActivityCommand() {
        assertEquals(
            listOf(
                "/system/bin/am",
                "start",
                "-W",
                "--display",
                "7",
                "-n",
                "io.github.kkkhs.pocketrun/.DisplayDemoActivity",
            ),
            VirtualDisplaySession.buildDemoLaunchArguments("io.github.kkkhs.pocketrun", 7),
        )
    }

    @Test fun rejectsInvalidPackageAndDefaultDisplay() {
        assertThrows(IllegalArgumentException::class.java) {
            VirtualDisplaySession.buildDemoLaunchArguments("bad;package", 7)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VirtualDisplaySession.buildDemoLaunchArguments("io.github.kkkhs.pocketrun", 0)
        }
    }

    @Test fun selectsCreateVirtualDisplayAcrossAndroidVersions() {
        val (_, api34) = VirtualDisplaySession.selectCreateVirtualDisplayMethod(Api34Global::class.java.methods)
        assertEquals(VirtualDisplaySession.CreateOverload.CONFIG_5, api34)

        val (_, api33) = VirtualDisplaySession.selectCreateVirtualDisplayMethod(Api33Global::class.java.methods)
        assertEquals(VirtualDisplaySession.CreateOverload.CONFIG_6, api33)

        val (_, legacy) = VirtualDisplaySession.selectCreateVirtualDisplayMethod(LegacyGlobal::class.java.methods)
        assertEquals(VirtualDisplaySession.CreateOverload.LEGACY_11, legacy)

        assertThrows(NoSuchMethodException::class.java) {
            VirtualDisplaySession.selectCreateVirtualDisplayMethod(Any::class.java.methods)
        }
    }

    @Test fun everyFlagMaskPreservesOwnContentOnlyAndIncludesPreApi34Fallback() {
        val ownContentOnly = 0x08
        assertTrue(VirtualDisplaySession.FLAG_MASKS.all { (it and ownContentOnly) == ownContentOnly })
        assertTrue(VirtualDisplaySession.FLAG_MASKS.any { (it and 0x1c000) == 0 })
    }
}
