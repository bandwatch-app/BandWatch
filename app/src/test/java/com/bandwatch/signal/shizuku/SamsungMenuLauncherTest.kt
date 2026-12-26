package com.bandwatch.signal.shizuku

import android.Manifest
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SamsungMenuLauncherTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val prefs = app.getSharedPreferences("bandwatch_settings", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.Main)
    private val launched = mutableListOf<String?>()

    private var assistant: String?
        get() = Settings.Secure.getString(app.contentResolver, "assistant")
        set(value) {
            Settings.Secure.putString(app.contentResolver, "assistant", value)
        }

    private val saved: String?
        get() = prefs.getString(SamsungMenuLauncher.SAVED_ASSISTANT, null)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assistant = USERS
    }

    @After
    fun tearDown() {
        // Lets a launch that a failed test left running give up its lock.
        scope.cancel()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun launchPointsAtTheMenuThenPutsTheAssistantBack() {
        val result = open(SamsungMenu.NETWORK_INFO)
        idle(100)
        assertEquals(listOf<String?>("0011"), launched)
        assertEquals(MENU, assistant)
        assertEquals(USERS, saved)
        idle(600)
        assertNull(result.getCompleted())
        assertEquals(USERS, assistant)
        assertFalse(prefs.contains(SamsungMenuLauncher.SAVED_ASSISTANT))
    }

    @Test
    fun secondTapDuringALaunchIsIgnored() {
        val first = open(SamsungMenu.NETWORK_INFO)
        idle(300)
        val second = open(SamsungMenu.BAND_SELECTION)
        idle(100)
        assertTrue(second.isCompleted)
        assertNull(second.getCompleted())
        assertFalse(first.isCompleted)
        assertEquals(listOf<String?>("0011"), launched)
        assertEquals(USERS, saved)
        idle(600)
        assertNull(first.getCompleted())
        assertEquals(USERS, assistant)

        open(SamsungMenu.BAND_SELECTION)
        idle(700)
        assertEquals(listOf<String?>("0011", "2263"), launched)
        assertEquals(USERS, assistant)
    }

    @Test
    fun simultaneousTapsLaunchOnce() {
        val taps = List(5) { open(SamsungMenu.NETWORK_INFO) }
        idle(700)
        assertTrue(taps.all { it.isCompleted && it.getCompleted() == null })
        assertEquals(1, launched.size)
        assertEquals(USERS, assistant)
    }

    @Test
    fun launchAfterAnInterruptedOneKeepsTheSavedAssistant() {
        for (leftover in listOf(MENU, SamsungMenu.SERVICE_MODE_COMPONENT)) {
            assistant = leftover
            save(USERS)
            open(SamsungMenu.NETWORK_INFO)
            idle(100)
            assertEquals(USERS, saved)
            idle(600)
            assertEquals(USERS, assistant)
        }
    }

    @Test
    fun theMenuIsNeverSavedAsTheAssistant() {
        for (badSave in listOf(null, MENU, SamsungMenu.SERVICE_MODE_COMPONENT)) {
            assistant = MENU
            save(badSave)
            open(SamsungMenu.NETWORK_INFO)
            idle(100)
            assertNull(saved)
            idle(600)
            assertNull(assistant)
        }
    }

    @Test
    fun failedLaunchPutsTheAssistantBackAndFreesTheNextTap() {
        val failed = scope.async {
            SamsungMenuLauncher.open(app, SamsungMenu.NETWORK_INFO) { error("blocked") }
        }
        idle(0)
        assertTrue(failed.getCompleted()!!.contains("blocked"))
        assertEquals(USERS, assistant)
        assertNull(saved)

        open(SamsungMenu.NETWORK_INFO)
        idle(700)
        assertEquals(1, launched.size)
    }

    @Test
    fun cancelledLaunchPutsTheAssistantBack() {
        val launch = open(SamsungMenu.NETWORK_INFO)
        idle(100)
        launch.cancel()
        idle(0)
        assertEquals(USERS, assistant)
        assertNull(saved)
    }

    @Test
    fun appStartRestoresALeftoverAssistant() {
        assistant = MENU
        save(USERS)
        SamsungMenuLauncher.restoreLeftoverAssistant(app)
        assertEquals(USERS, assistant)
        assertNull(saved)

        assistant = MENU
        save(MENU)
        SamsungMenuLauncher.restoreLeftoverAssistant(app)
        assertNull(assistant)
    }

    @Test
    fun appStartLeavesARunningLaunchAlone() {
        open(SamsungMenu.NETWORK_INFO)
        idle(100)
        SamsungMenuLauncher.restoreLeftoverAssistant(app)
        assertEquals(MENU, assistant)
        assertEquals(USERS, saved)
        idle(600)
        assertEquals(USERS, assistant)
    }

    @Test
    fun appStartLeavesTheUsersAssistantAlone() {
        SamsungMenuLauncher.restoreLeftoverAssistant(app)
        assertEquals(USERS, assistant)
    }

    private fun open(menu: SamsungMenu): Deferred<String?> = scope.async {
        SamsungMenuLauncher.open(app, menu) { bundle: Bundle ->
            launched += bundle.getString(SamsungMenu.KEY_STRING)
        }
    }

    private fun save(value: String?) {
        prefs.edit().putString(SamsungMenuLauncher.SAVED_ASSISTANT, value).commit()
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private companion object {
        const val USERS = "com.example.assistant/com.example.assistant.Assistant"
        const val MENU = "com.sec.android.RilServiceModeApp/com.sec.android.RilServiceModeApp.ServiceModeApp"
    }
}
