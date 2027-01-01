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
    private val RED_MIN = 100
    private val GREEN_MAX = 140
    private val BLUE_MAX = 140
    private val MIN_AREA = 400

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
        if (now - lastFrame < 120) return
        lastFrame = now

        val plane = img.planes[0]
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val buf = plane.buffer
        val w = img.width
        val h = img.height

        val step = 4
        var minX = w; var minY = h; var maxX = 0; var maxY = 0
        var count = 0

        for (y in 0 until h step step) {
            val row = y * rowStride
            for (x in 0 until w step step) {
                val i = row + x * pixelStride
                if (i + 2 >= buf.capacity()) continue
                val r = buf.get(i).toInt() and 0xFF
                val g = buf.get(i + 1).toInt() and 0xFF
                val b = buf.get(i + 2).toInt() and 0xFF
                if (r > RED_MIN && g < GREEN_MAX && b < BLUE_MAX) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
            }
        }

        if (count > MIN_AREA / (step * step)) {
            view.update(listOf(RectF(
                minX.toFloat(), minY.toFloat(),
                maxX.toFloat(), maxY.toFloat()
            )))
        } else {
            view.update(emptyList())
        }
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
