package com.bandwatch.signal.shizuku

import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor

/** Reads only QoS commands on an explicitly chosen, dedicated modem port. */
internal object ModemAtPort {
    private val portPattern = Regex("/dev/(?:tty(?:USB|ACM)[0-9]+|wwan[0-9]+at[0-9]+)")
    private const val TIMEOUT_MS = 2_000L
    private const val MAX_REPLY_BYTES = 8_192

    @Synchronized
    fun readQos(path: String): String {
        if (Process.myUid() != Process.ROOT_UID) return "Error: Start Shizuku with root to read the modem port."
        if (!portPattern.matches(path)) return "Error: Enter a dedicated modem AT device path."
        return runCatching {
            val fd = Os.open(
                path, OsConstants.O_RDWR or OsConstants.O_NONBLOCK or OsConstants.O_NOCTTY or
                    OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC, 0
            )
            try {
                check(OsConstants.S_ISCHR(Os.fstat(fd).st_mode))
                // A dedicated command port should have no unread data when we open it.
                check(!ready(fd, OsConstants.POLLIN, 0))
                val eps = query(fd, ModemQosReading.EPS_COMMAND)
                val nr = runCatching { query(fd, ModemQosReading.NR_COMMAND) }.getOrElse {
                    if (eps.isEmpty()) throw it
                    emptyList()
                }
                (eps + nr).joinToString("\n")
            } finally {
                Os.close(fd)
            }
        }.getOrElse { "Error: The modem port was busy, inaccessible, or did not answer." }
    }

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
            // Only consume complete lines. Keep unsolicited modem messages in this process.
            val end = maxOf(reply.lastIndexOf('\r'), reply.lastIndexOf('\n'))
            if (end < 0) continue
            val lines = reply.substring(0, end).lineSequence().map(String::trim).toList()
            if (lines.any { it == "ERROR" || it.startsWith("+CME ERROR:") }) return emptyList()
            if ("OK" in lines) return lines.filter { it.startsWith("$command:") }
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
