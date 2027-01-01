package com.phantom.wh

import android.content.Context
import android.graphics.*
import android.view.View

class BoxView(ctx: Context) : View(ctx) {
    private var boxes: List<RectF> = emptyList()
    private val paint = Paint().apply {
        color = Color.RED
        style = Paint.Style.STROKE
        strokeWidth = 3f
        isAntiAlias = true
    }

    fun update(b: List<RectF>) {
        boxes = b
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        boxes.forEach { canvas.drawRect(it, paint) }
    }
}
