package com.gencode.app.server.jobs

import com.gencode.app.core.api.JobActionResponse
import com.gencode.app.core.api.JobListResponse
import com.gencode.app.server.proxy.ProxyDeps
import com.gencode.app.server.proxy.bad
import com.gencode.app.server.proxy.guarded
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

private val JOB_ID = Regex("^[A-Za-z0-9_-]{1,64}$")
private val SESSION_ID = Regex("^[A-Za-z0-9_-]{1,128}$")

/**
 * Ajan işleri (`/api` altında, Bearer token korumalı):
 *
 *   GET  /api/jobs?sessionId=        işler, en yeni önce (oturuma süzülebilir)
 *   GET  /api/jobs/{id}              tek iş
 *   POST /api/jobs/{id}/approve      işi onayla
 *   POST /api/jobs/{id}/rollback     projeyi işin kontrol noktasına döndür (önce güvenlik kaydı alınır)
 *   POST /api/jobs/{id}/undo-rollback geri almayı geri al (güvenlik kaydına dön)
 *
 * Canlı izleme: `/api/events` akışındaki `job.updated` olayı işin son halini taşır.
 */
internal fun Route.jobRoutes(proxy: ProxyDeps, tracker: JobTracker) {

    get("/jobs") {
        call.guarded(proxy) {
            val sessionId = call.request.queryParameters["sessionId"]?.also {
                if (!SESSION_ID.matches(it)) bad("Geçersiz oturum kimliği.")
            }
            call.respond(JobListResponse(tracker.list(sessionId)))
        }
    }

    get("/jobs/{id}") {
        call.guarded(proxy) { call.respond(tracker.get(jobId(call.parameters["id"]))) }
    }

    post("/jobs/{id}/approve") {
        call.guarded(proxy) {
            val job = tracker.approve(jobId(call.parameters["id"]))
            call.respond(JobActionResponse(job, "İş onaylandı."))
        }
    }

    post("/jobs/{id}/rollback") {
        call.guarded(proxy) {
            val (job, also) = tracker.rollback(jobId(call.parameters["id"]))
            val message = buildString {
                append("Proje işten önceki haline döndürüldü.")
                if (also.isNotEmpty()) append(" Sonraki ${also.size} işin değişiklikleri de geri alındı.")
            }
            call.respond(JobActionResponse(job, message, also))
        }
    }

    post("/jobs/{id}/undo-rollback") {
        call.guarded(proxy) {
            val (job, also) = tracker.undoRollback(jobId(call.parameters["id"]))
            call.respond(JobActionResponse(job, "Geri alma geri alındı; ajanın değişiklikleri yeniden yerinde.", also))
        }
    }
}

private fun jobId(value: String?): String {
    if (value == null || !JOB_ID.matches(value)) bad("Geçersiz iş kimliği.")
    return value
}
