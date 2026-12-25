package com.bandwatch.signal.data

import com.bandwatch.signal.model.CellConnectionRole
import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.util.TowerLookupHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TowerNoteAndGpsTest {

    @Test
    fun buildSiteIdentityGroupsAllSectorsOnSameEnbUnderOneKey() {
        // eNB 535091, sector 151 (B30) vs sector 152 (B66) -> same physical tower key
        val eci151 = (535091L shl 8) or 151L
        val eci152 = (535091L shl 8) or 152L

        val cell1 = CellSnapshot(
            tech = NetworkTech.LTE,
            role = CellConnectionRole.PRIMARY_SERVING,
            isRegistered = true,
            cellId = eci151,
            enbId = 535091,
            sectorId = 151,
            plmn = "310-410"
        )
        val cell2 = CellSnapshot(
            tech = NetworkTech.LTE,
            role = CellConnectionRole.PRIMARY_SERVING,
            isRegistered = true,
            cellId = eci152,
            enbId = 535091,
            sectorId = 152,
            plmn = "310-410"
        )

        val id1 = TowerNoteStore.buildSiteIdentity("310-410", "cricket", cell1)
        val id2 = TowerNoteStore.buildSiteIdentity("310-410", "cricket", cell2)
        assertNotNull(id1)
        assertEquals("310-410:ENB:535091", id1!!.siteKey)
        assertEquals("eNB 535091", id1.siteIdLabel)
        assertEquals(id1.siteKey, id2!!.siteKey)
    }

    @Test
    fun serializeAndDeserializeRoundTripsQuotesAndNewlines() {
        val original = mapOf(
            "310-410:ENB:535091" to TowerNote(
                siteKey = "310-410:ENB:535091",
                siteIdLabel = "eNB 535091",
                plmn = "310-410",
                carrierName = "cricket",
                name = "Home \"Main\" Site",
                note = "AT&T macro\nDoD + C-Band",
                updatedAtMs = 1700000000000L
            )
        )
        val encoded = TowerNoteStore.serialize(original)
        val decoded = TowerNoteStore.deserialize(encoded)
        assertEquals(1, decoded.size)
        val restored = decoded["310-410:ENB:535091"]!!
        assertEquals("Home \"Main\" Site", restored.name)
        assertEquals("AT&T macro\nDoD + C-Band", restored.note)
        assertEquals("eNB 535091", restored.siteIdLabel)
        assertEquals("310-410", restored.plmn)
    }

    @Test
    fun exactCoordinateAndGoogleMapsUrlFormatting() {
        assertEquals("29.760427, -95.369803", TowerLookupHelper.formatCoordinates(29.760427, -95.369803))
        assertEquals(
            "https://maps.google.com/?q=29.760427,-95.369803",
            TowerLookupHelper.buildGoogleMapsUrl(29.760427, -95.369803)
        )
    }
}
