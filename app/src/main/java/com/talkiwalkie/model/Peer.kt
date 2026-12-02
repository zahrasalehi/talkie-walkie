package com.talkiwalkie.model

import java.net.InetAddress

data class Peer(
    val id: String,
    val displayName: String,
    val address: InetAddress,
    val port: Int,
    val isTalking: Boolean = false
)
