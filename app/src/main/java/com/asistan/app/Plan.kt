package com.asistan.app

data class Plan(
    val id: Long,
    val title: String,
    val whenMillis: Long,
    val done: Boolean
)
