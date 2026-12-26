package com.bandwatch.signal.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.telephony.AccessNetworkConstants
import android.telephony.CellInfo
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.model.SimSlotInfo
import com.bandwatch.signal.rf.NetworkModeResolver
import com.bandwatch.signal.rf.NetworkOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared live cellular telemetry engine used by both the dashboard UI and the foreground
 * status bar notification service. Automatically tracks the phone's active mobile data SIM
 * by default, while still allowing manual SIM pinning when desired.
 */
class CellularMonitorRepository(
    private val context: Context,
    private val settingsStore: SettingsStore
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    private val baseTelephonyManager =
        context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val subscriptionManager =
        context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val activeClients = AtomicInteger(0)
    private var pollingJob: Job? = null
    private var settingsObserverJob: Job? = null

    private var activeTelephonyManager: TelephonyManager = baseTelephonyManager
    private var activeSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    /** Null means Auto mode (automatically follows whichever SIM is active for mobile data). */
    @Volatile
    private var userSelectedSubId: Int? = null

    // Latest cached raw telephony signals for activeSubId
    @Volatile
    private var latestCellInfo: List<CellInfo> = emptyList()

    @Volatile
    private var latestDisplayNetworkType: Int = TelephonyManager.NETWORK_TYPE_UNKNOWN

    @Volatile
    private var latestOverrideNetworkType: Int = NetworkModeResolver.OVERRIDE_NONE

    @Volatile
    private var latestServiceState: Int = ServiceState.STATE_IN_SERVICE

    @Volatile
    private var latestOperatorName: String? = null

    @Volatile
    private var latestIsRoaming: Boolean = false

    @Volatile
    private var latestIsOnWlan: Boolean = false

    @Volatile
    private var latestFallbackDbm: Int? = null

    @Volatile
    private var latestNrSignal: NrSignal? = null

    @Volatile
    private var latestCarrierBandwidthsKhz: List<Int> = emptyList()

    // Per-SIM telephony callbacks
    private var telephonyCallback: Any? = null

    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    // Global SIM-switch listeners (registered on base TelephonyManager / SubscriptionManager / Broadcast)
    private var activeDataSubCallback: Any? = null
    private var subscriptionsChangedListener: SubscriptionManager.OnSubscriptionsChangedListener? = null
    private var defaultDataSubReceiver: BroadcastReceiver? = null
    private var globalListenersRegistered = false

    private val _snapshot = MutableStateFlow(CellularSnapshot())
    val snapshot: StateFlow<CellularSnapshot> = _snapshot.asStateFlow()

    fun hasRequiredPermissions(): Boolean {
        val fineLoc = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val phoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        return fineLoc && phoneState
    }

    fun isLocationEnabled(): Boolean {
        return runCatching { locationManager.isLocationEnabled }.getOrDefault(true)
    }

    @Synchronized
    fun acquire() {
        val count = activeClients.incrementAndGet()
        if (count == 1) {
            startMonitoringInternal()
        } else {
            refreshNow()
        }
    }

    @Synchronized
    fun release() {
        val count = activeClients.decrementAndGet().coerceAtLeast(0)
        if (count == 0) {
            stopMonitoringInternal()
        }
    }

    /** Manually pin monitoring to a specific SIM subscription ID. */
    @Synchronized
    fun selectSubscription(subId: Int) {
        if (userSelectedSubId == subId && activeSubId == subId) return
        userSelectedSubId = subId
        if (activeClients.get() > 0 && hasRequiredPermissions()) {
            rebindIfTargetSimChanged(force = true)
        }
    }

    /** Return to automatic tracking of the active mobile data SIM. */
    @Synchronized
    fun selectAutoDataSim() {
        val wasPinned = userSelectedSubId != null
        userSelectedSubId = null
        if (activeClients.get() > 0 && hasRequiredPermissions()) {
            val changed = rebindIfTargetSimChanged(force = false)
            if (!changed && wasPinned) {
                emitSnapshot()
            }
        }
    }

    fun refreshNow() {
        if (!hasRequiredPermissions()) {
            emitSnapshot()
            return
        }
        scope.launch {
            if (!globalListenersRegistered && activeClients.get() > 0) {
                registerGlobalSimSwitchListeners()
            }
            val rebound = rebindIfTargetSimChanged(
                force = activeSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID
            )
            if (!rebound) {
                pollCellInfoOnce()
            }
        }
    }

    private fun startMonitoringInternal() {
        if (!hasRequiredPermissions()) {
            emitSnapshot()
            return
        }
        registerGlobalSimSwitchListeners()
        rebindIfTargetSimChanged(force = true)
        startPollingLoop()
        observeSettings()
    }

    private fun stopMonitoringInternal() {
        pollingJob?.cancel()
        pollingJob = null
        settingsObserverJob?.cancel()
        settingsObserverJob = null
        unregisterPerSimCallbacks()
        unregisterGlobalSimSwitchListeners()
    }

    private fun observeSettings() {
        settingsObserverJob?.cancel()
        settingsObserverJob = scope.launch {
            var lastInterval = settingsStore.settings.value.refreshIntervalSeconds
            settingsStore.settings.collect { settings ->
                if (settings.refreshIntervalSeconds != lastInterval && activeClients.get() > 0) {
                    lastInterval = settings.refreshIntervalSeconds
                    startPollingLoop()
                }
            }
        }
    }

    private fun startPollingLoop() {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive) {
                if (hasRequiredPermissions()) {
                    // Reconcile active data SIM every cycle as a safety net for OEMs that
                    // delay or omit default-data broadcasts during quick SIM switches.
                    val rebound = rebindIfTargetSimChanged(force = false)
                    if (!rebound) {
                        pollCellInfoOnce()
                    }
                } else {
                    emitSnapshot()
                }
                val intervalMs = settingsStore.settings.value.refreshIntervalSeconds * 1000L
                delay(intervalMs.coerceAtLeast(1000L))
            }
        }
    }

    private fun resolveCurrentSystemDataSubId(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val active = SubscriptionManager.getActiveDataSubscriptionId()
            if (active != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                return active
            }
        }
        return SubscriptionManager.getDefaultDataSubscriptionId()
    }

    @SuppressLint("MissingPermission")
    private fun loadSimSlots(): List<SimSlotInfo> {
        if (!hasRequiredPermissions()) return emptyList()
        val currentDataSubId = resolveCurrentSystemDataSubId()
        return runCatching {
            val infos = subscriptionManager.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }
            val owners = infos.map { info ->
                NetworkOwner.forPlmn("${info.mccString}-${info.mncString}")
                    ?: NetworkOwner.forName(info.carrierName?.toString().orEmpty())
            }
            // Two SIMs on one network keep the names from the phone's settings, so they can be told apart.
            val ownersDiffer = owners.distinct().size == owners.size
            infos
                .mapIndexed { index, info ->
                    SimSlotInfo(
                        subscriptionId = info.subscriptionId,
                        slotIndex = info.simSlotIndex,
                        displayName = owners[index]?.label?.takeIf { ownersDiffer }
                            ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                            ?: "SIM ${info.simSlotIndex + 1}",
                        carrierName = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Carrier",
                        isDefaultData = info.subscriptionId == currentDataSubId
                    )
                }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    @SuppressLint("MissingPermission")
    private fun rebindIfTargetSimChanged(force: Boolean): Boolean {
        if (!hasRequiredPermissions()) return false

        val slots = loadSimSlots()
        val systemDataSubId = resolveCurrentSystemDataSubId()

        val pinned = userSelectedSubId
        val targetSubId = SimCellSelector.resolveTargetSubId(pinned, systemDataSubId, slots)

        // If a previously pinned SIM was disabled/removed, cleanly fall back to Auto mode
        if (pinned != null && slots.none { it.subscriptionId == pinned }) {
            userSelectedSubId = null
        }

        val hasActiveListener = telephonyCallback != null || legacyPhoneStateListener != null
        if (!force && targetSubId == activeSubId && hasActiveListener) {
            return false
        }

        unregisterPerSimCallbacks()
        resetCachedTelemetry()

        activeSubId = targetSubId
        activeTelephonyManager = if (targetSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            baseTelephonyManager.createForSubscriptionId(targetSubId)
        } else {
            baseTelephonyManager
        }

        registerPerSimCallbacks()
        pollCellInfoOnce()
        return true
    }

    private fun resetCachedTelemetry() {
        latestCellInfo = emptyList()
        latestDisplayNetworkType = TelephonyManager.NETWORK_TYPE_UNKNOWN
        latestOverrideNetworkType = NetworkModeResolver.OVERRIDE_NONE
        latestServiceState = ServiceState.STATE_IN_SERVICE
        latestOperatorName = null
        latestIsRoaming = false
        latestIsOnWlan = false
        latestFallbackDbm = null
        latestNrSignal = null
        latestCarrierBandwidthsKhz = emptyList()
    }

    @Synchronized
    @SuppressLint("MissingPermission")
    private fun registerGlobalSimSwitchListeners() {
        if (globalListenersRegistered || !hasRequiredPermissions()) return
        globalListenersRegistered = true

        // 1. API 31+ immediate callback when active mobile data subscription switches
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(),
                TelephonyCallback.ActiveDataSubscriptionIdListener {
                override fun onActiveDataSubscriptionIdChanged(subId: Int) {
                    if (userSelectedSubId == null && subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                        scope.launch { rebindIfTargetSimChanged(force = false) }
                    }
                }
            }
            runCatching {
                baseTelephonyManager.registerTelephonyCallback(callbackExecutor, cb)
                activeDataSubCallback = cb
            }
        }

        // 2. Subscription list changes (SIM toggled on/off, eSIM switched, carrier changed)
        val subListener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                scope.launch {
                    val rebound = rebindIfTargetSimChanged(force = false)
                    if (!rebound) emitSnapshot()
                }
            }
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                subscriptionManager.addOnSubscriptionsChangedListener(callbackExecutor, subListener)
            } else {
                @Suppress("DEPRECATION")
                subscriptionManager.addOnSubscriptionsChangedListener(subListener)
            }
            subscriptionsChangedListener = subListener
        }

        // 3. System broadcast when user changes Default Data SIM in Quick Settings / SIM Manager
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (userSelectedSubId == null) {
                    scope.launch { rebindIfTargetSimChanged(force = false) }
                } else {
                    scope.launch { emitSnapshot() }
                }
            }
        }
        runCatching {
            val filter = IntentFilter(ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED)
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            defaultDataSubReceiver = receiver
        }
    }

    @Synchronized
    private fun unregisterGlobalSimSwitchListeners() {
        if (!globalListenersRegistered) return
        globalListenersRegistered = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = activeDataSubCallback as? TelephonyCallback
            if (cb != null) {
                runCatching { baseTelephonyManager.unregisterTelephonyCallback(cb) }
                activeDataSubCallback = null
            }
        }

        subscriptionsChangedListener?.let { listener ->
            runCatching { subscriptionManager.removeOnSubscriptionsChangedListener(listener) }
            subscriptionsChangedListener = null
        }

        defaultDataSubReceiver?.let { receiver ->
            runCatching { context.unregisterReceiver(receiver) }
            defaultDataSubReceiver = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerPerSimCallbacks() {
        if (!hasRequiredPermissions()) return
        unregisterPerSimCallbacks()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerApi31Callback()
        } else {
            registerLegacyPhoneStateListener()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    @SuppressLint("MissingPermission")
    private fun registerApi31Callback() {
        val boundSubId = activeSubId
        val cb = object : TelephonyCallback(),
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.ServiceStateListener {

            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) {
                if (activeSubId != boundSubId) return
                latestCellInfo = cellInfo.toList()
                emitSnapshot()
            }

            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                if (activeSubId != boundSubId) return
                latestDisplayNetworkType = telephonyDisplayInfo.networkType
                latestOverrideNetworkType = telephonyDisplayInfo.overrideNetworkType
                emitSnapshot()
            }

            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                if (activeSubId != boundSubId) return
                latestFallbackDbm = extractFallbackDbm(signalStrength)
                latestNrSignal = extractNrSignal(signalStrength)
                emitSnapshot()
            }

            override fun onServiceStateChanged(serviceState: ServiceState) {
                if (activeSubId != boundSubId) return
                latestServiceState = serviceState.state
                latestOperatorName = serviceState.operatorAlphaLong?.takeIf { it.isNotBlank() }
                    ?: serviceState.operatorAlphaShort?.takeIf { it.isNotBlank() }
                latestIsRoaming = serviceState.roaming
                latestIsOnWlan = isRegisteredOverWifi(serviceState)
                latestCarrierBandwidthsKhz = extractCarrierBandwidths(serviceState)
                emitSnapshot()
            }
        }

        runCatching {
            activeTelephonyManager.registerTelephonyCallback(callbackExecutor, cb)
            telephonyCallback = cb
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun registerLegacyPhoneStateListener() {
        val boundSubId = activeSubId
        val listener = object : PhoneStateListener() {
            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>?) {
                if (activeSubId != boundSubId) return
                if (cellInfo != null) {
                    latestCellInfo = cellInfo.toList()
                    emitSnapshot()
                }
            }

            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                if (activeSubId != boundSubId) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    latestDisplayNetworkType = telephonyDisplayInfo.networkType
                    latestOverrideNetworkType = telephonyDisplayInfo.overrideNetworkType
                    emitSnapshot()
                }
            }

            override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                if (activeSubId != boundSubId) return
                if (signalStrength != null) {
                    latestFallbackDbm = extractFallbackDbm(signalStrength)
                    latestNrSignal = extractNrSignal(signalStrength)
                    emitSnapshot()
                }
            }

            override fun onServiceStateChanged(serviceState: ServiceState?) {
                if (activeSubId != boundSubId) return
                if (serviceState != null) {
                    latestServiceState = serviceState.state
                    latestOperatorName = serviceState.operatorAlphaLong?.takeIf { it.isNotBlank() }
                        ?: serviceState.operatorAlphaShort?.takeIf { it.isNotBlank() }
                    latestIsRoaming = serviceState.roaming
                    latestIsOnWlan = isRegisteredOverWifi(serviceState)
                    latestCarrierBandwidthsKhz = extractCarrierBandwidths(serviceState)
                    emitSnapshot()
                }
            }
        }

        var events = PhoneStateListener.LISTEN_CELL_INFO or
            PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or
            PhoneStateListener.LISTEN_SERVICE_STATE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            events = events or PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED
        }

        runCatching {
            activeTelephonyManager.listen(listener, events)
            legacyPhoneStateListener = listener
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterPerSimCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = telephonyCallback as? TelephonyCallback
            if (cb != null) {
                runCatching { activeTelephonyManager.unregisterTelephonyCallback(cb) }
                telephonyCallback = null
            }
        } else {
            val listener = legacyPhoneStateListener
            if (listener != null) {
                runCatching {
                    activeTelephonyManager.listen(listener, PhoneStateListener.LISTEN_NONE)
                }
                legacyPhoneStateListener = null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun pollCellInfoOnce() {
        if (!hasRequiredPermissions()) {
            emitSnapshot()
            return
        }

        val boundSubId = activeSubId
        val tm = activeTelephonyManager

        // Pull cached cell info. allCellInfo can include every SIM's cells, so on a dual-SIM phone
        // it only fills the gap before the per-SIM callbacks report, and only with matching cells.
        val simCount = loadSimSlots().size
        if (simCount <= 1 || latestCellInfo.isEmpty()) {
            runCatching {
                val cached = SimCellSelector.cellsForSim(
                    cells = tm.allCellInfo.orEmpty(),
                    networkOperator = tm.networkOperator,
                    simCount = simCount
                )
                if (cached.isNotEmpty() && activeSubId == boundSubId) {
                    latestCellInfo = cached
                }
            }
        }

        runCatching {
            tm.signalStrength?.let {
                if (activeSubId == boundSubId) {
                    latestFallbackDbm = extractFallbackDbm(it)
                    latestNrSignal = extractNrSignal(it)
                }
            }
        }

        runCatching {
            tm.serviceState?.let { ss ->
                if (activeSubId == boundSubId) {
                    latestServiceState = ss.state
                    latestIsRoaming = ss.roaming
                    latestIsOnWlan = isRegisteredOverWifi(ss)
                    latestCarrierBandwidthsKhz = extractCarrierBandwidths(ss)
                    val op = ss.operatorAlphaLong?.takeIf { it.isNotBlank() }
                        ?: ss.operatorAlphaShort?.takeIf { it.isNotBlank() }
                    if (!op.isNullOrBlank()) {
                        latestOperatorName = op
                    }
                }
            }
        }

        // Request fresh modem scan asynchronously
        runCatching {
            tm.requestCellInfoUpdate(
                callbackExecutor,
                object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                        if (activeSubId != boundSubId) return
                        if (cellInfo.isNotEmpty()) {
                            latestCellInfo = cellInfo.toList()
                        }
                        emitSnapshot()
                    }

                    override fun onError(errorCode: Int, detail: Throwable?) {
                        if (activeSubId != boundSubId) return
                        emitSnapshot()
                    }
                }
            )
        }.onFailure {
            emitSnapshot()
        }
    }

    @SuppressLint("MissingPermission")
    private fun emitSnapshot() {
        val permsGranted = hasRequiredPermissions()
        val locEnabled = isLocationEnabled()

        if (!permsGranted) {
            _snapshot.value = CellularSnapshot(
                timestampMs = System.currentTimeMillis(),
                hasRequiredPermissions = false,
                locationServicesEnabled = locEnabled,
                modeReason = "Grant Location and Phone State permissions to inspect cellular bands."
            )
            return
        }

        val simSlots = loadSimSlots()
        val voiceNetworkType = runCatching { activeTelephonyManager.voiceNetworkType }
            .getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
        val dataNetType = runCatching {
            val tmType = activeTelephonyManager.dataNetworkType
            if (tmType != TelephonyManager.NETWORK_TYPE_UNKNOWN) {
                tmType
            } else {
                latestDisplayNetworkType
            }
        }.getOrDefault(latestDisplayNetworkType)

        val effectiveDataType = when {
            latestDisplayNetworkType != TelephonyManager.NETWORK_TYPE_UNKNOWN ->
                latestDisplayNetworkType
            else -> dataNetType
        }

        val parsedCells = CellInfoParser.parseAll(latestCellInfo)
        val resolution = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = effectiveDataType,
                overrideNetworkType = latestOverrideNetworkType,
                serviceState = latestServiceState,
                allCells = parsedCells,
                nrSignal = latestNrSignal
            )
        )

        val operatorName = runCatching {
            activeTelephonyManager.networkOperatorName?.takeIf { it.isNotBlank() }
        }.getOrNull()
            ?: latestOperatorName
            ?: simSlots.firstOrNull { it.subscriptionId == activeSubId }?.carrierName
            ?: "Unknown Carrier"

        val rawPlmn = runCatching {
            activeTelephonyManager.networkOperator?.takeIf { it.length >= 5 }?.let { op ->
                "${op.substring(0, 3)}-${op.substring(3)}"
            }
        }.getOrNull() ?: resolution.primaryCell?.plmn

        val reason = if (!locEnabled && parsedCells.isEmpty()) {
            "System Location is turned OFF — enable Location so Android reports cell bands & IDs."
        } else {
            resolution.reason
        }

        val siteClass = com.bandwatch.signal.rf.CarrierSiteClassifier.classify(
            plmn = rawPlmn,
            cells = listOfNotNull(resolution.primaryCell) + resolution.secondaryCells
        )

        _snapshot.value = CellularSnapshot(
            timestampMs = System.currentTimeMillis(),
            simSlots = simSlots,
            activeSubId = activeSubId,
            isAutoSimMode = userSelectedSubId == null,
            operatorName = NetworkOwner.displayName(rawPlmn, operatorName),
            plmn = rawPlmn,
            isRoaming = latestIsRoaming,
            isWifiCalling = latestIsOnWlan || voiceNetworkType == TelephonyManager.NETWORK_TYPE_IWLAN,
            mode = resolution.mode,
            modeReason = reason,
            dataNetworkTypeName = NetworkModeResolver.networkTypeName(effectiveDataType),
            overrideNetworkTypeName = NetworkModeResolver.overrideNetworkTypeName(latestOverrideNetworkType),
            primaryCell = resolution.primaryCell,
            secondaryCells = resolution.secondaryCells,
            neighborCells = resolution.neighborCells,
            carrierBandwidthsKhz = latestCarrierBandwidthsKhz,
            fallbackSignalDbm = latestFallbackDbm,
            hasRequiredPermissions = true,
            locationServicesEnabled = locEnabled,
            modemHidNrCellInNsa = resolution.modemHidNrCellInNsa,
            hiddenNrSignal = resolution.hiddenNrSignal,
            siteTypeBadge = siteClass?.badge,
            siteTypeDetail = siteClass?.detail
        )
    }

    /** Android calls the carrier's tunnel over Wi-Fi "IWLAN". Phones keep it up only for Wi-Fi Calling. */
    @Suppress("DEPRECATION")
    private fun isRegisteredOverWifi(serviceState: ServiceState): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            serviceState.networkRegistrationInfoList.any {
                it.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WLAN && it.isRegistered
            }

    private fun extractCarrierBandwidths(serviceState: ServiceState): List<Int> =
        serviceState.cellBandwidths.filter { it > 0 && it != Int.MAX_VALUE }

    private fun extractNrSignal(signalStrength: SignalStrength): NrSignal? =
        CellInfoParser.parseNrSignal(
            signalStrength.cellSignalStrengths.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
        )

    private fun extractFallbackDbm(signalStrength: SignalStrength): Int? {
        val list = signalStrength.cellSignalStrengths
        val nr = list.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
        val lte = list.filterIsInstance<CellSignalStrengthLte>().firstOrNull()
        val candidate = nr?.ssRsrp ?: lte?.rsrp ?: list.firstOrNull()?.dbm
        return candidate?.takeIf { it in -160..-20 }
    }

    companion object {
        private const val ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED =
            "android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED"
    }
}
