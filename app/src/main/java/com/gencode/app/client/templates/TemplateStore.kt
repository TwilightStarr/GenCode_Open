package com.gencode.app.client.templates

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Kullanıcının kendi görev şablonları (kumandada, SharedPreferences). */
class TemplateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("task_templates", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(TaskTemplate.serializer())

    private val _custom = MutableStateFlow(load())
    val custom: StateFlow<List<TaskTemplate>> = _custom

    private fun load(): List<TaskTemplate> = try {
        prefs.getString(KEY, null)?.let { Json.decodeFromString(serializer, it) } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun save(list: List<TaskTemplate>) {
        _custom.value = list
        prefs.edit().putString(KEY, Json.encodeToString(serializer, list)).apply()
    }

    /** @return false: başlık ya da metin geçersiz. */
    fun add(title: String, body: String): Boolean {
        val (t, b) = TemplateLogic.validate(title, body) ?: return false
        save(_custom.value + TaskTemplate("u_" + UUID.randomUUID().toString().take(8), t, b))
        return true
    }

    fun delete(id: String) = save(_custom.value.filterNot { it.id == id })

    private companion object {
        const val KEY = "templates"
    }
}
