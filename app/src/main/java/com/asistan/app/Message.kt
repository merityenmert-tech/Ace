package com.asistan.app

data class Message(
    val id: Long,
    val sender: String,
    val app: String,
    val text: String,
    val outgoing: Boolean,
    val ts: Long
)
