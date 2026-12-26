package com.bandwatch.signal.rf

import android.telephony.ServiceState
import android.telephony.TelephonyManager
import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.model.StatusBarIconMode
import com.bandwatch.signal.service.StatusBarIconRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkModeResolverTest {

    private fun lteCell(
        bandNum: Int = 66,
        registered: Boolean = true,
        role: CellConnectionRole = CellConnectionRole.PRIMARY_SERVING,
        rsrp: Int = -90,
        pci: Int = 100
    ) = CellSnapshot(
        tech = NetworkTech.LTE,
        role = role,
        isRegistered = registered,
        band = BandInfo(bandNum, "B$bandNum", "LTE", DuplexMode.FDD, 2145.0),
        channelNumber = 66786,
        frequencyMhz = 2145.0,
        pci = pci,
        rsrpDbm = rsrp
    )

    private fun nrCell(
        bandNum: Int = 77,
        registered: Boolean = true,
        role: CellConnectionRole = CellConnectionRole.PRIMARY_SERVING,
        rsrp: Int = -88,
        pci: Int = 200
    ) = CellSnapshot(
        tech = NetworkTech.NR,
        role = role,
        isRegistered = registered,
        band = BandInfo(bandNum, "n$bandNum", "5G NR", DuplexMode.TDD, 3740.0),
        channelNumber = 649334,
        frequencyMhz = 3740.0,
        pci = pci,
        rsrpDbm = rsrp
    )

    @Test
    fun detects5gStandalone() {
        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_NR,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                allCells = listOf(nrCell(bandNum = 41, registered = true))
            )
        )
        assertEquals(ConnectionMode.NR_SA, result.mode)
        assertTrue(result.mode.isStandalone)
        assertEquals("n41", result.primaryCell?.bandSummary)
        assertNull(result.secondaryCell)
        assertFalse(result.modemHidNrCellInNsa)
    }

    @Test
    fun detects5gStandalonePlusWhenNrAdvanced() {
        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_NR,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NR_ADVANCED,
                allCells = listOf(nrCell(bandNum = 41, registered = true))
            )
        )
        assertEquals(ConnectionMode.NR_SA_PLUS, result.mode)
        assertTrue(result.mode.isStandalone)
    }

    @Test
    fun detects5gNsaWithVisibleNrSecondaryCell() {
        val lte = lteCell(bandNum = 66, registered = true, pci = 11)
        val nr = nrCell(
            bandNum = 77,
            registered = false,
            role = CellConnectionRole.SECONDARY_SERVING,
            pci = 22
        )
        val neighbor = lteCell(bandNum = 2, registered = false, role = CellConnectionRole.NEIGHBOR, rsrp = -105, pci = 33)

        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NR_NSA,
                allCells = listOf(lte, nr, neighbor)
            )
        )
        assertEquals(ConnectionMode.NR_NSA, result.mode)
        assertFalse(result.mode.isStandalone)
        assertEquals("B66", result.primaryCell?.bandSummary)
        assertEquals("n77", result.secondaryCell?.bandSummary)
        assertFalse(result.modemHidNrCellInNsa)
        assertEquals(1, result.neighborCells.size)
        assertEquals("B2", result.neighborCells.first().bandSummary)
    }

    @Test
    fun detects5gNsaPlusWhenLteAnchoredWithNrAdvancedAndHiddenNrCell() {
        val lte = lteCell(bandNum = 2, registered = true)
        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NR_ADVANCED,
                allCells = listOf(lte)
            )
        )
        assertEquals(ConnectionMode.NR_NSA_PLUS, result.mode)
        assertFalse(result.mode.isStandalone)
        assertEquals("B2", result.primaryCell?.bandSummary)
        assertNull(result.secondaryCell)
        assertTrue(result.modemHidNrCellInNsa)
    }

    @Test
    fun hiddenNsaCellStillShowsIts5gSignal() {
        val signal = NrSignal(rsrpDbm = -101, rsrqDb = -12, sinrDb = 9)
        val hidden = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NR_NSA,
                allCells = listOf(lteCell()),
                nrSignal = signal
            )
        )
        assertTrue(hidden.modemHidNrCellInNsa)
        assertEquals(signal, hidden.hiddenNrSignal)
        assertNull(hidden.secondaryCell)

        // Android can keep an old 5G reading after the phone drops to plain LTE.
        val plainLte = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                allCells = listOf(lteCell()),
                nrSignal = signal
            )
        )
        assertEquals(ConnectionMode.LTE, plainLte.mode)
        assertNull(plainLte.hiddenNrSignal)
    }

    @Test
    fun missingNrSignalIsFilledOnlyForASingleNrCell() {
        val signal = NrSignal(rsrpDbm = -101, rsrqDb = -12, sinrDb = 9)
        fun resolve(vararg cells: CellSnapshot) = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_NR,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                allCells = cells.toList(),
                nrSignal = signal
            )
        )
        val blank = nrCell(pci = 1).copy(rsrpDbm = null)
        assertEquals(-101, resolve(blank).primaryCell?.rsrpDbm)
        assertEquals(9, resolve(blank).primaryCell?.sinrDb)
        assertEquals(-88, resolve(nrCell()).primaryCell?.rsrpDbm)

        val second = nrCell(pci = 2, role = CellConnectionRole.SECONDARY_SERVING).copy(rsrpDbm = null)
        val both = resolve(blank, second)
        assertNull(both.primaryCell?.rsrpDbm)
        assertNull(both.secondaryCell?.rsrpDbm)
    }

    @Test
    fun strongerRegisteredSecondaryDoesNotReplaceThePrimaryCell() {
        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_NR,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                allCells = listOf(
                    nrCell(bandNum = 41, role = CellConnectionRole.SECONDARY_SERVING, rsrp = -70, pci = 1),
                    nrCell(bandNum = 71, role = CellConnectionRole.PRIMARY_SERVING, rsrp = -100, pci = 2)
                )
            )
        )
        assertEquals("n71", result.primaryCell?.bandSummary)
        assertEquals("n41", result.secondaryCell?.bandSummary)
        assertEquals(ConnectionMode.NR_SA_PLUS, result.mode)
    }

    @Test
    fun detects4gLteAndLteAdvanced() {
        val lte = lteCell(bandNum = 13, registered = true)
        val plain = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                allCells = listOf(lte)
            )
        )
        assertEquals(ConnectionMode.LTE, plain.mode)

        val lteCa = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_LTE_CA,
                allCells = listOf(lte)
            )
        )
        assertEquals(ConnectionMode.LTE_ADV, lteCa.mode)
    }

    @Test
    fun detectsNoServiceWhenOutOfService() {
        val result = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_UNKNOWN,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NONE,
                serviceState = ServiceState.STATE_OUT_OF_SERVICE,
                allCells = emptyList()
            )
        )
        assertEquals(ConnectionMode.NO_SERVICE, result.mode)
    }

    @Test
    fun statusBarIconLinesResolveCorrectly() {
        val nsaSnapshot = CellularSnapshot(
            mode = ConnectionMode.NR_NSA_PLUS,
            primaryCell = lteCell(bandNum = 66, rsrp = -94),
            secondaryCells = listOf(nrCell(bandNum = 77, rsrp = -107))
        )
        assertEquals("n77" to "-107", StatusBarIconRenderer.resolveIconLines(nsaSnapshot, StatusBarIconMode.BAND_DBM))
        assertEquals("-107" to null, StatusBarIconRenderer.resolveIconLines(nsaSnapshot, StatusBarIconMode.DBM))
        assertEquals("n77" to null, StatusBarIconRenderer.resolveIconLines(nsaSnapshot, StatusBarIconMode.BAND))
        assertEquals("NSA" to null, StatusBarIconRenderer.resolveIconLines(nsaSnapshot, StatusBarIconMode.MODE))
        assertEquals(-107, nsaSnapshot.displaySignalDbm)
        assertNotNull(nsaSnapshot.combinedBandText)
        assertEquals("B66 + n77", nsaSnapshot.combinedBandText)
        assertTrue(nsaSnapshot.isCarrierAggregationActive)

        val lteSnapshot = CellularSnapshot(
            mode = ConnectionMode.LTE,
            primaryCell = lteCell(bandNum = 66, rsrp = -94)
        )
        assertEquals("B66" to "-94", StatusBarIconRenderer.resolveIconLines(lteSnapshot, StatusBarIconMode.BAND_DBM))
        assertEquals("-94" to null, StatusBarIconRenderer.resolveIconLines(lteSnapshot, StatusBarIconMode.DBM))
        assertEquals("B66" to null, StatusBarIconRenderer.resolveIconLines(lteSnapshot, StatusBarIconMode.BAND))

        val saSnapshot = CellularSnapshot(
            mode = ConnectionMode.NR_SA,
            primaryCell = nrCell(bandNum = 41, rsrp = -85)
        )
        assertEquals("n41" to "-85", StatusBarIconRenderer.resolveIconLines(saSnapshot, StatusBarIconMode.BAND_DBM))
    }

    @Test
    fun capturesMultipleCaAndEnDcCells() {
        val anchor = lteCell(bandNum = 66, registered = true, pci = 11)
        val lteCa = lteCell(bandNum = 2, registered = false, role = CellConnectionRole.SECONDARY_SERVING, pci = 12)
        val nr = nrCell(bandNum = 77, registered = false, role = CellConnectionRole.SECONDARY_SERVING, pci = 22)

        val res = NetworkModeResolver.resolve(
            NetworkModeResolver.Input(
                dataNetworkType = TelephonyManager.NETWORK_TYPE_LTE,
                overrideNetworkType = NetworkModeResolver.OVERRIDE_NR_ADVANCED,
                allCells = listOf(anchor, lteCa, nr)
            )
        )
        assertEquals(2, res.secondaryCells.size)
        assertEquals("n77", res.secondaryCells[0].bandSummary)
        assertEquals("B2", res.secondaryCells[1].bandSummary)
    }

    @Test
    fun wifiCallingNeedsIwlanWhileCellularWorks() {
        assertTrue(NetworkModeResolver.isWifiCalling(TelephonyManager.NETWORK_TYPE_IWLAN, onCellular = true))
        assertFalse(NetworkModeResolver.isWifiCalling(TelephonyManager.NETWORK_TYPE_LTE, onCellular = true))
        assertFalse(NetworkModeResolver.isWifiCalling(TelephonyManager.NETWORK_TYPE_IWLAN, onCellular = false))
    }
}
