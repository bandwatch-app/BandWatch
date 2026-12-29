package com.bandwatch.signal.data

import android.app.Application
import android.telephony.CellInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.util.ModemReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.CellIdentityLteBuilder
import org.robolectric.shadows.CellIdentityNrBuilder
import org.robolectric.shadows.CellInfoLteBuilder
import org.robolectric.shadows.CellInfoNrBuilder
import org.robolectric.shadows.CellSignalStrengthLteBuilder
import org.robolectric.shadows.CellSignalStrengthNrBuilder

/** Runs the parser on real android.telephony objects. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CellInfoParserTest {

    private fun lte(
        mnc: String = "410",
        registered: Boolean = true,
        status: Int = CellInfo.CONNECTION_PRIMARY_SERVING,
        rsrp: Int = -95
    ): CellInfo = CellInfoLteBuilder.newBuilder()
        .setRegistered(registered)
        .setCellConnectionStatus(status)
        .setCellIdentity(
            CellIdentityLteBuilder.newBuilder()
                .setMcc("310").setMnc(mnc)
                .setCi(100_000 * 256 + 15).setPci(101).setTac(4000)
                .setEarfcn(66_611).setBands(intArrayOf(66)).setBandwidth(15_000)
                .build()
        )
        .setCellSignalStrength(
            CellSignalStrengthLteBuilder.newBuilder()
                .setRsrp(rsrp).setRsrq(-11)
                .build()
        )
        .build()

    private fun nr(status: Int = CellInfo.CONNECTION_SECONDARY_SERVING): CellInfo =
        CellInfoNrBuilder.newBuilder()
            .setRegistered(false)
            .setCellConnectionStatus(status)
            .setCellIdentity(
                CellIdentityNrBuilder.newBuilder()
                    .setMcc("310").setMnc("410")
                    .setNci(5_000L * 4096 + 7).setPci(412)
                    .setNrarfcn(647_328).setBands(intArrayOf(77))
                    .build()
            )
            .setCellSignalStrength(
                CellSignalStrengthNrBuilder.newBuilder().setSsRsrp(-104).build()
            )
            .build()

    @Test
    fun parsesLteServingCell() {
        val cell = CellInfoParser.parse(lte())!!
        assertEquals(NetworkTech.LTE, cell.tech)
        assertEquals(CellConnectionRole.PRIMARY_SERVING, cell.role)
        assertTrue(cell.isRegistered)
        assertEquals("B66", cell.band?.label)
        assertEquals(66_611, cell.channelNumber)
        assertEquals(15_000, cell.bandwidthKhz)
        assertEquals(100_000, cell.enbId)
        assertEquals(15, cell.sectorId)
        assertEquals("310-410", cell.plmn)
        assertEquals(-95, cell.rsrpDbm)
        assertEquals(-11, cell.rsrqDb)
    }

    @Test
    fun parsesSecondaryNrCell() {
        val cell = CellInfoParser.parse(nr())!!
        assertEquals(NetworkTech.NR, cell.tech)
        assertEquals(CellConnectionRole.SECONDARY_SERVING, cell.role)
        assertEquals("n77", cell.band?.label)
        assertEquals(3709.92, cell.frequencyMhz!!, 0.01)
        assertEquals(5_000L, cell.gnbId)
        assertEquals(-104, cell.rsrpDbm)
    }

    @Test
    fun unavailableValuesBecomeNull() {
        val info = CellInfoLteBuilder.newBuilder()
            .setCellConnectionStatus(CellInfo.CONNECTION_NONE)
            .setCellIdentity(
                CellIdentityLteBuilder.newBuilder()
                    .setCi(CellInfo.UNAVAILABLE).setPci(55)
                    .setEarfcn(CellInfo.UNAVAILABLE).setBandwidth(CellInfo.UNAVAILABLE)
                    .build()
            )
            .setCellSignalStrength(
                CellSignalStrengthLteBuilder.newBuilder().setRsrp(CellInfo.UNAVAILABLE).build()
            )
            .build()
        val cell = CellInfoParser.parse(info)!!
        assertEquals(CellConnectionRole.NEIGHBOR, cell.role)
        assertEquals(55, cell.pci)
        assertNull(cell.enbId)
        assertNull(cell.channelNumber)
        assertNull(cell.bandwidthKhz)
        assertNull(cell.rsrpDbm)
    }

    @Test
    fun highestPossibleIdsMeanUnknown() {
        val info = CellInfoLteBuilder.newBuilder()
            .setCellIdentity(CellIdentityLteBuilder.newBuilder().setCi(0xFFFFFFF).setPci(55).build())
            .setCellSignalStrength(CellSignalStrengthLteBuilder.newBuilder().setRsrp(-100).build())
            .build()
        val cell = CellInfoParser.parse(info)!!
        assertNull(cell.cellId)
        assertNull(cell.enbId)
    }

    @Test
    fun readsNrSignalWithoutANrCell() {
        assertNull(CellInfoParser.parseNrSignal(null))
        assertEquals(
            NrSignal(rsrpDbm = -104, rsrqDb = -12, sinrDb = 8),
            CellInfoParser.parseNrSignal(
                CellSignalStrengthNrBuilder.newBuilder().setSsRsrp(-104).setSsRsrq(-12).setSsSinr(8).build()
            )
        )
    }

    @Test
    fun modemReportLeavesOutCellIds() {
        val cell = CellInfoParser.parse(lte())!!
        val report = ModemReport.build(
            snapshot = CellularSnapshot(primaryCell = cell, hiddenNrSignal = NrSignal(-108, null, 9)),
            phone = "Example Phone",
            chip = "Example Chip",
            modem = null,
            android = "16 (API 36)"
        )
        assertTrue(report.contains("Primary: "))
        assertTrue(report.contains("B66, EARFCN 66611, width 15000 kHz, RSRP -95"))
        assertTrue(report.contains("Hidden 5G signal: RSRP -108, RSRQ -, SINR 9"))
        listOf(cell.cellId, cell.enbId, cell.tac, cell.pci).forEach {
            assertFalse("Report contains $it", Regex("\\b$it\\b").containsMatchIn(report))
        }
    }

    @Test
    fun dualSimListKeepsOnlyTheMonitoredCarrier() {
        val mine = lte(mnc = "410", rsrp = -110)
        val otherSim = lte(mnc = "480", rsrp = -70)
        val neighbor = lte(mnc = "410", registered = false, status = CellInfo.CONNECTION_NONE)
        val all = listOf(otherSim, mine, neighbor)

        assertEquals(listOf(mine), SimCellSelector.cellsForSim(all, "310410", simCount = 2))
        assertTrue(SimCellSelector.cellsForSim(all, "", simCount = 2).isEmpty())
    }

    @Test
    fun singleSimListIsUnchanged() {
        val all = listOf(lte(), nr())
        assertEquals(all, SimCellSelector.cellsForSim(all, null, simCount = 1))
    }

    @Test
    fun carrierWidthsSummaryDescribesEachCarrier() {
        assertNull(CellularSnapshot().carrierWidthsSummary)
        assertEquals(
            "15 MHz (1 carrier)",
            CellularSnapshot(carrierBandwidthsKhz = listOf(15_000)).carrierWidthsSummary
        )
        assertEquals(
            "20 + 1.4 + 100 MHz (3 carriers, 121.4 MHz total)",
            CellularSnapshot(carrierBandwidthsKhz = listOf(20_000, 1_400, 100_000)).carrierWidthsSummary
        )
    }

    @Test
    fun aggregatedWidthsNeedMoreThanOneCarrier() {
        val five = CellularSnapshot(carrierBandwidthsKhz = listOf(10_000, 20_000, 10_000, 10_000, 15_000))
        assertEquals("5xCA" to "10+20+10+10+15 MHz", five.aggregatedWidths)
        assertNull(CellularSnapshot(carrierBandwidthsKhz = listOf(15_000)).aggregatedWidths)
        // A 100 MHz 5G width in the list can't be shown as part of the 4G combo.
        val anchor = CellSnapshot(NetworkTech.LTE, CellConnectionRole.PRIMARY_SERVING, isRegistered = true)
        assertNull(five.copy(primaryCell = anchor, carrierBandwidthsKhz = listOf(10_000, 100_000)).aggregatedWidths)
        assertEquals(five.aggregatedWidths, five.copy(primaryCell = anchor).aggregatedWidths)
    }
}
