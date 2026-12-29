package com.bandwatch.signal.root

import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.bandwatch.signal.model.RadioDetails
import java.io.File
import java.io.FileDescriptor

/** Only Linux WWAN ports identified by the kernel as AT interfaces are probed. */
internal object ModemAtPort {
    private val portName = Regex("wwan[0-9]+at[0-9]+")
    private val subscriberId = Regex("[0-9]{14,15}")
    private const val TIMEOUT_MS = 800L
    private const val MAX_REPLY_BYTES = 8_192
    private const val MAX_PORTS = 8
    private const val DISCOVERY_BUDGET_MS = 8_000L

    fun read(subscribers: Map<Int, String>): Map<Int, RadioDetails> {
        if (subscribers.isEmpty() || Process.myUid() != Process.ROOT_UID) return emptyMap()
        val ports = File("/sys/class/wwan").listFiles().orEmpty()
            .filter { portName.matches(it.name) && runCatching { File(it, "type").readText().trim() == "AT" }.getOrDefault(false) }
            .map { "/dev/${it.name}" }
            .sorted()
            .take(MAX_PORTS)
        if (ports.isEmpty()) return emptyMap()
        val busy = openModemPorts(ports.toSet())
        val readings = mutableMapOf<Int, RadioDetails>()
        val deadline = SystemClock.elapsedRealtime() + DISCOVERY_BUDGET_MS
        for (path in ports) {
            if (SystemClock.elapsedRealtime() >= deadline) break
            if (path in busy) continue
            val (subId, details) = runCatching { readPort(path, subscribers) }.getOrNull() ?: continue
            val previous = readings[subId]
            readings[subId] = if (previous == null) details else previous.copy(
                channels = previous.channels.ifEmpty { details.channels },
                modemQos = (previous.modemQos + details.modemQos)
                    .sortedByDescending { it.downlinkAmbrKbps != null || it.uplinkAmbrKbps != null }
                    .distinctBy { it.is5qi to it.contextId }
            )
        }
        return readings
    }

    private fun openModemPorts(ports: Set<String>): Set<String> {
        val open = mutableSetOf<String>()
        for (process in File("/proc").listFiles().orEmpty()) {
            if (process.name.toIntOrNull() == null) continue
            for (descriptor in File(process, "fd").listFiles().orEmpty()) {
                val target = runCatching { Os.readlink(descriptor.path) }.getOrNull()
                if (target != null && target in ports) open.add(target)
            }
            if (open.size == ports.size) break
        }
        return open
    }

    private fun readPort(
        path: String,
        subscribers: Map<Int, String>
    ): Pair<Int, RadioDetails>? {
        val fd = Os.open(
            path, OsConstants.O_RDWR or OsConstants.O_NONBLOCK or OsConstants.O_NOCTTY or
                OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC, 0
        )
        try {
            if (!OsConstants.S_ISCHR(Os.fstat(fd).st_mode) || ready(fd, OsConstants.POLLIN, 0)) return null
            val identity = identify(fd) ?: return null
            val subId = matchSubscription(subscribers, identity) ?: return null

            val eps = query(fd, ModemQosReading.EPS_COMMAND).filter { it.startsWith("+CGEQOSRDP:") }
            val nr = query(fd, ModemQosReading.NR_COMMAND).filter { it.startsWith("+C5GQOSRDP:") }
            val serving = ModemBandReading.parse(query(fd, ModemBandReading.COMMAND))
            if (identify(fd) != identity) return null
            val contexts = ModemQosReading.parseReply((eps + nr).joinToString("\n")).contexts
            if (serving.isEmpty() && contexts.isEmpty()) return null
            return subId to RadioDetails(channels = serving, modemQos = contexts)
        } finally {
            Os.close(fd)
        }
    }

    private fun identify(fd: FileDescriptor): String? =
        query(fd, "+CIMI").singleOrNull(subscriberId::matches)

    internal fun matchSubscription(subscribers: Map<Int, String>, identity: String): Int? =
        subscribers.entries.singleOrNull { it.value == identity }?.key

    private fun query(fd: FileDescriptor, command: String): List<String> {
        val request = "AT$command\r".toByteArray(Charsets.US_ASCII)
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
        check(ready(fd, OsConstants.POLLOUT, TIMEOUT_MS.toInt()))
        check(Os.write(fd, request, 0, request.size) == request.size)
        val buffer = ByteArray(512)
        val reply = StringBuilder()
        while (reply.length < MAX_REPLY_BYTES) {
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0).toInt()
            check(remaining > 0 && ready(fd, OsConstants.POLLIN, remaining))
            val count = Os.read(fd, buffer, 0, buffer.size)
            check(count > 0)
            reply.append(String(buffer, 0, count, Charsets.US_ASCII))
            val end = maxOf(reply.lastIndexOf('\r'), reply.lastIndexOf('\n'))
            if (end < 0) continue
            val lines = reply.substring(0, end).lineSequence().map(String::trim).toList()
            if (lines.any { it == "ERROR" || it.startsWith("+CME ERROR:") || it.startsWith("+CMS ERROR:") }) {
                return emptyList()
            }
            if ("OK" in lines) return lines.filter { it.isNotEmpty() && it != "OK" && it != "AT$command" }
        }
        error("Modem reply exceeded the read limit")
    }

    private fun ready(fd: FileDescriptor, event: Int, timeoutMs: Int): Boolean {
        val poll = StructPollfd().apply {
            this.fd = fd
            events = event.toShort()
        }
        return Os.poll(arrayOf(poll), timeoutMs) > 0 && poll.revents.toInt() and event != 0
    }
}
