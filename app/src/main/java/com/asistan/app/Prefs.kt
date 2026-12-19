package com.asistan.app

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    val sp: SharedPreferences = context.getSharedPreferences("asistan", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = sp.getString("baseUrl", "https://api.groq.com/openai/v1") ?: "https://api.groq.com/openai/v1"
        set(v) = sp.edit().putString("baseUrl", v).apply()

    var apiKey: String
        get() = sp.getString("apiKey", "") ?: ""
        set(v) = sp.edit().putString("apiKey", v).apply()

    var model: String
        get() = sp.getString("model", "openai/gpt-oss-120b") ?: "openai/gpt-oss-120b"
        set(v) = sp.edit().putString("model", v).apply()

    var autoReply: Boolean
        get() = sp.getBoolean("autoReply", false)
        set(v) = sp.edit().putBoolean("autoReply", v).apply()

    var speakReplies: Boolean
        get() = sp.getBoolean("speakReplies", true)
        set(v) = sp.edit().putBoolean("speakReplies", v).apply()

    var userName: String
        get() = sp.getString("userName", "") ?: ""
        set(v) = sp.edit().putString("userName", v).apply()

    /** Yapay zekâ telefonda mı çalışsın (dışarıdan servis olmadan)? */
    var localMode: Boolean
        get() = sp.getBoolean("localMode", false)
        set(v) = sp.edit().putBoolean("localMode", v).apply()

    /** Seçilen yerel model dosyasının tam yolu (.task). */
    var localModelPath: String
        get() = sp.getString("localModelPath", "") ?: ""
        set(v) = sp.edit().putString("localModelPath", v).apply()

    /** Yerel modelin sohbet şablonu: qwen (ChatML), gemma, llama veya plain. */
    var localTemplate: String
        get() = sp.getString("localTemplate", "qwen") ?: "qwen"
        set(v) = sp.edit().putString("localTemplate", v).apply()

    /** Önceki çökmeden kalan bilgi (bir kez gösterilip silinir). */
    var lastCrashInfo: String
        get() = sp.getString("lastCrashInfo", "") ?: ""
        set(v) = sp.edit().putString("lastCrashInfo", v).apply()

    var modelUrl: String
        get() = sp.getString("modelUrl", "") ?: ""
        set(v) = sp.edit().putString("modelUrl", v).apply()

    var hfToken: String
        get() = sp.getString("hfToken", "") ?: ""
        set(v) = sp.edit().putString("hfToken", v).apply()

    /** İlk açılış karşılama mesajı gösterildi mi? */
    var welcomeShown: Boolean
        get() = sp.getBoolean("welcomeShown", false)
        set(v) = sp.edit().putBoolean("welcomeShown", v).apply()

    /** Kod isteklerinde kullanılacak model (boşsa normal model). */
    var codeModel: String
        get() = sp.getString("codeModel", "") ?: ""
        set(v) = sp.edit().putString("codeModel", v).apply()

    /** Numaralar 0 ile başlıyorsa eklenecek ülke kodu (Türkiye: 90). */
    var countryCode: String
        get() = sp.getString("countryCode", "90") ?: "90"
        set(v) = sp.edit().putString("countryCode", v).apply()

    /** Mesaj/SMS/arama göndermeden önce kullanıcıdan onay iste. */
    var confirmActions: Boolean
        get() = sp.getBoolean("confirmActions", true)
        set(v) = sp.edit().putBoolean("confirmActions", v).apply()

    /** Cevaptan sonra otomatik tekrar dinle (sürekli sohbet). */
    var continuous: Boolean
        get() = sp.getBoolean("continuous", true)
        set(v) = sp.edit().putBoolean("continuous", v).apply()

    var faceX: Int
        get() = sp.getInt("faceX", -1)
        set(v) = sp.edit().putInt("faceX", v).apply()

    var faceY: Int
        get() = sp.getInt("faceY", -1)
        set(v) = sp.edit().putInt("faceY", v).apply()

    /** Boştaki (küçük) yüz boyutu. */
    var faceSizeDp: Int
        get() = sp.getInt("faceSizeDp", 76)
        set(v) = sp.edit().putInt("faceSizeDp", v).apply()

    /** Konuşurken/dinlerken (büyük) yüz boyutu. */
    var faceBigDp: Int
        get() = sp.getInt("faceBigDp", 170)
        set(v) = sp.edit().putInt("faceBigDp", v).apply()
}
