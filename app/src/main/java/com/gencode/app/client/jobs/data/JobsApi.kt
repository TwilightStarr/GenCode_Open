package com.gencode.app.client.jobs.data

import com.gencode.app.client.chat.data.ChatApi
import com.gencode.app.client.chat.data.ChatEndpoint
import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.ApiPaths
import com.gencode.app.core.api.JobActionResponse
import com.gencode.app.core.api.JobListResponse

/** Ajan işleri uçları (`/api/jobs...`). Hatalar [com.gencode.app.client.chat.data.ApiException] olarak gelir. */
class JobsApi(private val api: ChatApi) {

    suspend fun list(ep: ChatEndpoint, sessionId: String? = null): List<AgentJob> =
        api.get(ep, ApiPaths.JOBS + (sessionId?.let { "?sessionId=$it" } ?: ""), JobListResponse.serializer()).jobs

    suspend fun approve(ep: ChatEndpoint, id: String): JobActionResponse =
        api.postEmpty(ep, ApiPaths.jobApprove(id), JobActionResponse.serializer())

    suspend fun rollback(ep: ChatEndpoint, id: String): JobActionResponse =
        api.postEmpty(ep, ApiPaths.jobRollback(id), JobActionResponse.serializer())

    suspend fun undoRollback(ep: ChatEndpoint, id: String): JobActionResponse =
        api.postEmpty(ep, ApiPaths.jobUndoRollback(id), JobActionResponse.serializer())
}
