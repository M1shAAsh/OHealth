package com.openhealth

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.toColorInt
import java.util.Locale

class StepsChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var records: List<DailyStepsRecord> = emptyList()
    private val dailyGoal = 6000

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#26FFFFFF".toColorInt()
        style = Paint.Style.FILL
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#FF4CAF50".toColorInt()
        style = Paint.Style.FILL
    }
    private val goalReachedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#FF00E676".toColorInt()
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#B3FFFFFF".toColorInt()
        textAlign = Paint.Align.CENTER
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#FFFFFFFF".toColorInt()
        textAlign = Paint.Align.CENTER
    }
    private val goalLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = "#4D81C784".toColorInt()
        strokeWidth = 2f
    }

    private val barRect = RectF()

    fun setData(data: List<DailyStepsRecord>) {
        records = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (records.isEmpty()) return

        val density = resources.displayMetrics.density
        labelPaint.textSize = 11f * density
        valuePaint.textSize = 10f * density

        val topPad = 20f * density
        val bottomPad = 22f * density
        val chartHeight = (height - topPad - bottomPad).coerceAtLeast(10f)
        val count = records.size
        val slotWidth = width.toFloat() / count
        val barWidth = (slotWidth * 0.42f).coerceAtMost(24f * density)
        val cornerRadius = barWidth / 2f

        val maxVal = maxOf(dailyGoal, records.maxOfOrNull { it.steps } ?: dailyGoal).toFloat()

        val goalY = topPad + chartHeight * (1f - (dailyGoal / maxVal))
        canvas.drawLine(8f * density, goalY, width - 8f * density, goalY, goalLinePaint)

        for (i in 0 until count) {
            val item = records[i]
            val cx = slotWidth * i + slotWidth / 2f
            val left = cx - barWidth / 2f
            val right = cx + barWidth / 2f
            val bottom = topPad + chartHeight

            barRect.set(left, topPad, right, bottom)
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, trackPaint)

            if (item.steps > 0) {
                val ratio = (item.steps / maxVal).coerceIn(0.05f, 1f)
                val barTop = bottom - chartHeight * ratio
                barRect.set(left, barTop, right, bottom)
                val paint = if (item.steps >= dailyGoal) goalReachedPaint else barPaint
                canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, paint)

                val valStr = if (item.steps >= 1000) {
                    String.format(Locale.US, "%.1fk", item.steps / 1000f)
                } else {
                    item.steps.toString()
                }
                canvas.drawText(valStr, cx, barTop - 5f * density, valuePaint)
            }

            canvas.drawText(item.steps.toString(), cx, height - 5f * density, labelPaint)
        }
    }
}
