package com.examlens.app.domain

import com.examlens.app.data.model.LocalModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Only model weights cross this network boundary. No user data, cookies or API keys. */
class ModelStore(private val dir: File) {
    private val client by lazy {
        OkHttpClient.Builder().followSslRedirects(false).readTimeout(40, TimeUnit.SECONDS).build()
    }

    fun file(model: LocalModel) = File(dir, model.fileName)
    private fun part(model: LocalModel) = File(dir, model.fileName + ".part")
    fun installed(model: LocalModel) = file(model).length() == model.bytes
    fun partialBytes(model: LocalModel) = part(model).length()

    fun remove(model: LocalModel) {
        for (f in listOf(file(model), part(model))) {
            check(!f.exists() || f.delete()) { "無法移除模型，請稍後再試。" }
        }
    }

    suspend fun download(model: LocalModel, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        if (installed(model)) return@withContext
        check(dir.isDirectory || dir.mkdirs()) { "無法建立模型資料夾。" }
        val partial = part(model)
        val offset = partial.length().takeIf { it <= model.bytes } ?: 0L
        check(dir.usableSpace >= model.bytes - offset + 512L * 1024 * 1024) {
            "手機空間不足。請先預留模型大小和至少 512 MB 的工作空間。"
        }
        val target = VerifiedModelFile(file(model), partial, model.bytes, model.sha256)
        if (offset < model.bytes) {
            val request = Request.Builder().url(model.url).header("Accept-Encoding", "identity")
                .apply { if (offset > 0) header("Range", "bytes=$offset-") }.build()
            client.newCall(request).execute().use { response ->
                val start = when (response.code) {
                    200 -> 0L // Server ignored Range. Never append a full response.
                    206 -> {
                        check(response.header("Content-Range") == "bytes $offset-${model.bytes - 1}/${model.bytes}") {
                            "續傳位置不符，請重新下載。"
                        }
                        offset
                    }
                    else -> error("下載失敗（${response.code}），請稍後再試。")
                }
                val body = response.body ?: throw IOException()
                check(body.contentLength() in listOf(-1L, model.bytes - start)) { "模型大小不符，請稍後再試。" }
                target.receive(body.byteStream(), start) {
                    ensureActive()
                    progress(it)
                }
            }
        }
        progress(model.bytes)
        target.verifyAndInstall { ensureActive() }
    }
}

internal class VerifiedModelFile(
    private val finalFile: File,
    private val partial: File,
    private val bytes: Long,
    private val sha256: String
) {
    fun receive(input: InputStream, offset: Long, progress: (Long) -> Unit) {
        require(offset == 0L || offset == partial.length())
        var total = offset
        FileOutputStream(partial, offset > 0L).use { out ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                check(total + count <= bytes) { "下載內容超出預期大小。" }
                out.write(buffer, 0, count)
                total += count
                progress(total)
            }
        }
        check(total == bytes) { "下載中斷，可稍後繼續。" }
    }

    fun verifyAndInstall(checkActive: () -> Unit) {
        check(partial.length() == bytes)
        val hash = MessageDigest.getInstance("SHA-256")
        partial.inputStream().use { input ->
            val buffer = ByteArray(512 * 1024)
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != sha256) {
            partial.delete()
            error("模型驗證失敗，請重新下載。")
        }
        checkActive()
        check(partial.renameTo(finalFile)) { "無法儲存模型，請重試。" }
    }
}
