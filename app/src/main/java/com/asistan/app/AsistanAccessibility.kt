package com.asistan.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Telefonu kullanıcının isteğiyle kontrol eder: ekranı okur, dokunur, yazar, kaydırır,
 * geri/ana ekran gibi sistem düğmelerine basar. Şifre alanlarına dokunmaz/yazmaz/okumaz.
 */
class AsistanAccessibility : AccessibilityService() {

    companion object {
        @Volatile
        var instance: AsistanAccessibility? = null

        @Volatile
        var currentPackage: String = ""

        fun isEnabled(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any {
                it.startsWith(ctx.packageName + "/") && it.contains("AsistanAccessibility")
            }
        }
    }

    private class Item(
        val node: AccessibilityNodeInfo,
        val label: String,
        val clickable: Boolean,
        val editable: Boolean,
        val password: Boolean
    )

    override fun onServiceConnected() {
        instance = this
        super.onServiceConnected()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val p = event.packageName?.toString() ?: return
            if (p != packageName && p != "com.android.systemui") currentPackage = p
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------- ekran okuma ----------

    private fun labelOf(n: AccessibilityNodeInfo): String {
        val t = n.text?.toString()
        if (!t.isNullOrBlank()) return t
        val d = n.contentDescription?.toString()
        if (!d.isNullOrBlank()) return d
        val h = n.hintText?.toString()
        if (!h.isNullOrBlank()) return h
        return ""
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<Item>, depth: Int) {
        if (out.size >= 160 || depth > 40) return
        if (!n.isVisibleToUser) return
        val pw = n.isPassword
        val label = if (pw) "[şifre alanı]" else labelOf(n)
        if (label.isNotBlank() || n.isClickable || n.isEditable) {
            out.add(Item(n, label, n.isClickable, n.isEditable, pw))
        }
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, out, depth + 1)
        }
    }

    private fun items(): List<Item> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = ArrayList<Item>()
        collect(root, out, 0)
        return out
    }

    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "Ekran okunamadı (aktif pencere yok)."
        val list = ArrayList<Item>()
        collect(root, list, 0)
        if (list.isEmpty()) return "Ekranda okunabilir öğe yok. Uygulama: $currentPackage"
        val sb = StringBuilder("Uygulama: $currentPackage\n")
        list.forEachIndexed { i, it ->
            sb.append(i).append(". ").append(it.label.replace('\n', ' ').take(90))
            if (it.editable) sb.append(" [yazı alanı]") else if (it.clickable) sb.append(" [tıklanabilir]")
            sb.append('\n')
        }
        return sb.toString().take(3500)
    }

    // ---------- dokunma ----------

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.isEnabled) {
                if (cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            }
            cur = cur.parent
            depth++
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        return tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    fun tapText(text: String): String {
        val q = AppTools.normalize(text)
        if (q.isBlank()) return "Dokunulacak metin boş."
        val list = items()
        val hit = list.firstOrNull { !it.password && AppTools.normalize(it.label) == q }
            ?: list.firstOrNull { !it.password && AppTools.normalize(it.label).contains(q) }
            ?: return "Ekranda \"$text\" bulunamadı. read_screen ile tekrar bak."
        return if (clickNode(hit.node)) "Dokunuldu: ${hit.label.take(40)}" else "Dokunulamadı: ${hit.label.take(40)}"
    }

    fun tapIndex(index: Int): String {
        val list = items()
        if (index !in list.indices) return "Geçersiz sıra numarası: $index (ekranda ${list.size} öğe var)."
        val it = list[index]
        if (it.password) return "Şifre alanına dokunmam."
        return if (clickNode(it.node)) "Dokunuldu: ${it.label.take(40)}" else "Dokunulamadı."
    }

    /** Verilen etiketlerden biri olan tıklanabilir öğeye basar (ör. WhatsApp "Gönder"). */
    fun clickByLabels(labels: List<String>): Boolean {
        val want = labels.map { AppTools.normalize(it) }
        val hit = items().firstOrNull { AppTools.normalize(it.label) in want } ?: return false
        return clickNode(hit.node)
    }

    fun tap(x: Float, y: Float): Boolean {
        val p = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 60))
            .build()
        return dispatchGesture(g, null, null)
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val p = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 320))
            .build()
        return dispatchGesture(g, null, null)
    }

    // ---------- yazma ----------

    private fun firstEditable(n: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 40) return null
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            firstEditable(c, depth + 1)?.let { return it }
        }
        return null
    }

    fun typeText(text: String, submit: Boolean): String {
        val root = rootInActiveWindow ?: return "Ekran okunamadı."
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = (if (focused != null && focused.isEditable) focused else null)
            ?: firstEditable(root)
            ?: return "Ekranda yazı alanı bulunamadı."
        if (target.isPassword) return "Şifre alanına yazmam."
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) return "Yazılamadı."
        if (submit && Build.VERSION.SDK_INT >= 30) {
            target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return "Yazıldı" + if (submit) " ve gönderildi." else "."
    }

    // ---------- kaydırma ve sistem düğmeleri ----------

    private fun firstScrollable(n: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 40) return null
        if (n.isScrollable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            firstScrollable(c, depth + 1)?.let { return it }
        }
        return null
    }

    fun scroll(direction: String): String {
        val d = AppTools.normalize(direction)
        val forward = d.startsWith("asagi") || d.startsWith("down") || d.startsWith("sag") || d.startsWith("ileri")
        val root = rootInActiveWindow
        val node = root?.let { firstScrollable(it) }
        if (node != null) {
            val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (node.performAction(action)) return "Kaydırıldı (${if (forward) "aşağı" else "yukarı"})."
        }
        val dm = resources.displayMetrics
        val w = dm.widthPixels / 2f
        val h = dm.heightPixels.toFloat()
        val ok = if (forward) swipe(w, h * 0.72f, w, h * 0.28f) else swipe(w, h * 0.28f, w, h * 0.72f)
        return if (ok) "Kaydırıldı." else "Kaydırılamadı."
    }

    fun pressKey(key: String): String {
        val k = AppTools.normalize(key)
        val action = when {
            k.contains("geri") || k.contains("back") -> GLOBAL_ACTION_BACK
            k.contains("ana") || k.contains("home") -> GLOBAL_ACTION_HOME
            k.contains("son") || k.contains("recent") || k.contains("acik") -> GLOBAL_ACTION_RECENTS
            k.contains("hizli") || k.contains("quick") -> GLOBAL_ACTION_QUICK_SETTINGS
            k.contains("bildirim") || k.contains("notif") -> GLOBAL_ACTION_NOTIFICATIONS
            (k.contains("kilit") || k.contains("lock")) && Build.VERSION.SDK_INT >= 28 -> GLOBAL_ACTION_LOCK_SCREEN
            (k.contains("ekran") || k.contains("screenshot")) && Build.VERSION.SDK_INT >= 28 -> GLOBAL_ACTION_TAKE_SCREENSHOT
            else -> return "Bilinmeyen tuş: $key (geri, ana ekran, son uygulamalar, bildirimler, hızlı ayarlar, kilitle, ekran görüntüsü)."
        }
        return if (performGlobalAction(action)) "Tamam: $key" else "Yapılamadı: $key"
    }
}
