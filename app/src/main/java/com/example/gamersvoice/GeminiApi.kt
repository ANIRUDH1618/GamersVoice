package com.example.gamersvoice

import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Query

interface GeminiApi {
    // FIX: Using "v1beta" + "gemini-1.5-flash".
    // This combination is the only one guaranteed to work with a fresh AI Studio key.
    @POST("https://generativelanguage.googleapis.com/v1beta/models/gemma-3-4b-it:generateContent")
    fun generateContent(
        @Query("key") apiKey: String,
        @Body request: GeminiRequest
    ): Call<GeminiResponse>
}

// --- DATA CLASSES (Do not change) ---
data class GeminiRequest(val contents: List<Content>)
data class Content(val parts: List<Part>)
data class Part(val text: String)
data class GeminiResponse(val candidates: List<Candidate>?)
data class Candidate(val content: Content?, val finishReason: String?)