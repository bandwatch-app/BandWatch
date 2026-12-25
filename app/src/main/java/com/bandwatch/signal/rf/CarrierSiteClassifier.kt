package com.bandwatch.signal.rf

import com.bandwatch.signal.model.CellSnapshot
import com.bandwatch.signal.model.NetworkTech

data class SiteClassification(
    val badge: String,
    val detail: String
)

/**
 * Heuristic site-type classifier for AT&T Mobility / Cricket (310-410) and FirstNet (313-100)
 * based on AT&T's LTE eNB ID and Sector ID numbering conventions.
 */
object CarrierSiteClassifier {

    private val attPlmns = setOf(
        "310-410",
        "313-100",
        "310-150",
        "310-170",
        "310-280"
    )

    // Well-known AT&T indoor DAS / picocell LTE sector IDs (malls, stadiums, venues, campuses)
    private val attIdasSectors = setOf(126, 127, 128, 132, 133, 134, 140, 141, 142)

    // Classic AT&T oDAS / venue DAS LTE sector groups (B5: 84-86, B2: 92-94, B12: 100-102, B4/66: 108-110)
    private val attDasSectors = setOf(84, 85, 86, 92, 93, 94, 100, 101, 102, 108, 109, 110)

    // Classic AT&T Small Cell / CRAN LTE sector IDs (e.g. SC1: 99/107/115, SC2: 35/36/42/49, SC3: 63/64/189-191)
    private val attSmallCellSectors = setOf(35, 36, 42, 43, 49, 50, 63, 64, 99, 107, 115, 189, 190, 191)

    fun classify(plmn: String?, cells: List<CellSnapshot>): SiteClassification? {
        val effectivePlmn = plmn ?: cells.firstNotNullOfOrNull { it.plmn } ?: return null
        if (effectivePlmn !in attPlmns) return null

        val lteCells = cells.filter { it.tech == NetworkTech.LTE }
        if (lteCells.isEmpty()) return null

        for (cell in lteCells) {
            val enb = cell.enbId
            val sector = cell.sectorId

            // 1. Nationwide AT&T indoor metrocells (eNB >= 1,000,000)
            if (enb != null && enb >= 1_000_000) {
                return SiteClassification(
                    badge = "ATT Metro",
                    detail = "AT&T Indoor Metrocell (eNB $enb)"
                )
            }

            // 2. Nationwide AT&T Cell Booster / femtocells (eNB 95xxxx)
            if (enb != null && enb in 950_000..959_999) {
                return SiteClassification(
                    badge = "ATT Femto",
                    detail = "AT&T Cell Booster / Femtocell (eNB $enb)"
                )
            }

            // 3. AT&T Indoor DAS / Picocell sector IDs
            if (sector != null && sector in attIdasSectors) {
                return SiteClassification(
                    badge = "ATT iDAS",
                    detail = "AT&T Indoor DAS (Sector $sector)"
                )
            }

            // 4. AT&T Small Cell sector IDs
            if (sector != null && sector in attSmallCellSectors) {
                return SiteClassification(
                    badge = "ATT SC",
                    detail = "AT&T Small Cell (Sector $sector)"
                )
            }

            // 5. AT&T LAA Band 46 (almost exclusively small cells / DAS)
            if (cell.band?.number == 46) {
                return SiteClassification(
                    badge = "ATT SC",
                    detail = "AT&T Small Cell / LAA (Band 46)"
                )
            }

            // 6. AT&T DAS sector groups
            if (sector != null && sector in attDasSectors) {
                return SiteClassification(
                    badge = "ATT DAS",
                    detail = "AT&T DAS (Sector $sector)"
                )
            }

            // 7. AT&T 6-digit eNB middle digits 66xx–69xx (common small cell / CRAN allocation)
            if (enb != null && enb in 100_000..949_999) {
                val middleTwo = (enb / 100) % 100
                if (middleTwo in 66..69) {
                    return SiteClassification(
                        badge = "ATT SC",
                        detail = "AT&T Small Cell / CRAN (eNB $enb)"
                    )
                }
            }
        }

        return null
    }
}
