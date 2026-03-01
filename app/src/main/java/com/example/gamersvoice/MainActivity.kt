package com.example.gamersvoice

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val SCREEN_CAPTURE_REQUEST_CODE = 100
    private lateinit var mediaProjectionManager: MediaProjectionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Get the Android "Screen Manager"
        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val startButton = findViewById<Button>(R.id.btn_start)

        startButton.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                // 1. If we can't float, ask for Overlay Permission
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                // 2. If we CAN float, ask for Screen Capture Permission
                startScreenCaptureRequest()
            }
        }
    }

    private fun startScreenCaptureRequest() {
        // This creates the system popup: "Start recording or casting?"
        val captureIntent = mediaProjectionManager.createScreenCaptureIntent()
        startActivityForResult(captureIntent, SCREEN_CAPTURE_REQUEST_CODE)
    }

    // This runs AFTER the user clicks "Start Now" on the popup
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == SCREEN_CAPTURE_REQUEST_CODE) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                // User said YES!
                // We pass the "Result Data" (The Key) to the service so it can take screenshots
                startFloatingService(resultCode, data)
            } else {
                Toast.makeText(this, "Permission Denied! Cannot translate.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startFloatingService(resultCode: Int, data: Intent) {
        val serviceIntent = Intent(this, FloatingWindowService::class.java).apply {
            // PASS THE PERMISSION KEYS TO THE SERVICE
            putExtra("RESULT_CODE", resultCode)
            putExtra("DATA", data)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        finish() // Close the app UI
    }
}