package com.bandwatch.signal.shizuku

import android.app.Application
import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SamsungMenuTest {

    @Test
    fun codesAreTheDialerCodes() {
        assertEquals("0011", SamsungMenu.NETWORK_INFO.code)
        assertEquals("2263", SamsungMenu.BAND_SELECTION.code)
    }

    @Test
    fun unknownNamesAreIgnored() {
        SamsungMenu.entries.forEach { assertEquals(it, SamsungMenu.named(it.name)) }
        assertNull(SamsungMenu.named(null))
        assertNull(SamsungMenu.named(""))
        assertNull(SamsungMenu.named("0011"))
    }

    @Test
    fun serviceModeComponentParses() {
        val component = ComponentName.unflattenFromString(SamsungMenu.SERVICE_MODE_COMPONENT)
        assertNotNull(component)
        assertEquals("com.sec.android.RilServiceModeApp", component!!.packageName)
    }
}
