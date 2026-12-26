package com.bandwatch.signal.rf

import java.util.Locale

/** The company whose network the phone is on. Resellers such as Cricket or Visible map to the network they use. */
enum class NetworkOwner(val label: String, val key: String) {
    VERIZON("Verizon", "verizon"),
    ATT("AT&T", "att"),
    T_MOBILE("T-Mobile", "tmobile"),
    ECHOSTAR("EchoStar", "dish");

    companion object {
        private val VERIZON_PLMNS = setOf("310-004", "310-012") +
            (270..289).map { "311-$it" } + (480..489).map { "311-$it" }
        private val ATT_PLMNS = setOf(
            "310-410", "313-100", "310-150", "310-170", "310-280", "310-380",
            "310-560", "310-680", "310-980", "311-180"
        )
        private val T_MOBILE_PLMNS = setOf(
            "310-260", "310-120", "310-200", "310-210", "310-220", "310-230", "310-240", "310-250",
            "310-270", "310-310", "310-490", "310-660", "310-800", "311-490", "312-250"
        )

        /** [plmn] looks like "310-410". */
        fun forPlmn(plmn: String?): NetworkOwner? = when (plmn?.trim()) {
            in VERIZON_PLMNS -> VERIZON
            in ATT_PLMNS -> ATT
            in T_MOBILE_PLMNS -> T_MOBILE
            "313-340" -> ECHOSTAR
            else -> null
        }

        /** Country codes (MCC) of the US and its territories. */
        private val US_MCCS = (310..316).map { "$it" } + listOf("330", "332", "534", "535", "544")

        /** True for a known network outside the US. */
        fun isForeign(plmn: String?): Boolean =
            !plmn.isNullOrBlank() && plmn.trim().substringBefore('-') !in US_MCCS

        fun forName(name: String): NetworkOwner? {
            val lower = name.lowercase(Locale.US)
            fun has(vararg words: String) = words.any { it in lower }
            return when {
                has("verizon", "visible") -> VERIZON
                has("at&t", "att", "cricket", "firstnet") -> ATT
                has("t-mobile", "tmobile", "metro", "mint") -> T_MOBILE
                has("dish", "boost") -> ECHOSTAR
                else -> null
            }
        }

        /** The owner's name. Networks that aren't listed here, such as ones abroad, keep [name]. */
        fun displayName(plmn: String?, name: String): String =
            (if (plmn.isNullOrBlank()) forName(name) else forPlmn(plmn))?.label ?: name
    }
}
