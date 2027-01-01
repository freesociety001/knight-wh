package com.phantom.wh

import android.app.*
import android.content.*
import android.graphics.*
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.*
import android.os.*
import android.view.*
import androidx.core.app.NotificationCompat

class OverlayService : Service() {
    private lateinit var projection: MediaProjection
    private lateinit var overlay: WindowManager
    private lateinit var view: BoxView
    private var imageReader: ImageReader? = null
    private var lastFrame = 0L

    private val CH = "phantom_wh"
    private val NOTIF = 42

    private val RED_MIN = 170
    private val GREEN_MAX = 90
    private val BLUE_MAX = 90
    private val MIN_AREA = 800
    private val MIN_W = 15
    private val MIN_H = 30

    private val CROSS_HALF = 35
    private val CROSS_MIN_PIXELS = 25

    override fun onCreate() {
        super.onCreate()
        overlay = getSystemService(WindowManager::class.java)
        startForeground(NOTIF, buildNotif())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("code", 0) ?: return START_NOT_STICKY
        val data = intent?.getParcelableExtra<Intent>("data") ?: return START_NOT_STICKY
        projection = (getSystemService(MediaProjectionManager::class.java))
            .getMediaProjection(code, data)
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, Handler(Looper.getMainLooper()))
        setupOverlay()
        startCapture()
        return START_STICKY
    }

    private fun setupOverlay() {
        view = BoxView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        overlay.addView(view, lp)
    }

    private fun startCapture() {
        val dm = resources.displayMetrics
        val ir = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2)
        projection.createVirtualDisplay(
            "wh", dm.widthPixels, dm.heightPixels, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, null
        )
        ir.setOnImageAvailableListener({ reader ->
            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            detectAndDraw(img)
            img.close()
        }, Handler(Looper.getMainLooper()))
        imageReader = ir
    }

    private fun detectAndDraw(img: android.media.Image) {
        val now = System.currentTimeMillis()
        if (now - lastFrame < 60) return
        lastFrame = now

        val plane = img.planes[0]
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val buf = plane.buffer
        val w = img.width
        val h = img.height

        val step = 4
        val gw = w / step
        val gh = h / step
        val mask = BooleanArray(gw * gh)

        for (y in 0 until gh) {
            val row = y * step * rowStride
            for (x in 0 until gw) {
                val i = row + x * step * pixelStride
                if (i + 2 >= buf.capacity()) continue
                val r = buf.get(i).toInt() and 0xFF
                val g = buf.get(i + 1).toInt() and 0xFF
                val b = buf.get(i + 2).toInt() and 0xFF
                if (r > RED_MIN && g < GREEN_MAX && b < BLUE_MAX) {
                    mask[y * gw + x] = true
                }
            }
        }

        val cx = gw / 2
        val cy = gh / 2
        val half = CROSS_HALF / step
        var centerRed = 0
        for (y in (cy - half)..(cy + half)) {
            for (x in (cx - half)..(cx + half)) {
                if (y in 0 until gh && x in 0 until gw && mask[y * gw + x]) centerRed++
            }
        }
        if (centerRed >= CROSS_MIN_PIXELS) {
            TriggerBridge.fire()
        }

        val visited = BooleanArray(gw * gh)
        val boxes = ArrayList<RectF>()
        val stack = ArrayList<Int>()

        for (idx in mask.indices) {
            if (!mask[idx] || visited[idx]) continue
            stack.clear()
            stack.add(idx)
            visited[idx] = true

            var minX = gw; var minY = gh; var maxX = 0; var maxY = 0
            var area = 0

            while (stack.isNotEmpty()) {
                val cur = stack.removeAt(stack.size - 1)
                val x = cur % gw
                val y = cur / gw
                area++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                if (x > 0 && mask[cur - 1] && !visited[cur - 1]) { visited[cur - 1] = true; stack.add(cur - 1) }
                if (x < gw - 1 && mask[cur + 1] && !visited[cur + 1]) { visited[cur + 1] = true; stack.add(cur + 1) }
                if (y > 0 && mask[cur - gw] && !visited[cur - gw]) { visited[cur - gw] = true; stack.add(cur - gw) }
                if (y < gh - 1 && mask[cur + gw] && !visited[cur + gw]) { visited[cur + gw] = true; stack.add(cur + gw) }
            }

            val realArea = area * step * step
            val realW = (maxX - minX) * step
            val realH = (maxY - minY) * step

            if (realArea >= MIN_AREA && realW >= MIN_W && realH >= MIN_H) {
                boxes.add(RectF(
                    minX * step.toFloat(),
                    minY * step.toFloat(),
                    maxX * step.toFloat(),
                    maxY * step.toFloat()
                ))
            }
        }

        view.update(boxes)
    }

    private fun buildNotif(): Notification {
        val ch = NotificationChannel(CH, "wh", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NotificationManager::class.java)).createNotificationChannel(ch)
        return NotificationCompat.Builder(this, CH)
            .setContentTitle("phantom")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
    }

    override fun onDestroy() {
        imageReader?.close()
        projection.stop()
        overlay.removeView(view)
        super.onDestroy()
    }

    override fun onBind(i: Intent?): IBinder? = null
}
