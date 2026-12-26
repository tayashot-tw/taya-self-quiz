package com.examlens.app.domain

import com.examlens.app.data.model.AiProvider
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String
)

data class OAuthKeyImportResult(
    val apiKey: String,
    val accountLabel: String
)

data class DetectedClipboardKey(
    val provider: AiProvider,
    val apiKey: String,
    val maskedKey: String
)

data class KeyValidationFeedback(
    val isValid: Boolean,
    val detectedProvider: AiProvider?,
    val message: String
)

/**
 * Handles zero-copy OAuth 2.0 PKCE account login & automatic API key import using
 * an ephemeral RFC 8252 loopback HTTP callback server on 127.0.0.1.
 */
object OAuthKeyImporter {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var activeServerSocket: ServerSocket? = null

    fun generatePkcePair(): PkcePair {
        val randomBytes = ByteArray(32)
        SecureRandom().nextBytes(randomBytes)
        val verifier = base64UrlNoPadding(randomBytes)
        val challenge = deriveS256Challenge(verifier)
        return PkcePair(verifier, challenge)
    }

    fun deriveS256Challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64UrlNoPadding(digest)
    }

    fun buildOpenRouterAuthUrl(callbackUrl: String, codeChallenge: String): String {
        val encodedCb = URLEncoder.encode(callbackUrl, "UTF-8")
        val encodedChallenge = URLEncoder.encode(codeChallenge, "UTF-8")
        return "https://openrouter.ai/auth?callback_url=$encodedCb&code_challenge=$encodedChallenge&code_challenge_method=S256"
    }

    fun maskApiKey(key: String): String {
        val k = key.trim()
        if (k.length <= 10) return "••••"
        return "${k.take(6)}••••${k.takeLast(4)}"
    }

    /**
     * Detects if the clipboard text contains a recognizable AI API key so returning
     * from Google AI Studio / OpenRouter login can offer 1-tap automatic import.
     */
    fun detectKeyInText(text: String?): DetectedClipboardKey? {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.contains(' ') || trimmed.contains('\n')) return null
        return when {
            Regex("""^AQ\.[0-9A-Za-z_\-\.]{20,}$""").matches(trimmed) ||
                Regex("""^AIza[0-9A-Za-z_\-]{30,}$""").matches(trimmed) -> {
                DetectedClipboardKey(AiProvider.GEMINI, trimmed, maskApiKey(trimmed))
            }
            Regex("""^sk-or-v1-[0-9A-Za-z_\-]{20,}$""").matches(trimmed) -> {
                DetectedClipboardKey(AiProvider.OPENROUTER, trimmed, maskApiKey(trimmed))
            }
            Regex("""^sk-[0-9A-Za-z_\-]{20,}$""").matches(trimmed) -> {
                DetectedClipboardKey(AiProvider.OPENAI_COMPATIBLE, trimmed, maskApiKey(trimmed))
            }
            else -> null
        }
    }

    fun validateKeyInput(rawInput: String): KeyValidationFeedback {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return KeyValidationFeedback(false, null, "請先貼上或匯入 API 金鑰")
        }
        if (trimmed.contains("...") || trimmed.contains("…") || trimmed.contains("••")) {
            return KeyValidationFeedback(
                isValid = false,
                detectedProvider = null,
                message = "偵測到省略符號（...），這可能是網頁預覽的遮罩字！請點網頁上的「Copy（複製）」圖示取得完整金鑰。"
            )
        }
        if (trimmed.contains(' ') || trimmed.contains('\n')) {
            return KeyValidationFeedback(
                isValid = false,
                detectedProvider = null,
                message = "金鑰中不應包含空白或換行，請確認只複製金鑰本身。"
            )
        }
        if (trimmed.length < 20) {
            return KeyValidationFeedback(
                isValid = false,
                detectedProvider = null,
                message = "金鑰長度太短，請確認是否完整複製整串 API Key。"
            )
        }
        val detected = detectKeyInText(trimmed)
        return when (detected?.provider) {
            AiProvider.GEMINI -> KeyValidationFeedback(
                isValid = true,
                detectedProvider = AiProvider.GEMINI,
                message = "格式正確！已辨識為 Google Gemini API 金鑰（${detected.maskedKey}）。"
            )
            AiProvider.OPENROUTER -> KeyValidationFeedback(
                isValid = true,
                detectedProvider = AiProvider.OPENROUTER,
                message = "格式正確！已辨識為 OpenRouter 金鑰（${detected.maskedKey}）。"
            )
            AiProvider.OPENAI_COMPATIBLE -> KeyValidationFeedback(
                isValid = true,
                detectedProvider = AiProvider.OPENAI_COMPATIBLE,
                message = "格式正確！已辨識為 OpenAI 相容金鑰（${detected.maskedKey}）。"
            )
            else -> KeyValidationFeedback(
                isValid = true,
                detectedProvider = null,
                message = "已輸入自訂格式金鑰，建議按下方按鈕測試連線確認可用。"
            )
        }
    }

    fun cancelPendingLogin() {
        runCatching { activeServerSocket?.close() }
        activeServerSocket = null
    }

    /**
     * Starts an ephemeral loopback server, invokes [onAuthUrlReady] with the browser login URL,
     * waits for the browser redirect containing `code=...`, exchanges it for an API key via
     * POST https://openrouter.ai/api/v1/auth/keys, and sends a clean HTML redirect page back
     * to the browser (`examlens://auth-done`) so the user pops straight back into the app.
     */
    suspend fun performOpenRouterPkceLogin(
        timeoutMs: Int = 180_000,
        onAuthUrlReady: (String) -> Unit
    ): Result<OAuthKeyImportResult> = withContext(Dispatchers.IO) {
        cancelPendingLogin()
        val pkce = generatePkcePair()
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        activeServerSocket = server

        try {
            server.soTimeout = timeoutMs
            val port = server.localPort
            val callbackUrl = "http://127.0.0.1:$port/callback"
            val authUrl = buildOpenRouterAuthUrl(callbackUrl, pkce.codeChallenge)

            withContext(Dispatchers.Main) {
                onAuthUrlReady(authUrl)
            }

            // Wait for callback HTTP request (ignore favicon requests)
            var authCode: String? = null
            var errorParam: String? = null

            val deadline = System.currentTimeMillis() + timeoutMs
            while (authCode == null && errorParam == null && System.currentTimeMillis() < deadline) {
                val socket = server.accept()
                socket.use { clientSocket ->
                    clientSocket.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(clientSocket.getInputStream()))
                    val requestLine = reader.readLine().orEmpty()
                    // Drain headers
                    while (true) {
                        val header = reader.readLine()
                        if (header.isNullOrEmpty()) break
                    }

                    val path = requestLine.split(" ").getOrNull(1).orEmpty()
                    if (path.startsWith("/callback")) {
                        val params = parseQueryParams(path)
                        authCode = params["code"]
                        errorParam = params["error"]

                        val html = if (!authCode.isNullOrBlank()) {
                            buildSuccessHtml()
                        } else {
                            buildFailureHtml(errorParam ?: "未取得授權碼")
                        }
                        val respBytes = html.toByteArray(Charsets.UTF_8)
                        val httpResponse = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: text/html; charset=UTF-8\r\n")
                            append("Content-Length: ${respBytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        clientSocket.getOutputStream().apply {
                            write(httpResponse.toByteArray(Charsets.US_ASCII))
                            write(respBytes)
                            flush()
                        }
                    } else {
                        val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        clientSocket.getOutputStream().write(notFound.toByteArray(Charsets.US_ASCII))
                    }
                }
            }

            if (!errorParam.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException("帳號授權已取消（$errorParam）"))
            }
            val code = authCode ?: return@withContext Result.failure(IllegalStateException("登入逾時，請重新點擊登入"))

            val imported = exchangeOpenRouterCode(code, pkce.codeVerifier)
            Result.success(imported)
        } catch (_: SocketTimeoutException) {
            Result.failure(IllegalStateException("登入等待逾時，請再試一次"))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { server.close() }
            if (activeServerSocket == server) activeServerSocket = null
        }
    }

    private fun exchangeOpenRouterCode(code: String, codeVerifier: String): OAuthKeyImportResult {
        val bodyObj = JsonObject().apply {
            addProperty("code", code)
            addProperty("code_verifier", codeVerifier)
            addProperty("code_challenge_method", "S256")
        }
        val req = Request.Builder()
            .url("https://openrouter.ai/api/v1/auth/keys")
            .post(gson.toJson(bodyObj).toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            val respStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("交換金鑰失敗 (${resp.code})：${respStr.take(150)}")
            }
            val json = JsonParser.parseString(respStr).asJsonObject
            val key = json.get("key")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (key.isBlank()) {
                throw IllegalStateException("伺服器未回傳有效金鑰")
            }
            val userId = json.get("user_id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val label = if (userId.isNotBlank()) "已連結 OpenRouter 帳號 ($userId)" else "已連結 OpenRouter 帳號"
            return OAuthKeyImportResult(apiKey = key, accountLabel = label)
        }
    }

    fun parseQueryParams(pathWithQuery: String): Map<String, String> {
        val query = pathWithQuery.substringAfter('?', "")
        if (query.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                result[k] = v
            }
        }
        return result
    }

    private fun base64UrlNoPadding(bytes: ByteArray): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun buildSuccessHtml(): String = """
        <!DOCTYPE html>
        <html lang="zh-Hant">
        <head>
            <meta charset="UTF-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <title>手機刷題不求人登入成功</title>
            <style>
                body { font-family: sans-serif; background: #F8FAFC; color: #0F172A; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; box-sizing: border-box; }
                .card { background: #FFF; border-radius: 20px; padding: 28px; max-width: 360px; width: 100%; text-align: center; box-shadow: 0 8px 24px rgba(15,23,42,0.08); }
                .icon { font-size: 48px; margin-bottom: 12px; }
                h1 { font-size: 20px; margin: 0 0 8px; color: #059669; }
                p { font-size: 14px; color: #475569; line-height: 1.6; margin: 0 0 20px; }
                a.btn { display: inline-block; background: #2563EB; color: #FFF; text-decoration: none; padding: 12px 24px; border-radius: 12px; font-weight: bold; font-size: 15px; }
            </style>
            <script>
                setTimeout(function() { window.location.href = "tayaselfquiz://auth-done?status=ok"; }, 450);
            </script>
        </head>
        <body>
            <div class="card">
                <div class="icon">✅</div>
                <h1>帳號登入成功！</h1>
                <p>已自動將您的 AI 金鑰安全導入「手機刷題不求人」，正在為您返回 App...</p>
                <a class="btn" href="tayaselfquiz://auth-done?status=ok">返回手機刷題不求人</a>
            </div>
        </body>
        </html>
    """.trimIndent()

    private fun buildFailureHtml(reason: String): String = """
        <!DOCTYPE html>
        <html lang="zh-Hant">
        <head>
            <meta charset="UTF-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1.0" />
            <title>登入未完成</title>
            <style>
                body { font-family: sans-serif; background: #F8FAFC; color: #0F172A; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; }
                .card { background: #FFF; border-radius: 20px; padding: 28px; max-width: 360px; text-align: center; box-shadow: 0 8px 24px rgba(15,23,42,0.08); }
                h1 { font-size: 20px; color: #DC2626; }
                a.btn { display: inline-block; background: #2563EB; color: #FFF; text-decoration: none; padding: 12px 24px; border-radius: 12px; font-weight: bold; margin-top: 12px; }
            </style>
        </head>
        <body>
            <div class="card">
                <h1>登入未完成</h1>
                <p>$reason</p>
                <a class="btn" href="tayaselfquiz://auth-done?status=cancel">返回手機刷題不求人</a>
            </div>
        </body>
        </html>
    """.trimIndent()
}
