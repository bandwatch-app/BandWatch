package com.bandwatch.signal.data

import com.bandwatch.signal.model.BandInfo
import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.ConnectionMode
import com.bandwatch.signal.model.DuplexMode
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.NrSignal
import com.bandwatch.signal.util.GeoFix
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TowerLogStoreTest {

    private val time = 1_700_000_000_000L

    private val snapshot = CellularSnapshot(
        operatorName = "Example, Wireless",
        plmn = "001-01",
        mode = ConnectionMode.NR_NSA_PLUS,
        primaryCell = CellSnapshot(
            tech = NetworkTech.LTE,
            role = CellConnectionRole.PRIMARY_SERVING,
            isRegistered = true,
            band = BandInfo(2, "B2", "1900 PCS", DuplexMode.FDD, 1980.0),
            channelNumber = 1100,
            pci = 185,
            cellId = 100_000L * 256 + 8,
            enbId = 100_000,
            sectorId = 8,
            tac = 4000,
            rsrpDbm = -101
        ),
        modemHidNrCellInNsa = true,
        hiddenNrSignal = NrSignal(-98, null, null)
    )

    private fun fix(atMs: Long) = GeoFix(40.0, -100.0, accuracyMeters = 4.6f, timestampMs = atMs)

    @Test
    fun csvHoldsEverythingAboutTheSighting() {
        val sighting = TowerSighting.from(snapshot, time).withFix(fix(time - 1_000))
            .copy(note = "=New \"radio\"\nup top")
        val csv = TowerLogStore.toCsv(listOf(sighting), ZoneId.of("America/Denver")) { "Samsung" }
        assertEquals(
            "timestamp,latitude,longitude,gps_accuracy_m,maps_link,carrier,plmn,network," +
                "enb_id,sector_id,gnb_id,cell_id,tac,bands,lte_rsrp_dbm,nr_rsrp_dbm,cells,note,market_vendor\r\n" +
                "2023-11-14T15:13:20-07:00,40.0,-100.0,5,\"https://maps.google.com/?q=40.000000,-100.000000\"," +
                "\"Example, Wireless\",001-01,5G NSA,100000,8,,25600008,4000,B2 + 5G NR,-101,-98," +
                "LTE B2 EARFCN 1100 PCI 185 RSRP -101 | NR band hidden RSRP -98," +
                "\"'=New \"\"radio\"\"\nup top\",Samsung\r\n",
            csv
        )
    }

    @Test
    fun oldGpsFixIsNotUsed() {
        val stale = TowerSighting.from(snapshot, time).withFix(fix(time - 120_000))
        assertNull(stale.latitude)
        assertNull(stale.mapsUrl)
        assertEquals("eNB 100000", stale.siteLabel)
    }

    @Test
    fun logSurvivesSavingAndLoading() {
        val list = listOf(
            TowerSighting.from(snapshot, time).withFix(fix(time)).copy(note = "Line 1\nLine \"2\""),
            TowerSighting.from(CellularSnapshot(), time + 1)
        )
        assertEquals(list, TowerLogStore.deserialize(TowerLogStore.serialize(list)))
        assertTrue(TowerLogStore.deserialize("not json").isEmpty())
    }
}
