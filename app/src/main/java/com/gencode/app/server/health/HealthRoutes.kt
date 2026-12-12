package com.gencode.app.server.health

import com.gencode.app.core.api.ApiError
import com.gencode.app.core.api.ApiPaths
import com.gencode.app.core.api.GenCodeJson
import com.gencode.app.core.api.GitIdentityRequest
import com.gencode.app.server.jobs.CheckpointException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/**
 * Sağlık / kurulum uçları (token korumalı):
 *   GET  /api/health/checks         OpenCode, model sağlayıcısı, git, git kimliği, push kimliği
 *   POST /api/health/git-identity   {name, email}: git config --global
 *   POST /api/health/install-git    Ubuntu'ya git kur (birkaç dakika sürebilir)
 */
internal fun Route.healthRoutes(service: HealthService) {
    val installLock = Mutex()
    get(ApiPaths.HEALTH_CHECKS) { call.guardedHealth { call.respond(service.report()) } }
    post(ApiPaths.HEALTH_GIT_IDENTITY) {
        call.guardedHealth {
            val req = try {
                GenCodeJson.instance.decodeFromString(GitIdentityRequest.serializer(), call.receiveText())
            } catch (_: SerializationException) {
                throw HealthInputException("Geçersiz JSON gövdesi.")
            } catch (_: IllegalArgumentException) {
                throw HealthInputException("Geçersiz JSON gövdesi.")
            }
            call.respond(service.setGitIdentity(req.name, req.email))
        }
    }
    post(ApiPaths.HEALTH_INSTALL_GIT) {
        call.guardedHealth {
            if (installLock.isLocked) throw HealthInputException("Kurulum zaten sürüyor.")
            call.respond(installLock.withLock { service.installGit() })
        }
    }
}

private suspend fun ApplicationCall.guardedHealth(block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: HealthInputException) {
        respond(HttpStatusCode.BadRequest, ApiError("bad_request", e.message))
    } catch (e: CheckpointException) {
        respond(HttpStatusCode.ServiceUnavailable, ApiError(e.code, e.message, detail = e.detail))
    }
}
