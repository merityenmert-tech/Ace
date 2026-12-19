package com.asistan.app

/** Sesli okunacak metni temizler; kodu okumaz. */
object SpeechText {

    fun clean(raw: String): String {
        var s = raw
        s = s.replace(Regex("```[\\s\\S]*?```"), " ")
        s = s.replace("```", " ")
        s = s.replace(Regex("https?://\\S+"), " bağlantı ")
        s = s.replace(Regex("[*#_`>~|]+"), " ")
        s = s.replace(Regex("[\\p{So}\\p{Cs}]"), "")
        s = s.replace(Regex("\\s+"), " ")
        return s.trim()
    }

    fun parseYesNo(text: String): Boolean? {
        val words = AppTools.normalize(text).split(" ").toSet()
        val no = setOf("hayir", "yok", "iptal", "vazgec", "olmaz", "gonderme", "dur", "istemiyorum", "hayır")
        val yes = setOf("evet", "tamam", "olur", "gonder", "yap", "onayla", "aynen", "ok", "he", "tabii", "tabi", "ara")
        if (words.any { it in no }) return false
        if (words.any { it in yes }) return true
        return null
    }
}

/**
 * Akan cevabı cümle cümle sesli okumaya çevirir: ilk cümle bitince konuşma başlar.
 * Kod blokları (```) okunmaz, yerine bir kez "Kodu ekrana yazdım" denir.
 */
class SpeechChunker(private val speak: (String) -> Unit) {
    private val buf = StringBuilder()
    private var inFence = false
    private var noticed = false

    fun reset() {
        buf.setLength(0)
        inFence = false
        noticed = false
    }

    fun feed(piece: String) {
        buf.append(piece)
        drain()
    }

    fun flush() {
        drain()
        if (!inFence && buf.isNotBlank()) speak(buf.toString())
        reset()
    }

    private fun drain() {
        while (true) {
            if (inFence) {
                val e = buf.indexOf("```")
                if (e >= 0) {
                    buf.delete(0, e + 3)
                    inFence = false
                    continue
                }
                if (buf.length > 2) buf.delete(0, buf.length - 2)
                return
            }
            val f = buf.indexOf("```")
            if (f >= 0) {
                val before = buf.substring(0, f)
                if (before.isNotBlank()) speak(before)
                buf.delete(0, f + 3)
                inFence = true
                if (!noticed) {
                    noticed = true
                    speak("Kodu ekrana yazdım.")
                }
                continue
            }
            val i = sentenceEnd()
            if (i < 0) return
            speak(buf.substring(0, i + 1))
            buf.delete(0, i + 1)
        }
    }

    private fun sentenceEnd(): Int {
        for (j in 0 until buf.length - 1) {
            val ch = buf[j]
            val next = buf[j + 1]
            if (ch == '\n' && j >= 1) return j
            if ((ch == '.' || ch == '!' || ch == '?') && next.isWhitespace() && j >= 10) return j
        }
        return -1
    }
}
