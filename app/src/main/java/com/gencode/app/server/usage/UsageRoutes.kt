package com.gencode.app.server.usage

import com.gencode.app.server.proxy.ProxyDeps
import com.gencode.app.server.proxy.bad
import com.gencode.app.server.proxy.guarded
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/** Özet için okunan en fazla oturum sayısı (OpenCode'un liste sınırı). */
internal const val USAGE_SESSION_LIMIT = 500

/**
 * Harcama sayacı (`/api` altında, Bearer token korumalı):
 *
 *   GET /api/usage/summary?sinceMillis=   dönem toplamı ve model başına dağılım (bkz. [UsageAggregator])
 *
 * `sinceMillis` verilmezse tüm oturumlar sayılır. "Bugün" gibi dönemleri saat dilimini bilen istemci hesaplar.
 */
internal fun Route.usageRoutes(proxy: ProxyDeps) {
    get("/usage/summary") {
        call.guarded(proxy) {
            val since = call.request.queryParameters["sinceMillis"]?.let {
                it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: bad("sinceMillis sıfır ya da pozitif bir sayı olmalı.")
            } ?: 0L
            val sessions = proxy.gateway.listSessions(limit = USAGE_SESSION_LIMIT)
            call.respond(UsageAggregator.summarize(sessions, since, truncated = sessions.size >= USAGE_SESSION_LIMIT))
        }
    }
}
