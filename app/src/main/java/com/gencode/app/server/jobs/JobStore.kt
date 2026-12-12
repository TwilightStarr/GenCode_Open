package com.gencode.app.server.jobs

import com.gencode.app.core.api.AgentJob
import com.gencode.app.core.api.GenCodeJson
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer

/** İş kayıtlarının kalıcı deposu (en yeniler sonda). */
interface JobStore {
    suspend fun load(): List<AgentJob>
    suspend fun save(jobs: List<AgentJob>)
}

class InMemoryJobStore(initial: List<AgentJob> = emptyList()) : JobStore {
    @Volatile var jobs: List<AgentJob> = initial
        private set

    override suspend fun load() = jobs

    override suspend fun save(jobs: List<AgentJob>) {
        this.jobs = jobs
    }
}

/** Uygulamanın özel klasöründe tek bir JSON dosyası. Bozuk dosya boş liste sayılır. */
class FileJobStore(private val file: File) : JobStore {
    private val serializer = ListSerializer(AgentJob.serializer())

    override suspend fun load(): List<AgentJob> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        try {
            GenCodeJson.instance.decodeFromString(serializer, file.readText())
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        } catch (_: IOException) {
            emptyList()
        }
    }

    override suspend fun save(jobs: List<AgentJob>) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(GenCodeJson.instance.encodeToString(serializer, jobs))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        Unit
    }
}
