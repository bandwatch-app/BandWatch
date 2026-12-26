package com.bandwatch.signal.util

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.widget.Toast
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.shizuku.SamsungMenu
import java.util.Locale

data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val provider: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val coordinatesText: String
        get() = TowerLookupHelper.formatCoordinates(latitude, longitude)

    val googleMapsUrl: String
        get() = TowerLookupHelper.buildGoogleMapsUrl(latitude, longitude)
}

object TowerLookupHelper {

    fun formatCoordinates(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "%.6f, %.6f", latitude, longitude)

    fun buildGoogleMapsUrl(latitude: Double, longitude: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", latitude, longitude)

    @SuppressLint("MissingPermission")
    fun getBestLastKnownGeoFix(context: Context): GeoFix? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        return best?.toGeoFix()
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): GeoPoint? {
        return getBestLastKnownGeoFix(context)?.let { GeoPoint(it.latitude, it.longitude) }
    }

    /**
     * Requests a fresh single GPS fix (API 30+) while also providing an immediate fallback
     * to the best cached location so Copy GPS returns accurate coordinates without hanging.
     */
    @SuppressLint("MissingPermission")
    fun requestFreshGeoFix(context: Context, onResult: (GeoFix?) -> Unit) {
        val fallback = getBestLastKnownGeoFix(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult(fallback)
            return
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (lm == null) {
            onResult(fallback)
            return
        }
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> {
                onResult(fallback)
                return
            }
        }
        runCatching {
            val cancelSignal = CancellationSignal()
            lm.getCurrentLocation(
                provider,
                cancelSignal,
                ContextCompat.getMainExecutor(context)
            ) { loc ->
                onResult(loc?.toGeoFix() ?: fallback)
            }
        }.onFailure {
            onResult(fallback)
        }
    }

    /** Keeps GPS running until the returned function is called, so a fix is ready the moment it is needed. */
    @SuppressLint("MissingPermission")
    fun startGeoFixUpdates(context: Context, onFix: (GeoFix) -> Unit): () -> Unit {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return {}
        // Android 10 calls the callbacks below, and crashes if they aren't overridden.
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = onFix(location.toGeoFix())
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        val provider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            lm.hasProvider(LocationManager.FUSED_PROVIDER)
        ) {
            LocationManager.FUSED_PROVIDER
        } else {
            LocationManager.GPS_PROVIDER
        }
        // GPS runs too, because the fused provider can settle for a less exact network position.
        for (name in setOf(provider, LocationManager.GPS_PROVIDER)) {
            runCatching { lm.requestLocationUpdates(name, 1_000L, 0f, listener, Looper.getMainLooper()) }
        }
        return { lm.removeUpdates(listener) }
    }

    private fun Location.toGeoFix(): GeoFix = GeoFix(
        latitude = latitude,
        longitude = longitude,
        accuracyMeters = if (hasAccuracy()) accuracy else null,
        provider = provider,
        timestampMs = time
    )

    /**
     * Builds a clean CellMapper browser URL pre-centered on GPS coordinates and carrier MCC/MNC
     * when available, or falls back to the plain CellMapper map so the user can pick manually.
     */
    fun buildCellMapperUrl(
        plmn: String?,
        tech: NetworkTech?,
        location: GeoPoint?,
        preselectCarrier: Boolean = true
    ): String {
        val params = mutableListOf<String>()
        if (preselectCarrier && !plmn.isNullOrBlank()) {
            val parts = plmn.split("-")
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                params.add("MCC=${parts[0]}")
                params.add("MNC=${parts[1]}")
            }
        }
        if (preselectCarrier && tech != null) {
            val typeParam = when (tech) {
                NetworkTech.NR -> "NR"
                NetworkTech.LTE -> "LTE"
                NetworkTech.WCDMA -> "UMTS"
                NetworkTech.GSM -> "GSM"
                NetworkTech.UNKNOWN -> null
            }
            if (typeParam != null) {
                params.add("type=$typeParam")
            }
        }
        if (location != null) {
            params.add(String.format(Locale.US, "latitude=%.6f", location.latitude))
            params.add(String.format(Locale.US, "longitude=%.6f", location.longitude))
            params.add("zoom=15")
        }
        return if (params.isEmpty()) {
            "https://www.cellmapper.net/map"
        } else {
            "https://www.cellmapper.net/map?${params.joinToString("&")}"
        }
    }

    /**
     * Copies the active cell's eNB (LTE) or gNB (NR) ID to the clipboard if available and opens
     * CellMapper in the user's browser.
     */
    fun openCellMapper(
        context: Context,
        snapshot: CellularSnapshot,
        cell: CellSnapshot? = snapshot.primaryCell ?: snapshot.preferredStatusCell,
        preselectCarrier: Boolean = true
    ) {
        val idToCopy: Pair<String, String>? = when {
            cell?.tech == NetworkTech.LTE && cell.enbId != null -> "eNB" to cell.enbId.toString()
            cell?.tech == NetworkTech.NR && cell.gnbId != null -> "gNB" to cell.gnbId.toString()
            snapshot.primaryCell?.enbId != null -> "eNB" to snapshot.primaryCell.enbId.toString()
            snapshot.primaryCell?.gnbId != null -> "gNB" to snapshot.primaryCell.gnbId.toString()
            else -> null
        }

        if (idToCopy != null) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("BandWatch ${idToCopy.first}", idToCopy.second))
            Toast.makeText(
                context,
                "Copied ${idToCopy.first} ${idToCopy.second} — paste in CellMapper search",
                Toast.LENGTH_LONG
            ).show()
        }

        val loc = getBestLastKnownLocation(context)
        val effectivePlmn = cell?.plmn ?: snapshot.plmn
        val effectiveTech = when {
            cell?.tech == NetworkTech.NR && cell.gnbId == null && snapshot.primaryCell?.tech == NetworkTech.LTE ->
                NetworkTech.LTE
            else -> cell?.tech
        }
        val url = buildCellMapperUrl(
            plmn = effectivePlmn,
            tech = effectiveTech,
            location = loc,
            preselectCarrier = preselectCarrier
        )
        openUrl(context, url)
    }

    fun copyText(context: Context, label: String, value: String, toastMessage: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    /** Only Samsung phones have the screens in [SamsungMenu]. */
    val hasSamsungMenus: Boolean
        get() = Build.MANUFACTURER.equals("samsung", ignoreCase = true)

    /**
     * Opens the dialer one key short of a Samsung menu code. Without Shizuku only Samsung's own apps may open
     * those screens, and a dialer won't run a code that another app filled in completely.
     */
    fun samsungMenuDialerIntent(menu: SamsungMenu): Intent =
        Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "*#${menu.code}", null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openSamsungMenuDialer(context: Context, menu: SamsungMenu) {
        runCatching {
            context.startActivity(samsungMenuDialerIntent(menu))
            Toast.makeText(
                context,
                "Tap # to finish. If nothing opens, clear it and type *#${menu.code}#",
                Toast.LENGTH_LONG
            ).show()
        }.onFailure {
            Toast.makeText(context, "Could not open the dialer", Toast.LENGTH_SHORT).show()
        }
    }

    /** Opens the Google Maps app, or the browser when it isn't installed. */
    fun openGoogleMaps(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .setPackage("com.google.android.apps.maps")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { openUrl(context, url) }
    }

    fun openUrl(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
        }
    }
}
