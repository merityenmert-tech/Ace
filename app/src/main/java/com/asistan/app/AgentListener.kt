package com.asistan.app

/** Ajanın ilerlemesini dinler (akan kelimeler, araç başlangıcı). */
interface AgentListener {
    fun onToken(text: String) {}
    fun onToolStart() {}
    /** Her araç çalışmadan önce adıyla çağrılır. */
    fun onTool(name: String) {}
}
