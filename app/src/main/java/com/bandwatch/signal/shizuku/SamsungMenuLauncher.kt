package com.bandwatch.signal.shizuku

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Opens a Samsung service-mode screen the way Samsung's own toolkit does: point the system "assistant"
 * at the screen for a moment and trigger it, which is the one launch path Samsung leaves open. Needs
 * WRITE_SECURE_SETTINGS, which Shizuku grants. The user's assistant is saved first and always put back.
 */
object SamsungMenuLauncher {

    private const val PREFS_NAME = "bandwatch_settings"
    private const val ASSISTANT = "assistant"

    /** The user's assistant while a menu is being launched, so a crash can't lose it. Missing when they had none. */
    internal const val SAVED_ASSISTANT = "bandwatch_saved_assistant"

    /** How long the setting stays pointed at the menu. */
    private const val LAUNCH_MS = 600L

    private val serviceMode = ComponentName.unflattenFromString(SamsungMenu.SERVICE_MODE_COMPONENT)!!

    /** Held for a whole launch, so nothing else reads or changes the setting while it points at the menu. */
    private val launching = Mutex()

    fun canLaunch(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Returns null when the screen opened, or a short reason when it didn't. A tap during another launch is
     * ignored and also returns null, because a reason would open the dialer on top of the menu.
     */
    suspend fun open(
        context: Context,
        menu: SamsungMenu,
        launch: (Bundle) -> Unit = { launchAssist(context, it) }
    ): String? {
        if (!canLaunch(context)) return "WRITE_SECURE_SETTINGS not granted"
        if (!launching.tryLock()) return null
        return try {
            withContext(Dispatchers.Main) { pointAndLaunch(context, menu, launch) }
        } finally {
            launching.unlock()
        }
    }

    private suspend fun pointAndLaunch(context: Context, menu: SamsungMenu, launch: (Bundle) -> Unit): String? {
        // Without knowing what to put back, don't touch the setting.
        val previous = runCatching { usersAssistant(context) }.getOrElse { return it.toString().take(300) }
        return try {
            // Written to disk first, in case the app dies before the finally block runs.
            prefs(context).edit().putString(SAVED_ASSISTANT, previous).commit()
            Settings.Secure.putString(context.contentResolver, ASSISTANT, serviceMode.flattenToString())
            launch(Bundle().apply { putString(SamsungMenu.KEY_STRING, menu.code) })
            // Leave the setting pointed long enough for the launch, then put it back. The screen stays open.
            delay(LAUNCH_MS)
            null
        } catch (t: Throwable) {
            t.toString().take(300)
        } finally {
            restore(context, previous)
        }
    }

    /** On app start, undo a half-finished launch that left the assistant pointed at the service menu. */
    fun restoreLeftoverAssistant(context: Context) {
        // A launch from the notification may be running. It puts the setting back itself.
        if (!launching.tryLock()) return
        try {
            runCatching {
                if (canLaunch(context) && isServiceMode(currentAssistant(context))) {
                    restore(context, usersAssistant(context))
                }
            }
        } finally {
            launching.unlock()
        }
    }

    /**
     * The assistant to put back, never the service menu itself. If an interrupted launch left the setting on
     * the menu, this is the saved one, or null (Android's default) when none was saved.
     */
    private fun usersAssistant(context: Context): String? {
        val current = currentAssistant(context)
        if (!isServiceMode(current)) return current
        return prefs(context).getString(SAVED_ASSISTANT, null)?.takeUnless(::isServiceMode)
    }

    /** Keeps the saved copy when the setting couldn't be written, so the next app start can try again. */
    private fun restore(context: Context, assistant: String?) {
        val restored = runCatching { Settings.Secure.putString(context.contentResolver, ASSISTANT, assistant) }
        if (restored.getOrDefault(false)) prefs(context).edit().remove(SAVED_ASSISTANT).apply()
    }

    private fun currentAssistant(context: Context): String? =
        Settings.Secure.getString(context.contentResolver, ASSISTANT)

    /** Compares parsed names, because the setting can hold the short or the full form. */
    private fun isServiceMode(assistant: String?): Boolean =
        assistant != null && ComponentName.unflattenFromString(assistant) == serviceMode

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** launchAssist is a hidden API. HiddenApiBypass lifts the block. */
    private fun launchAssist(context: Context, bundle: Bundle) {
        val search = context.getSystemService(Context.SEARCH_SERVICE) as SearchManager
        HiddenApiBypass.invoke(SearchManager::class.java, search, "launchAssist", bundle)
    }
}
