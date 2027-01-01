package com.phantom.wh

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class TriggerService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastShot = 0L
    private val cooldown = 180L

    override fun onServiceConnected() {
        super.onServiceConnected()
        TriggerBridge.service = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        TriggerBridge.service = null
        super.onDestroy()
    }

    fun tapCenter() {
        val now = System.currentTimeMillis()
        if (now - lastShot < cooldown) return
        lastShot = now

        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val y = dm.heightPixels / 2f

        val path = Path().apply { moveTo(x, y); lineTo(x + 1f, y + 1f) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 30))
            .build()
        dispatchGesture(gesture, null, null)
    }
}

object TriggerBridge {
    var service: TriggerService? = null
    fun fire() = service?.tapCenter()
}
