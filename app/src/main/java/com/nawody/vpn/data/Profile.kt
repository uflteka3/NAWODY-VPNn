package com.nawody.vpn.data

data class Profile(
    val id: String,
    val name: String,
    val protocol: String,
    val rawConfig: String,
    val source: String,
    val spec: TunnelSpec? = null
)
