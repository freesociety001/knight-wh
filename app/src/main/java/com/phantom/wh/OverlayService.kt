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
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OverlayService : Service() {
    private lateinit var projection: MediaProjection
    private lateinit var overlay: WindowManager
    private lateinit var view: BoxView
    private lateinit var interp: Interpreter
    private var imageReader: ImageReader? = null

    private val CH = "phantom_wh"
    private val NOTIF = 42
    private val INPUT = 320
    private val THRESH = 0.45f

    override fun onCreate() {
        super.onCreate()
        overlay = getSystemService(WindowManager::class.java)
        interp = Interpreter(loadModel("standoff2_enemy.tflite"))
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
        val scaled = Bitmap.createScaledBitmap(bmp, INPUT, INPUT, true)
        val buf = ByteBuffer.allocateDirect(INPUT * INPUT * 3).order(ByteOrder.nativeOrder())
        val px = IntArray(INPUT * INPUT)
        scaled.getPixels(px, 0, INPUT, 0, 0, INPUT, INPUT)
        for (p in px) {
            buf.put((p shr 16 and 0xFF).toByte())
            buf.put((p shr 8 and 0xFF).toByte())
            buf.put((p and 0xFF).toByte())
        }
        buf.rewind()
        val out = Array(1) { Array(20) { FloatArray(5) } }
        interp.run(buf, out)
        val boxes = out[0].filter { it[4] > THRESH }.map {
            val sx = img.width.toFloat() / INPUT
            val sy = img.height.toFloat() / INPUT
            RectF(it[0] * sx, it[1] * sy, it[2] * sx, it[3] * sy)
        }
        view.update(boxes)
    }

    private fun loadModel(name: String): ByteBuffer {
        val bytes = assets.open(name).use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply {
            put(bytes); rewind()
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
