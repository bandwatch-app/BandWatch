package com.bandwatch.signal.shizuku

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.bandwatch.signal.radio.PreciseRadioMonitor
import kotlin.system.exitProcess

/** Shizuku's optional shell connection to Android's radio callbacks and Samsung menus. */
@Keep
@RequiresApi(Build.VERSION_CODES.S)
class ShizukuRadioService(context: Context) : IShizukuRadioService.Stub() {
    private val monitor = PreciseRadioMonitor(context)

    override fun readSubscriptions(subIds: IntArray): Array<String> =
        monitor.readSubscriptions(subIds).map { it.toJson() }.toTypedArray()

    override fun grantPermission(packageName: String, permission: String): String? {
        if (permission != Manifest.permission.WRITE_SECURE_SETTINGS) return "Not allowed to grant $permission"
        val (exitCode, output) = run(listOf("pm", "grant", packageName, permission))
        if (exitCode == 0 && !output.contains("Error") && !output.contains("Exception")) return null
        return output.trim().take(MAX_ERROR_LENGTH).ifEmpty { "pm grant exited $exitCode" }
    }

    private fun run(command: List<String>): Pair<Int, String> = runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor() to output
    }.getOrElse { -1 to it.toString() }

    override fun destroy() {
        monitor.close()
        exitProcess(0)
    }

    companion object {
        private const val MAX_ERROR_LENGTH = 300
    }
}
