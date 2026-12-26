package com.bandwatch.signal.shizuku

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Opens a Samsung service-mode screen the way Samsung's own toolkit does: point the system "assistant"
 * at the screen for a moment and trigger it, which is the one launch path Samsung leaves open. Needs
 * WRITE_SECURE_SETTINGS, which Shizuku grants. The user's assistant is saved first and always put back.
 */
object SamsungMenuLauncher {

    private const val ASSISTANT = "assistant"

    /** Set while a menu is being launched, so [restoreLeftoverAssistant] can recover from a crash mid-launch. */
    private const val SAVED_ASSISTANT = "bandwatch_saved_assistant"

    private val serviceModeComponent =
        ComponentName.unflattenFromString(SamsungMenu.SERVICE_MODE_COMPONENT)!!.flattenToString()

    fun canLaunch(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Returns null when the screen opened, or a short reason when it didn't. */
    suspend fun open(context: Context, menu: SamsungMenu): String? = withContext(Dispatchers.Main) {
        if (!canLaunch(context)) return@withContext "WRITE_SECURE_SETTINGS not granted"
        val resolver = context.contentResolver
        val previous = Settings.Secure.getString(resolver, ASSISTANT)
        val prefs = context.getSharedPreferences("bandwatch_settings", Context.MODE_PRIVATE)
        try {
            // Remember what to restore, in case the app dies before the finally block runs.
            prefs.edit().putString(SAVED_ASSISTANT, previous ?: "").apply()
            Settings.Secure.putString(resolver, ASSISTANT, serviceModeComponent)
            val bundle = Bundle().apply { putString(SamsungMenu.KEY_STRING, menu.code) }
            val search = context.getSystemService(Context.SEARCH_SERVICE) as SearchManager
            // launchAssist is a hidden API; HiddenApiBypass lifts the block.
            HiddenApiBypass.invoke(SearchManager::class.java, search, "launchAssist", bundle)
            // Leave the setting pointed long enough for the launch, then put it back. The screen stays open.
            delay(600)
            null
        } catch (t: Throwable) {
            t.toString().take(300)
        } finally {
            runCatching { Settings.Secure.putString(resolver, ASSISTANT, previous) }
            prefs.edit().remove(SAVED_ASSISTANT).apply()
        }
    }

    /** On app start, undo a half-finished launch that left the assistant pointed at the service menu. */
    fun restoreLeftoverAssistant(context: Context) {
        runCatching {
            if (!canLaunch(context)) return
            val resolver = context.contentResolver
            val current = Settings.Secure.getString(resolver, ASSISTANT) ?: return
            if (current != serviceModeComponent) return
            val prefs = context.getSharedPreferences("bandwatch_settings", Context.MODE_PRIVATE)
            val saved = prefs.getString(SAVED_ASSISTANT, null) ?: return
            Settings.Secure.putString(resolver, ASSISTANT, saved.ifEmpty { null })
            prefs.edit().remove(SAVED_ASSISTANT).apply()
        }
    }
}
