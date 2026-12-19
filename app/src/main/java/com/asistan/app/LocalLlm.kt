package com.asistan.app

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Telefonda çalışan yerel dil modeli (MediaPipe LLM Inference).
 * Model dosyası (.task) cihazda durur; çıkarım tamamen cihazda yapılır.
 *
 * MediaPipe iş parçacığı güvenli değildir: yükleme ve üretim aynı tek iş
 * parçacığında yapılır.
 */
class LocalLlm(private val ctx: Context, private val prefs: Prefs) {

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "local-llm") }
    private val dispatcher = executor.asCoroutineDispatcher()

    @Volatile
    private var inference: LlmInference? = null

    @Volatile
    private var loadedPath: String? = null

    fun isAvailable(): Boolean {
        val p = prefs.localModelPath
        return p.isNotBlank() && File(p).exists()
    }

    /** Sadece [dispatcher] iş parçacığından çağrılmalı. */
    private fun ensureLoaded(): LlmInference? {
        val path = prefs.localModelPath
        if (path.isBlank() || !File(path).exists()) return null
        inference?.let { if (loadedPath == path) return it }
        try {
            inference?.close()
        } catch (_: Exception) {
        }
        return try {
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(path)
                .setMaxTokens(1024)
                .setMaxTopK(40)
                .setMaxNumImages(0)
                .setPreferredBackend(LlmInference.Backend.CPU)
                .build()
            val created = LlmInference.createFromOptions(ctx, options)
            inference = created
            loadedPath = path
            created
        } catch (t: Throwable) {
            CrashLog.record(ctx, "Model yüklenemedi", t)
            inference = null
            loadedPath = null
            null
        }
    }

    suspend fun generate(prompt: String): String = withContext(dispatcher) {
        try {
            CrashLog.breadcrumb(ctx, "model yükleniyor")
            val inf = ensureLoaded()
                ?: return@withContext "Yerel model yüklenemedi. Ayarlar'dan geçerli bir .task model dosyası seç."
            CrashLog.breadcrumb(ctx, "model yüklendi")

            // Bağlamı aşmamak için istemi kaba token bütçesine sığdır.
            var input = prompt
            try {
                CrashLog.breadcrumb(ctx, "token sayımı")
                var tokens = inf.sizeInTokens(input)
                while (tokens > 850 && input.length > 400) {
                    input = input.substring(0, (input.length * 0.85).toInt())
                    tokens = inf.sizeInTokens(input)
                }
            } catch (_: Exception) {
            }

            CrashLog.breadcrumb(ctx, "üretim başladı (${input.length} karakter)")
            val out = inf.generateResponse(input).trim()
            CrashLog.breadcrumb(ctx, "üretim tamam")
            out
        } catch (t: Throwable) {
            CrashLog.record(ctx, "Yerel model hatası", t)
            "Yerel model hatası: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    fun close() {
        try {
            inference?.close()
        } catch (_: Exception) {
        }
        inference = null
        loadedPath = null
    }
}
