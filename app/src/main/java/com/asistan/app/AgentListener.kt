package com.asistan.app

/** Ajanın ilerlemesini dinler (akan kelimeler, araç başlangıcı). */
interface AgentListener {
    fun onToken(text: String) {}
    fun onToolStart() {}
}
