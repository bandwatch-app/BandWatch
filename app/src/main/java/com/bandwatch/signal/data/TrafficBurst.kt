package com.bandwatch.signal.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Megabytes downloaded so far and the average speed. */
data class TrafficProgress(val megabytes: Int, val mbps: Int) {
    companion object {
        fun of(bytes: Long, elapsedMs: Long) = TrafficProgress(
            megabytes = (bytes / 1_000_000.0).roundToInt(),
            mbps = if (elapsedMs <= 0) 0 else (bytes * 8 / 1000.0 / elapsedMs).roundToInt()
        )
    }
}

/**
 * Downloads over mobile data, even while on Wi-Fi. Networks often add mid-band 5G only once a phone
 * is moving enough data. Stops after [MAX_BYTES] or [MAX_MS], whichever comes first.
 */
class TrafficBurst(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val connections = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    @Volatile
    private var stopped = false

    private val _progress = MutableStateFlow<TrafficProgress?>(null)

    /** Null while nothing is downloading. */
    val progress: StateFlow<TrafficProgress?> = _progress.asStateFlow()

    fun stop() {
        stopped = true
        Thread { connections.forEach { it.disconnect() } }.start()
    }

    /** Returns a one-line result to show. */
    suspend fun run(): String {
        stopped = false
        _progress.value = TrafficProgress(0, 0)
        val mobile = CompletableDeferred<Network?>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mobile.complete(network)
            }

            override fun onUnavailable() {
                mobile.complete(null)
            }
        }
        return try {
            connectivity.requestNetwork(MOBILE_INTERNET, callback, NETWORK_WAIT_MS)
            val network = mobile.await()
            if (network == null) "No mobile data connection" else withContext(Dispatchers.IO) { download(network) }
        } catch (e: SecurityException) {
            "Mobile data isn't available to BandWatch"
        } finally {
            runCatching { connectivity.unregisterNetworkCallback(callback) }
            _progress.value = null
        }
    }

    private suspend fun download(network: Network): String = coroutineScope {
        val bytes = AtomicLong()
        val start = System.nanoTime()
        fun elapsedMs() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        val ticker = launch {
            while (true) {
                _progress.value = TrafficProgress.of(bytes.get(), elapsedMs())
                delay(250)
            }
        }
        val refused = HOSTS.map { host ->
            async {
                try {
                    read(network, host) { count -> bytes.addAndGet(count) < MAX_BYTES && elapsedMs() < MAX_MS && !stopped }
                } catch (_: IOException) {
                    false
                }
            }
        }.awaitAll().all { it }
        ticker.cancel()

        val total = TrafficProgress.of(bytes.get(), elapsedMs())
        when {
            bytes.get() > 0 -> "Downloaded ${total.megabytes} MB at ${total.mbps} Mbps"
            stopped -> "Stopped"
            refused -> "The test server is busy. Try again in a few minutes."
            else -> "Mobile data is connected, but nothing is getting through"
        }
    }

    /** Reads until [keepGoing] says no. Returns true if the server refused the download. */
    private fun read(network: Network, host: String, keepGoing: (Long) -> Boolean): Boolean {
        val connection = network.openConnection(URL("https://$host/__down?bytes=${MAX_BYTES / HOSTS.size}")) as HttpURLConnection
        connections += connection
        try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.useCaches = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return true
            val buffer = ByteArray(64 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0 || !keepGoing(count.toLong())) break
                }
            }
            return false
        } finally {
            connections -= connection
            connection.disconnect()
        }
    }

    companion object {
        const val MAX_MB = 100
        private const val MAX_BYTES = MAX_MB * 1_000_000L
        private const val MAX_MS = 10_000L
        private const val NETWORK_WAIT_MS = 6_000

        /** Cloudflare's public speed test. These hosts are for downloads that run side by side. */
        private val HOSTS = listOf("t0.speed.cloudflare.com", "t1.speed.cloudflare.com")

        val MOBILE_INTERNET: NetworkRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
    }
}
