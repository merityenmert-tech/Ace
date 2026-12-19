package com.asistan.app

/**
 * Riskli işlemler (mesaj/SMS gönderme, arama yapma) öncesi kullanıcıdan onay alır.
 * Onay arayüzünü ekrandaki yüz (FaceService) ya da ana ekran (MainActivity) sağlar.
 */
object Confirmer {
    @Volatile
    var handler: (suspend (String) -> Boolean)? = null

    suspend fun confirm(question: String): Boolean = handler?.invoke(question) ?: false
}
