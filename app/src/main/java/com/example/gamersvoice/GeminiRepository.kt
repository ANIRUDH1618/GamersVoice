package com.example.gamersvoice

import android.util.Log
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GeminiRepository {

    // ⚠️ KEEP YOUR KEY (It works!)
    private val API_KEY = "AIzaSyArPyRCxN1ZYlO4FLp4EXc4U_KXOjmA1Ng"

    // 🚀 NEW MODEL: Gemma-3-4b-it (The "Fast" Version)
    // - 12b was "Overloaded" (too heavy).
    // - 4b is lighter, faster, and has the same 14,400/day limit.
    private val URL = "https://generativelanguage.googleapis.com/v1beta/models/gemma-3-4b-it:generateContent"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun translate(text: String, callback: (String) -> Unit) {
        val prompt = "Translate this to English (slang ok, no explanation): $text"

        // 1. Manually build JSON
        val jsonBody = JSONObject()
        val contentsArray = JSONArray()
        val contentObject = JSONObject()
        val partsArray = JSONArray()
        val partObject = JSONObject()

        try {
            partObject.put("text", prompt)
            partsArray.put(partObject)
            contentObject.put("parts", partsArray)
            contentsArray.put(contentObject)
            jsonBody.put("contents", contentsArray)
        } catch (e: Exception) {
            callback("[JSON Error]")
            return
        }

        // Universal Syntax
        val mediaType = MediaType.parse("application/json; charset=utf-8")
        val requestBody = RequestBody.create(mediaType, jsonBody.toString())

        val request = Request.Builder()
            .url("$URL?key=${API_KEY.trim()}")
            .post(requestBody)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("GeminiFail", "Network Error: ${e.message}")
                callback("[Net Error: ${e.message}]")
            }

            override fun onResponse(call: Call, response: Response) {
                val responseData = response.body()?.string() ?: ""

                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(responseData)
                        val candidates = json.optJSONArray("candidates")
                        if (candidates != null && candidates.length() > 0) {
                            val content = candidates.getJSONObject(0).optJSONObject("content")
                            val parts = content?.optJSONArray("parts")
                            var translated = parts?.getJSONObject(0)?.optString("text") ?: text

                            // Cleanup: Gemma sometimes adds "Input:" or "Output:"
                            translated = translated.replace(Regex("^(Output:|Translation:|Answer:)\\s*", RegexOption.IGNORE_CASE), "")

                            callback(translated.trim())
                        } else {
                            callback("")
                        }
                    } catch (e: Exception) {
                        callback("[Parse Error]")
                    }
                } else {
                    val code = response.code()
                    // If this one is ALSO overloaded (503), we will know immediately.
                    try {
                        val json = JSONObject(responseData)
                        val msg = json.optJSONObject("error")?.optString("message") ?: "Unknown"
                        callback("[$code: $msg]")
                    } catch (e: Exception) {
                        callback("[Error $code]")
                    }
                }
            }
        })
    }
}