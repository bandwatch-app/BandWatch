package com.bandwatch.signal.shizuku

/** Samsung's own radio screens. Only Samsung's apps may open them, so BandWatch opens them like Samsung Toolkit does. */
enum class SamsungMenu(val code: String) {
    /** Live band combo. Read-only. */
    NETWORK_INFO("0011"),

    /** Picks which bands the phone may use. The choice sticks until set back to Automatic. */
    BAND_SELECTION("2263");

    companion object {
        /** Samsung's service-mode activity, which reads the code from a "keyString" extra. */
        const val SERVICE_MODE_COMPONENT = "com.sec.android.RilServiceModeApp/.ServiceModeApp"
        const val KEY_STRING = "keyString"

        /** Null for a missing or unknown name. */
        fun named(name: String?): SamsungMenu? = entries.firstOrNull { it.name == name }
    }
}
