package com.bandwatch.signal.radio

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Process
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi

/** Supplies the actual process identity to telephony in a shell or root helper. */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
internal class PrivilegedTelephony(base: Context) {
    private val context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        AttributedContext(base)
    } else {
        PrivilegedContext(base)
    }
    // Looked up on first use, so a phone without it reports an error instead of losing the whole helper.
    private val constructor by lazy {
        TelephonyManager::class.java
            .getDeclaredConstructor(Context::class.java, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val initializer = Class.forName("android.telephony.TelephonyFrameworkInitializer")
                val manager = Class.forName("android.os.TelephonyServiceManager")
                initializer.getMethod("setTelephonyServiceManager", manager)
                    .invoke(null, manager.getDeclaredConstructor().newInstance())
            }
        }
    }

    fun forSubscription(subId: Int): TelephonyManager = constructor.newInstance(context, subId)

    private open class PrivilegedContext(base: Context) : ContextWrapper(base) {
        private val processPackage = if (Process.myUid() == Process.ROOT_UID) "root" else "com.android.shell"

        override fun getPackageName() = processPackage
        override fun getOpPackageName() = processPackage
        override fun getApplicationContext(): Context = this
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class AttributedContext(base: Context) : PrivilegedContext(base) {
        override fun getAttributionTag(): String? = null
        override fun getAttributionSource(): AttributionSource =
            AttributionSource.Builder(Process.myUid()).setPackageName(packageName).build()
    }
}
