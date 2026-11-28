package com.vdustr.kura

import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.source.api.PostDetailDiskStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

class FilePostDetailDiskStore(cacheDir: File) : PostDetailDiskStore {
    private val dir = cacheDir.resolve("kura_metadata_cache").apply { mkdirs() }
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun read(key: String): PostDetail? = withContext(Dispatchers.IO) {
        val file = fileForKey(key)
        if (!file.exists()) return@withContext null
        runCatching {
            json.decodeFromString<PostDetail>(file.readText())
        }.getOrNull()
    }

    override suspend fun write(key: String, detail: PostDetail) {
        withContext(Dispatchers.IO) {
            runCatching {
                val target = fileForKey(key)
                val tmp = File(dir, "${target.name}.tmp")
                tmp.writeText(json.encodeToString(detail))
                if (!tmp.renameTo(target)) {
                    target.writeText(tmp.readText())
                    tmp.delete()
                }
            }
        }
    }

    private fun fileForKey(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(dir, "$hex.json")
    }
}
