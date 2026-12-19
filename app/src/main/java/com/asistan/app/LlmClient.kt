package com.asistan.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.TreeMap

/** Sohbetteki tek bir mesaj (asistan / kullanıcı / araç çağrısı / araç sonucu). */
data class ChatMessage(
    val role: String,
    val content: String? = null,
    val toolCalls: JSONArray? = null,
    val toolCallId: String? = null
) {
    fun toJson(): JSONObject {
        val o = JSONObject().put("role", role)
        o.put("content", content ?: "")
        if (toolCalls != null) o.put("tool_calls", toolCalls)
        if (toolCallId != null) o.put("tool_call_id", toolCallId)
        return o
    }
}

data class ToolCall(val id: String, val name: String, val arguments: String)

data class LlmResponse(val content: String, val toolCalls: List<ToolCall>)

class LlmClient(private val prefs: Prefs) {

    fun isConfigured(): Boolean = prefs.apiKey.isNotBlank()

    suspend fun chat(
        messages: List<ChatMessage>,
        tools: JSONArray? = null,
        onStatus: ((String) -> Unit)? = null
    ): LlmResponse = withContext(Dispatchers.IO) {
        val base = prefs.baseUrl.trimEnd('/')
        var attempt = 0
        while (true) {
            val conn = (URL("$base/chat/completions").openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer ${prefs.apiKey}")
                conn.connectTimeout = 30000
                conn.readTimeout = 120000
                conn.doOutput = true

                val arr = JSONArray()
                messages.forEach { arr.put(it.toJson()) }
                val body = JSONObject()
                    .put("model", prefs.model)
                    .put("messages", arr)
                    .put("temperature", 0.7)
                if (tools != null && tools.length() > 0) {
                    body.put("tools", tools)
                    body.put("tool_choice", "auto")
                }

                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.let { s ->
                    BufferedReader(InputStreamReader(s, Charsets.UTF_8), 8192).use { it.readText() }
                } ?: ""

                // Hız sınırı / geçici sunucu hatası: kısa süre bekleyip yeniden dene.
                if ((code == 429 || code in 500..599) && attempt < 2) {
                    attempt++
                    val waitSec = retryDelaySeconds(text, conn.getHeaderField("Retry-After"))
                    onStatus?.invoke("⏳ Hız sınırı, ${waitSec} sn bekleniyor… (deneme $attempt)")
                    delay(waitSec * 1000L)
                    continue
                }

                if (code !in 200..299) {
                    return@withContext LlmResponse(friendlyError(code, text), emptyList())
                }

                val message = JSONObject(text)
                    .getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message")
                val content = message.optString("content", "").trim()
                val calls = ArrayList<ToolCall>()
                val tc = message.optJSONArray("tool_calls")
                if (tc != null) {
                    for (i in 0 until tc.length()) {
                        val c = tc.getJSONObject(i)
                        val fn = c.getJSONObject("function")
                        val args = fn.opt("arguments")
                        calls.add(
                            ToolCall(
                                id = c.optString("id", "call_$i"),
                                name = fn.optString("name", ""),
                                arguments = when (args) {
                                    is JSONObject -> args.toString()
                                    null -> "{}"
                                    else -> args.toString()
                                }
                            )
                        )
                    }
                }
                return@withContext LlmResponse(content, calls)
            } catch (e: Exception) {
                return@withContext LlmResponse("Bağlantı hatası: ${e.message}", emptyList())
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        LlmResponse("", emptyList())
    }

    /**
     * Akışlı (SSE) sohbet: kelimeler geldikçe [onToken] çağrılır, böylece ilk cevap
     * saniyeler yerine milisaniyeler içinde görünür/okunur. Araç çağrıları da toplanır.
     */
    suspend fun stream(
        messages: List<ChatMessage>,
        tools: JSONArray?,
        model: String,
        onToken: (String) -> Unit,
        onStatus: ((String) -> Unit)? = null
    ): LlmResponse = withContext(Dispatchers.IO) {
        val base = prefs.baseUrl.trimEnd('/')
        var attempt = 0
        while (true) {
            ensureActive()
            val conn = (URL("$base/chat/completions").openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer ${prefs.apiKey}")
                conn.connectTimeout = 20000
                conn.readTimeout = 60000
                conn.doOutput = true

                val arr = JSONArray()
                messages.forEach { arr.put(it.toJson()) }
                val body = JSONObject()
                    .put("model", model)
                    .put("messages", arr)
                    .put("temperature", 0.6)
                    .put("stream", true)
                if (tools != null && tools.length() > 0) {
                    body.put("tools", tools)
                    body.put("tool_choice", "auto")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    val errText = conn.errorStream?.let { s ->
                        BufferedReader(InputStreamReader(s, Charsets.UTF_8), 8192).use { it.readText() }
                    } ?: ""
                    val toolFail = code == 400 && errText.contains("tool_use_failed")
                    if ((code == 429 || code in 500..599 || toolFail) && attempt < 2) {
                        attempt++
                        if (!toolFail) {
                            val waitSec = retryDelaySeconds(errText, conn.getHeaderField("Retry-After"))
                            onStatus?.invoke("⏳ Hız sınırı, $waitSec sn bekleniyor…")
                            delay(waitSec * 1000L)
                        }
                        continue
                    }
                    return@withContext LlmResponse(friendlyError(code, errText), emptyList())
                }

                val content = StringBuilder()
                val partial = TreeMap<Int, PartialCall>()
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 8192).use { r ->
                    while (true) {
                        ensureActive()
                        val line = r.readLine() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.substring(5).trim()
                        if (data == "[DONE]") break
                        if (data.isEmpty()) continue
                        val j = try { JSONObject(data) } catch (e: Exception) { continue }
                        val choices = j.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue
                        if (!delta.isNull("content")) {
                            val piece = delta.optString("content", "")
                            if (piece.isNotEmpty()) {
                                content.append(piece)
                                onToken(piece)
                            }
                        }
                        val tcs = delta.optJSONArray("tool_calls")
                        if (tcs != null) {
                            for (i in 0 until tcs.length()) {
                                val t = tcs.getJSONObject(i)
                                val idx = t.optInt("index", i)
                                val pc = partial.getOrPut(idx) { PartialCall() }
                                if (!t.isNull("id")) {
                                    val idv = t.optString("id", "")
                                    if (idv.isNotEmpty()) pc.id = idv
                                }
                                val fn = t.optJSONObject("function")
                                if (fn != null) {
                                    if (!fn.isNull("name") && pc.name.isEmpty()) pc.name.append(fn.optString("name", ""))
                                    if (!fn.isNull("arguments")) pc.args.append(fn.optString("arguments", ""))
                                }
                            }
                        }
                    }
                }
                val calls = ArrayList<ToolCall>()
                partial.values.forEachIndexed { i, pc ->
                    val n = pc.name.toString().trim()
                    if (n.isNotEmpty()) {
                        calls.add(
                            ToolCall(
                                pc.id.ifBlank { "call_$i" },
                                n,
                                pc.args.toString().ifBlank { "{}" }
                            )
                        )
                    }
                }
                return@withContext LlmResponse(content.toString().trim(), calls)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext LlmResponse("Bağlantı hatası: ${e.message}", emptyList())
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        LlmResponse("", emptyList())
    }

    private fun retryDelaySeconds(body: String, retryAfter: String?): Long {
        Regex("try again in ([0-9.]+)s").find(body)?.let {
            return it.groupValues[1].toDoubleOrNull()?.toLong()?.coerceIn(1, 20) ?: 5
        }
        retryAfter?.toLongOrNull()?.let { return it.coerceIn(1, 20) }
        return 5
    }

    private fun friendlyError(code: Int, body: String): String {
        val msg = try {
            val j = JSONObject(body)
            j.optJSONObject("error")?.optString("message")
                ?: j.optString("error").ifBlank { body }
        } catch (e: Exception) {
            body
        }
        val detail = msg.take(200)
        return when (code) {
            429 -> "⏳ Hız sınırına takıldım (429). Birkaç saniye sonra tekrar dene; sık oluyorsa Ayarlar'dan daha hafif bir model seç.\n($detail)"
            in 500..599 -> "Sunucu hatası ($code). Biraz sonra tekrar dene.\n($detail)"
            401 -> "API anahtarı geçersiz (401). Ayarlar'dan kontrol et."
            404 -> "Model veya adres bulunamadı (404). Ayarlar'daki model adını kontrol et."
            else -> "Hata ($code): $detail"
        }
    }
}

private class PartialCall {
    var id: String = ""
    val name = StringBuilder()
    val args = StringBuilder()
}
