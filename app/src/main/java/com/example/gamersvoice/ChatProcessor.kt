package com.example.gamersvoice

import com.google.mlkit.vision.text.Text
import java.util.Collections

class ChatProcessor {

    private val geminiRepo = GeminiRepository()
    private val sb = StringBuilder()

    // Ignore words from your own UI
    private val UI_NOISE = listOf("STOP", "START", "SCAN", "Translation Area", "Minimize")

    fun processAndTranslate(visionText: Text, screenWidth: Int, callback: (String) -> Unit) {
        val blocks = ArrayList<Text.TextBlock>(visionText.textBlocks)
        try {
            Collections.sort(blocks) { b1, b2 -> (b1.boundingBox?.top ?: 0).compareTo(b2.boundingBox?.top ?: 0) }
        } catch (e: Exception) {}

        sb.setLength(0)

        for (block in blocks) {
            var text = block.text.trim()

            // Remove "STOP" or "SCAN" if the OCR accidentally read the button
            for (noise in UI_NOISE) {
                text = text.replace(noise, "", ignoreCase = true)
            }

            if (text.length > 2 && !text.matches(Regex(".*\\d{1,2}:\\d{2}.*"))) {
                sb.append(text).append("\n")
            }
        }

        val cleanText = sb.toString().trim()
        if (cleanText.isEmpty()) { callback(""); return }

        geminiRepo.translate(cleanText) { translatedResult ->
            callback(translatedResult)
        }
    }
}