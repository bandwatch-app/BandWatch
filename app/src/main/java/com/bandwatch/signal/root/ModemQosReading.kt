package com.bandwatch.signal.root

import com.bandwatch.signal.model.ModemQosContext

internal data class ModemQosReading(
    val contexts: List<ModemQosContext> = emptyList()
) {
    companion object {
        const val EPS_COMMAND = "+CGEQOSRDP"
        const val NR_COMMAND = "+C5GQOSRDP"

        fun parseReply(reply: String): ModemQosReading {
            return ModemQosReading(reply.lineSequence().mapNotNull(::parseContext).distinct().toList())
        }

        // 3GPP TS 27.007 §§ 10.1.27 and 10.1.50. Empty GBR/MBR fields preserve the AMBR positions.
        private fun parseContext(line: String): ModemQosContext? {
            val is5qi = when (line.substringBefore(':')) {
                EPS_COMMAND -> false
                NR_COMMAND -> true
                else -> return null
            }
            val fields = line.substringAfter(':').split(',').map(String::trim)
            val contextId = fields.getOrNull(0)?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val qosClass = fields.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..254 } ?: return null
            return ModemQosContext(
                contextId = contextId,
                is5qi = is5qi,
                qosClass = qosClass,
                downlinkAmbrKbps = fields.getOrNull(6)?.toLongOrNull()?.takeIf { it >= 0 },
                uplinkAmbrKbps = fields.getOrNull(7)?.toLongOrNull()?.takeIf { it >= 0 }
            )
        }
    }
}
