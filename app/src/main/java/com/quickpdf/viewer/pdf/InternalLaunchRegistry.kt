package com.quickpdf.viewer.pdf

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Unspoofable one-time in-process token registry so ViewerActivity can reliably distinguish
 * launches initiated by MainActivity from arbitrary external intents.
 */
object InternalLaunchRegistry {

    data class Payload(
        val uriString: String,
        val startPage: Int,
        val fromRecents: Boolean
    )

    private val pending = ConcurrentHashMap<String, Payload>()

    fun issue(uriString: String, startPage: Int, fromRecents: Boolean): String {
        if (pending.size > 32) pending.clear()
        val token = UUID.randomUUID().toString()
        pending[token] = Payload(uriString, startPage.coerceAtLeast(0), fromRecents)
        return token
    }

    fun consume(token: String?, expectedUriString: String): Payload? {
        if (token.isNullOrBlank()) return null
        val payload = pending.remove(token) ?: return null
        return if (payload.uriString == expectedUriString) payload else null
    }
}
