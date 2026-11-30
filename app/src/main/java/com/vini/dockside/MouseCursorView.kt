package com.vini.dockside

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Ponteiro do Modo Mouse: seta branca com contorno preto. A ponta fica em (0,0) da view. */
class MouseCursorView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Seta desenhada numa grade de 12 x 19.5 e escalada para a view.
        val inset = stroke.strokeWidth / 2f
        val sx = (w - 2 * inset) / 12f
        val sy = (h - 2 * inset) / 19.5f
        fun px(x: Float) = inset + x * sx
        fun py(y: Float) = inset + y * sy
        path.reset()
        path.moveTo(px(0f), py(0f))
        path.lineTo(px(0f), py(16f))
        path.lineTo(px(4f), py(12.5f))
        path.lineTo(px(7f), py(19.5f))
        path.lineTo(px(9.5f), py(18.4f))
        path.lineTo(px(6.5f), py(11.5f))
        path.lineTo(px(12f), py(11.5f))
        path.close()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(path, fill)
        canvas.drawPath(path, stroke)
    }
}
