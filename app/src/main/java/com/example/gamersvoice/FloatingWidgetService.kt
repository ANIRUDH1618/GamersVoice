package com.example.gamersvoice

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.method.ScrollingMovementMethod
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
// FIX: Correct Imports to resolve "Unresolved Reference"
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FloatingWindowService : Service() {

    private lateinit var windowManager: WindowManager

    // WINDOWS
    private lateinit var scannerView: FrameLayout
    private lateinit var scannerParams: WindowManager.LayoutParams
    private var scannerWidth = 600; private var scannerHeight = 300
    private var scannerX = 50; private var scannerY = 300

    private lateinit var translatorView: LinearLayout
    private lateinit var translatorParams: WindowManager.LayoutParams
    private lateinit var resultTextView: TextView
    private lateinit var scanToggle: TextView
    private lateinit var titleBar: TextView
    private var transWidth = 600; private var transHeight = 500
    private var transX = 50; private var transY = 700

    private lateinit var bubbleView: FrameLayout
    private lateinit var bubbleParams: WindowManager.LayoutParams

    // SYSTEM
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var screenWidth = 0; private var screenHeight = 0; private var screenDensity = 0
    private var isOverlayOpen = false

    // LOGIC
    private val chatProcessor = ChatProcessor()
    // FIX: Correct Client Initialization
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    // We removed the "Loop" handler because we are doing Manual Scan now
    private val uiHandler = Handler(Looper.getMainLooper())

    companion object {
        const val MODE_NONE = 0; const val MODE_MOVE = 1; const val MODE_RESIZE = 2
        const val ACTION_STOP = "STOP_SERVICE"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, createNotification())

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi

        setupBubble()
        setupScannerWindow()
        setupTranslatorWindow()
        windowManager.addView(bubbleView, bubbleParams)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent != null) {
            val resultCode = intent.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED)
            val data = intent.getParcelableExtra<Intent>("DATA")
            if (resultCode == Activity.RESULT_OK && data != null) {
                val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjection = mpManager.getMediaProjection(resultCode, data)
                mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() {
                        super.onStop()
                        mediaProjection = null
                        virtualDisplay?.release()
                    }
                }, null)
                setupVirtualDisplay()
                Toast.makeText(this, "✅ HUD Ready", Toast.LENGTH_SHORT).show()
            }
        }
        return START_NOT_STICKY
    }

    private fun setupVirtualDisplay() {
        if (screenWidth <= 0) return
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "ScreenCapture", screenWidth, screenHeight, screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    // --- NEW LOGIC: SINGLE CAPTURE ---
    private fun performSingleScan() {
        if (mediaProjection == null || imageReader == null) {
            Toast.makeText(this, "⚠️ Service not ready", Toast.LENGTH_SHORT).show()
            return
        }

        // 1. UI Feedback: Disable button
        scanToggle.text = "⏳ Scanning..."
        scanToggle.setTextColor(Color.YELLOW)
        val bg = GradientDrawable(); bg.setStroke(2, Color.YELLOW); bg.cornerRadius = 10f
        scanToggle.background = bg
        scanToggle.isEnabled = false

        try {
            val image = imageReader?.acquireLatestImage()
            if (image != null) {
                val planes = image.planes
                val buffer = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * screenWidth

                val bitmap = Bitmap.createBitmap(screenWidth + rowPadding / pixelStride, screenHeight, Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(buffer)
                image.close()

                // Calculate Crop Area from Scanner Window
                val location = IntArray(2)
                scannerView.getLocationOnScreen(location)
                val trueX = location[0]; val trueY = location[1]
                val trueW = scannerView.width; val trueH = scannerView.height

                val finalX = trueX.coerceIn(0, bitmap.width - 1)
                val finalY = trueY.coerceIn(0, bitmap.height - 1)
                val finalW = trueW.coerceAtMost(bitmap.width - finalX)
                val finalH = trueH.coerceAtMost(bitmap.height - finalY)

                if (finalW > 10 && finalH > 10) {
                    val croppedBitmap = Bitmap.createBitmap(bitmap, finalX, finalY, finalW, finalH)
                    val inputImage = InputImage.fromBitmap(croppedBitmap, 0)

                    recognizer.process(inputImage)
                        .addOnSuccessListener { visionText ->
                            chatProcessor.processAndTranslate(visionText, bitmap.width) { translatedText ->
                                updateHistoryUI(translatedText)
                            }
                        }
                        .addOnFailureListener {
                            resetButton()
                            Toast.makeText(this, "No Text Found", Toast.LENGTH_SHORT).show()
                        }
                } else {
                    resetButton()
                }
            } else {
                // If screen didn't update, retry once quickly
                uiHandler.postDelayed({ performSingleScan() }, 300)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            resetButton()
        }
    }

    // --- NEW LOGIC: HISTORY UI ---
    private fun updateHistoryUI(newText: String) {
        uiHandler.post {
            resetButton()

            if (newText.isNotBlank()) {
                val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                val currentText = resultTextView.text.toString()

                // Append logic: Add new line + timestamp
                val entry = "\n[$time] $newText\n----------------"

                if (currentText.contains("Translation Area...")) {
                    resultTextView.text = entry.trim()
                } else {
                    resultTextView.append(entry)
                }

                // Auto Scroll Logic
                resultTextView.post {
                    val scrollAmount = resultTextView.layout.getLineTop(resultTextView.lineCount) - resultTextView.height
                    if (scrollAmount > 0) {
                        resultTextView.scrollTo(0, scrollAmount)
                    }
                }
            }
        }
    }

    private fun resetButton() {
        uiHandler.post {
            scanToggle.text = "▶ SCAN NOW"
            scanToggle.setTextColor(Color.CYAN)
            val bg = GradientDrawable(); bg.setStroke(2, Color.CYAN); bg.cornerRadius = 10f
            scanToggle.background = bg
            scanToggle.isEnabled = true
        }
    }

    // --- UI SETUP (Original Manual Code) ---
    private fun setupScannerWindow() {
        scannerView = FrameLayout(this)
        val border = GradientDrawable(); border.setStroke(6, Color.RED); border.setColor(Color.TRANSPARENT)
        scannerView.background = border
        val handle = View(this); handle.setBackgroundColor(Color.RED)
        val handleParams = FrameLayout.LayoutParams(60, 60); handleParams.gravity = Gravity.BOTTOM or Gravity.END
        scannerView.addView(handle, handleParams)
        scannerView.setOnTouchListener(createTouchListener(true))
    }

    private fun setupTranslatorWindow() {
        translatorView = LinearLayout(this); translatorView.orientation = LinearLayout.VERTICAL
        translatorView.setBackgroundColor(Color.parseColor("#CC000000"))

        titleBar = TextView(this); titleBar.text = "::: MOVE :::"; titleBar.textSize = 10f
        titleBar.setTextColor(Color.LTGRAY); titleBar.gravity = Gravity.CENTER
        titleBar.setBackgroundColor(Color.parseColor("#444444")); titleBar.setPadding(0, 15, 0, 15)
        titleBar.setOnTouchListener(createTouchListener(false, forceMove = true))
        translatorView.addView(titleBar)

        val body = LinearLayout(this); body.orientation = LinearLayout.VERTICAL; body.setPadding(20, 10, 20, 20)

        val closeBtn = TextView(this); closeBtn.text = "❌ Minimize"; closeBtn.setTextColor(Color.WHITE)
        closeBtn.textSize = 12f; closeBtn.gravity = Gravity.END
        closeBtn.setOnClickListener { hideOverlay() }
        body.addView(closeBtn)

        resultTextView = TextView(this); resultTextView.text = "Translation Area..."; resultTextView.setTextColor(Color.WHITE)
        resultTextView.textSize = 14f; resultTextView.movementMethod = ScrollingMovementMethod()
        body.addView(resultTextView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // BUTTON SETUP
        scanToggle = TextView(this); scanToggle.text = "▶ SCAN NOW"; scanToggle.setTextColor(Color.CYAN)
        scanToggle.gravity = Gravity.CENTER; scanToggle.setPadding(20, 10, 20, 10)
        val bg = GradientDrawable(); bg.setStroke(2, Color.CYAN); bg.cornerRadius = 10f
        scanToggle.background = bg
        // NEW CLICK LISTENER
        scanToggle.setOnClickListener { performSingleScan() }

        body.addView(scanToggle)

        val handle = View(this); handle.setBackgroundColor(Color.CYAN)
        val handleParams = LinearLayout.LayoutParams(60, 60); handleParams.gravity = Gravity.END; handleParams.topMargin = 10
        body.addView(handle, handleParams)
        handle.setOnTouchListener(createTouchListener(false, forceResize = true))

        translatorView.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
    }

    private fun createTouchListener(isScanner: Boolean, forceMove: Boolean = false, forceResize: Boolean = false): View.OnTouchListener {
        return object : View.OnTouchListener {
            var initialX = 0; var initialY = 0; var initialW = 0; var initialH = 0
            var touchX = 0f; var touchY = 0f; var mode = MODE_NONE

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val params = if (isScanner) scannerParams else translatorParams
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x; initialY = params.y; initialW = params.width; initialH = params.height
                        touchX = event.rawX; touchY = event.rawY
                        mode = if (forceResize) MODE_RESIZE else if (forceMove) MODE_MOVE else if (isScanner && (event.x > params.width - 80 && event.y > params.height - 80)) MODE_RESIZE else MODE_MOVE
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt(); val dy = (event.rawY - touchY).toInt()
                        if (mode == MODE_MOVE) {
                            params.x = initialX + dx; params.y = initialY + dy
                            if (isScanner) { scannerX = params.x; scannerY = params.y } else { transX = params.x; transY = params.y }
                        } else if (mode == MODE_RESIZE) {
                            params.width = (initialW + dx).coerceAtLeast(200); params.height = (initialH + dy).coerceAtLeast(200)
                            if (isScanner) { scannerWidth = params.width; scannerHeight = params.height } else { transWidth = params.width; transHeight = params.height }
                        }
                        windowManager.updateViewLayout(if (isScanner) scannerView else translatorView, params)
                        return true
                    }
                }
                return false
            }
        }
    }

    private fun setupBubble() {
        bubbleView = FrameLayout(this)
        val icon = TextView(this); icon.text = "G"; icon.textSize = 20f; icon.setTextColor(Color.WHITE); icon.gravity = Gravity.CENTER
        val shape = GradientDrawable(); shape.shape = GradientDrawable.OVAL; shape.setColor(Color.BLACK); shape.setStroke(4, Color.CYAN)
        icon.background = shape
        bubbleView.addView(icon, FrameLayout.LayoutParams(140, 140))
        bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        )
        bubbleParams.gravity = Gravity.TOP or Gravity.START; bubbleParams.x = 0; bubbleParams.y = 300
        icon.setOnClickListener { showOverlay() }
    }

    private fun showOverlay() {
        if (isOverlayOpen) return
        scannerParams = WindowManager.LayoutParams(scannerWidth, scannerHeight, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT); scannerParams.gravity = Gravity.TOP or Gravity.START; scannerParams.x = scannerX; scannerParams.y = scannerY
        windowManager.addView(scannerView, scannerParams)
        translatorParams = WindowManager.LayoutParams(transWidth, transHeight, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT); translatorParams.gravity = Gravity.TOP or Gravity.START; translatorParams.x = transX; translatorParams.y = transY
        windowManager.addView(translatorView, translatorParams)
        windowManager.removeView(bubbleView); isOverlayOpen = true
    }

    private fun hideOverlay() {
        if (!isOverlayOpen) return
        // No loop to stop, just hide windows
        windowManager.removeView(scannerView); windowManager.removeView(translatorView)
        windowManager.addView(bubbleView, bubbleParams); isOverlayOpen = false
    }

    private fun createNotificationChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = NotificationChannel("overlay_channel", "Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val stopIntent = Intent(this, FloatingWindowService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE)

        val builder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) Notification.Builder(this, "overlay_channel") else Notification.Builder(this)
        return builder.setContentTitle("GamersVoice Running")
            .setSmallIcon(R.mipmap.ic_launcher)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop App", stopPendingIntent)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { if (isOverlayOpen) { windowManager.removeView(scannerView); windowManager.removeView(translatorView) }
            if (::bubbleView.isInitialized) windowManager.removeView(bubbleView)
        } catch (e: Exception) {}
    }
}