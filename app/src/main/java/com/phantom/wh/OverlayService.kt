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

    private val CH = "phantom_wh"
    private val NOTIF = 42
    private val RED_MIN = 140      // R канал минимум
    private val GREEN_MAX = 100    // G максимум
    private val BLUE_MAX = 100     // B максимум
    private val MIN_AREA = 400     // минимальная площадь пятна в пикселях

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
        val plane = img.planes[0]
        val bmp = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(plane.buffer)

        // downsample для скорости: 1/4 размера
        val w = bmp.width / 4
        val h = bmp.height / 4
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)

        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)

        // ищем красные пиксели, собираем bounding box
        var minX = w; var minY = h; var maxX = 0; var maxY = 0
        var count = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val p = px[y * w + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (r > RED_MIN && g < GREEN_MAX && b < BLUE_MAX) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    count++
                }
            }
        }

        if (count > MIN_AREA) {
            val scale = 4f
            view.update(listOf(RectF(
                minX * scale, minY * scale,
                maxX * scale, maxY * scale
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
