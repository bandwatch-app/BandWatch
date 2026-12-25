package com.bandwatch.signal.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.bandwatch.signal.model.CellularSnapshot
import com.bandwatch.signal.model.NetworkTech
import com.bandwatch.signal.model.StatusBarIconMode

/**
 * Renders high-contrast monochrome alpha-mask bitmaps for the Android status bar small icon,
 * preferring 5G NR band + RSRP (e.g. n77 / -107) when connected to 5G NR, or LTE band + RSRP
 * (e.g. B66 / -94) on 4G LTE.
 */
object StatusBarIconRenderer {

    private const val ICON_SIZE_PX = 96

    fun createStatusBarBitmap(
        snapshot: CellularSnapshot,
        mode: StatusBarIconMode
    ): Bitmap {
        val (topLine, bottomLine) = resolveIconLines(snapshot, mode)
        return renderTextBitmap(topLine, bottomLine)
    }

    internal fun resolveIconLines(
        snapshot: CellularSnapshot,
        mode: StatusBarIconMode
    ): Pair<String, String?> {
        val targetCell = snapshot.preferredStatusCell
        val targetBandLabel = when {
            targetCell?.band != null -> targetCell.band.label
            targetCell?.tech == NetworkTech.NR -> "5G"
            targetCell?.tech == NetworkTech.LTE -> "LTE"
            else -> snapshot.mode.statusBarTag
        }
        val targetDbm = targetCell?.primarySignalDbm ?: snapshot.displaySignalDbm

        return when (mode) {
            StatusBarIconMode.BAND_DBM -> {
                if (targetDbm != null) {
                    targetBandLabel to targetDbm.toString()
                } else {
                    targetBandLabel to null
                }
            }
            StatusBarIconMode.DBM -> {
                val text = targetDbm?.toString() ?: "--"
                text to null
            }
            StatusBarIconMode.BAND -> {
                targetBandLabel to null
            }
            StatusBarIconMode.MODE -> {
                snapshot.mode.statusBarTag to null
            }
        }
    }

    private fun renderTextBitmap(line1: String, line2: String?): Bitmap {
        val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val cx = ICON_SIZE_PX / 2f
        val maxWidth = ICON_SIZE_PX * 0.96f

        if (line2.isNullOrBlank()) {
            val initialSize = when {
                line1.length <= 2 -> 64f
                line1.length == 3 -> 52f
                line1.length == 4 -> 42f
                else -> 34f
            }
            fitTextSize(paint, line1, initialSize, maxWidth)
            val fm = paint.fontMetrics
            val baseline = ICON_SIZE_PX / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(line1, cx, baseline, paint)
        } else {
            // Stacked 2-line status bar icon (e.g., n77 on top, -107 below)
            fitTextSize(paint, line1, 44f, maxWidth)
            val fm1 = paint.fontMetrics
            val topCenterY = ICON_SIZE_PX * 0.27f
            canvas.drawText(line1, cx, topCenterY - (fm1.ascent + fm1.descent) / 2f, paint)

            fitTextSize(paint, line2, 42f, maxWidth)
            val fm2 = paint.fontMetrics
            val bottomCenterY = ICON_SIZE_PX * 0.75f
            canvas.drawText(line2, cx, bottomCenterY - (fm2.ascent + fm2.descent) / 2f, paint)
        }

        return bitmap
    }

    private fun fitTextSize(paint: Paint, text: String, startSize: Float, maxWidth: Float) {
        var size = startSize
        paint.textSize = size
        while (paint.measureText(text) > maxWidth && size > 18f) {
            size -= 2f
            paint.textSize = size
        }
    }
}
