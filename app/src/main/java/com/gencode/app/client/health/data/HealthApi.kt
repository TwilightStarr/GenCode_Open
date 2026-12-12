package com.gencode.app.client.health.data

import com.gencode.app.client.chat.data.ChatApi
import com.gencode.app.client.chat.data.ChatEndpoint
import com.gencode.app.core.api.ApiPaths
import com.gencode.app.core.api.GitIdentityRequest
import com.gencode.app.core.api.HealthActionResponse
import com.gencode.app.core.api.HealthReport

/** Sunucunun sağlık / kurulum uçları. Git kurulumu dakikalar sürebildiği için ayrı, uzun zaman aşımlı istemci verilir. */
class HealthApi(private val api: ChatApi, private val longApi: ChatApi = api) {

    suspend fun checks(ep: ChatEndpoint): HealthReport = api.get(ep, ApiPaths.HEALTH_CHECKS, HealthReport.serializer())

    suspend fun gitIdentity(ep: ChatEndpoint, name: String, email: String): HealthActionResponse = api.post(
        ep, ApiPaths.HEALTH_GIT_IDENTITY, GitIdentityRequest.serializer(), GitIdentityRequest(name, email), HealthActionResponse.serializer(),
    )

    suspend fun installGit(ep: ChatEndpoint): HealthActionResponse =
        longApi.postEmpty(ep, ApiPaths.HEALTH_INSTALL_GIT, HealthActionResponse.serializer())
}
