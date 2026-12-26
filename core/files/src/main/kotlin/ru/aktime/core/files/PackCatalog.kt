package ru.aktime.core.files

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PackInfo(
    val id: String,
    val title: String,
    val usedBytes: Long,
    val missingBytes: Int,
    val ready: Boolean
)

object PackCatalog {
    suspend fun listPacks(context: Context): List<PackInfo> = Pack.entries.map { pack ->
        val state = pack.status(context, verify = false)
        PackInfo(
            id = pack.name,
            title = pack.title,
            usedBytes = state.used,
            missingBytes = state.download,
            ready = state.ready
        )
    }

    suspend fun removePack(context: Context, id: String): Boolean {
        val pack = Pack.entries.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: return false
        pack.remove(context)
        return true
    }

    suspend fun materialsBytes(context: Context): Long = withContext(Dispatchers.IO) {
        usage(context)
    }
}
