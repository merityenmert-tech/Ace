package com.asistan.app

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** İnternet arama ve sayfa okuma araçları (API anahtarı gerekmez). */
object WebTools {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    data class Result(val title: String, val url: String, val snippet: String)

    fun httpGet(url: String, timeoutMs: Int = 15000, maxBytes: Int = 1_500_000): String {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            conn.setRequestProperty("Accept-Language", "tr,en;q=0.8")
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                ?: throw Exception("HTTP $code")
            stream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                    if (total >= maxBytes) break
                }
                val bytes = out.toByteArray()
                val headerCharset = conn.contentType?.let {
                    Regex("(?i)charset=([^;]+)").find(it)?.groupValues?.get(1)?.trim()
                }
                val head = String(bytes.copyOfRange(0, minOf(bytes.size, 4096)), Charsets.ISO_8859_1)
                val metaCharset = Regex("(?i)<meta[^>]+charset=[\"']?([a-zA-Z0-9_-]+)")
                    .find(head)?.groupValues?.get(1)
                val charset = headerCharset ?: metaCharset ?: "UTF-8"
                val decoded = try {
                    String(bytes, java.nio.charset.Charset.forName(charset))
                } catch (e: Exception) {
                    String(bytes, Charsets.UTF_8)
                }
                return repairMojibake(decoded)
            }
        } finally {
            conn.disconnect()
        }
    }

    fun search(query: String): List<Result> {
        val q = URLEncoder.encode(query, "UTF-8")

        // 1) Bing (HTML)
        try {
            val html = httpGet("https://www.bing.com/search?q=$q&setlang=tr&count=8")
            val results = parseBing(html)
            if (results.isNotEmpty()) return results.take(6)
        } catch (_: Exception) {
        }

        // 2) DuckDuckGo Lite
        try {
            val html = httpGet("https://lite.duckduckgo.com/lite/?q=$q")
            val results = parseDdgLite(html)
            if (results.isNotEmpty()) return results.take(6)
        } catch (_: Exception) {
        }

        // 3) DuckDuckGo HTML
        try {
            val html = httpGet("https://html.duckduckgo.com/html/?q=$q")
            val results = parseDdgHtml(html)
            if (results.isNotEmpty()) return results.take(6)
        } catch (_: Exception) {
        }

        // 4) Wikipedia (son çare)
        try {
            val json = httpGet(
                "https://tr.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit=5&srsearch=$q"
            )
            val root = JSONObject(json)
            val arr = root.getJSONObject("query").getJSONArray("search")
            val out = ArrayList<Result>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Result(
                        o.getString("title"),
                        "https://tr.wikipedia.org/wiki/" + URLEncoder.encode(o.getString("title"), "UTF-8"),
                        htmlToText(o.optString("snippet", ""))
                    )
                )
            }
            if (out.isNotEmpty()) return out
        } catch (_: Exception) {
        }

        return emptyList()
    }

    private fun parseBing(html: String): List<Result> {
        val out = ArrayList<Result>()
        val blockRe = Regex("<li class=\"b_algo\".*?</li>", RegexOption.DOT_MATCHES_ALL)
        val urlRe = Regex("<a[^>]+href=\"(https?://[^\"]+)\"", RegexOption.IGNORE_CASE)
        val titleRe = Regex("<h2[^>]*>(.*?)</h2>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val snippetRe = Regex("<p[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (block in blockRe.findAll(html)) {
            val b = block.value
            val url = urlRe.find(b)?.groupValues?.get(1) ?: continue
            val title = titleRe.find(b)?.groupValues?.get(1)?.let { htmlToText(it) }.orEmpty()
                .ifBlank { url.substringAfter("//").substringBefore("/") }
            val snippet = snippetRe.find(b)?.groupValues?.get(1)?.let { htmlToText(it) }.orEmpty()
            out.add(Result(title, decodeEntities(url), snippet))
        }
        return out
    }

    private fun parseDdgLite(html: String): List<Result> {
        val out = ArrayList<Result>()
        val linkRe = Regex(
            "<a[^>]*class=\"result-link\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetRe = Regex(
            "class=\"result-snippet\"[^>]*>(.*?)</td>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val links = linkRe.findAll(html).toList()
        val snippets = snippetRe.findAll(html).toList()
        for ((i, m) in links.withIndex()) {
            val url = cleanDdgUrl(decodeEntities(m.groupValues[1]))
            val title = htmlToText(m.groupValues[2])
            val snippet = snippets.getOrNull(i)?.let { htmlToText(it.groupValues[1]) } ?: ""
            if (url.isNotBlank() && title.isNotBlank()) out.add(Result(title, url, snippet))
        }
        return out
    }

    private fun parseDdgHtml(html: String): List<Result> {
        val out = ArrayList<Result>()
        val linkRe = Regex(
            "<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetRe = Regex(
            "class=\"result__snippet\"[^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val links = linkRe.findAll(html).toList()
        val snippets = snippetRe.findAll(html).toList()
        for ((i, m) in links.withIndex()) {
            val url = cleanDdgUrl(decodeEntities(m.groupValues[1]))
            val title = htmlToText(m.groupValues[2])
            val snippet = snippets.getOrNull(i)?.let { htmlToText(it.groupValues[1]) } ?: ""
            if (url.isNotBlank() && title.isNotBlank()) out.add(Result(title, url, snippet))
        }
        return out
    }

    private fun cleanDdgUrl(url: String): String {
        var u = url
        if (u.startsWith("//")) u = "https:$u"
        val uddg = Regex("[?&]uddg=([^&]+)").find(u)
        if (uddg != null) {
            try {
                return java.net.URLDecoder.decode(uddg.groupValues[1], "UTF-8")
            } catch (_: Exception) {
            }
        }
        return u
    }

    fun fetch(url: String, maxChars: Int = 5000): String {
        val html = httpGet(url)
        return htmlToText(html).take(maxChars)
    }

    /** UTF-8'in Latin-1 gibi okunmasından doğan bozuk karakterleri düzeltir (Ã¼ → ü). */
    fun repairMojibake(s: String): String {
        if (!Regex("[ÃÄÅÂ]").containsMatchIn(s)) return s
        return try {
            val fixed = String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            if (fixed.count { it == '\uFFFD' } > s.count { it == '\uFFFD' }) s else fixed
        } catch (e: Exception) {
            s
        }
    }

    fun htmlToText(html: String): String {
        var s = html.replace(
            Regex("(?is)<(script|style|noscript|svg|head|template)[^>]*>.*?</\\1>"), " "
        )
        s = s.replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>|</tr>|</h[1-6]>|</td>"), "\n")
        s = s.replace(Regex("(?s)<!--.*?-->"), " ")
        s = s.replace(Regex("<[^>]+>"), " ")
        s = decodeEntities(s)
        return s.lines()
            .map { it.replace(Regex("[ \\t\\u00a0]+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    fun decodeEntities(s: String): String {
        var r = s
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&mdash;", "—").replace("&ndash;", "–")
            .replace("&hellip;", "…").replace("&rsquo;", "’").replace("&lsquo;", "‘")
            .replace("&ldquo;", "“").replace("&rdquo;", "”")
        r = Regex("&#(x?)([0-9a-fA-F]+);").replace(r) { m ->
            try {
                val code = if (m.groupValues[1] == "x") m.groupValues[2].toInt(16) else m.groupValues[2].toInt()
                String(Character.toChars(code))
            } catch (_: Exception) {
                ""
            }
        }
        return r
    }
}
