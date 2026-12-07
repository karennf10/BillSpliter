package com.example.billspliter

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.widget.FrameLayout

class FolderNotchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * resources.displayMetrics.density
        color = Color.parseColor("#18000000")
    }

    private val path = Path()

    init {
        setWillNotDraw(false)
    }

    fun setFolderColor(color: Int) {
        fillPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density

        val r = 24f * density          // Radius sudut membulat
        val stepH = 26f * density      // Tinggi lekukan tab kiri ke bahu kanan
        val tabEnd = w * 0.50f         // Lebar tab kiri atas
        val curveW = 42f * density     // Lebar lengkungan S-curve

        path.reset()
        path.moveTo(0f, r)
        path.quadTo(0f, 0f, r, 0f)
        path.lineTo(tabEnd, 0f)
        path.cubicTo(
            tabEnd + curveW * 0.45f, 0f,
            tabEnd + curveW * 0.55f, stepH,
            tabEnd + curveW, stepH
        )
        path.lineTo(w - r, stepH)
        path.quadTo(w, stepH, w, stepH + r)
        path.lineTo(w, h - r)
        path.quadTo(w, h, w - r, h)
        path.lineTo(r, h)
        path.quadTo(0f, h, 0f, h - r)
        path.close()

        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, borderPaint)
        super.onDraw(canvas)
    }
}