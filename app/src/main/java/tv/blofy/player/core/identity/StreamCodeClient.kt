package tv.blofy.player.core.identity

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import tv.blofy.player.core.network.awaitResponse

/**
 * The code-only client never prompts for Xtream host, user or password.
 * These credentials are issued by the trusted BLOFY server, over HTTPS.
 */
object StreamCodeClient {
    data class Activated(
        val accessToken: String,
        val activatedAt: Long,
        val expiresAt: Long
    )

    // Allow a slower TLS handshake on Android 7–9 without changing certificate checks.
    // Server-issued expiry remains authoritative even if the TV clock is wrong.
    private val client = OkHttpClient.Builder()
        .dns(tv.blofy.player.core.network.BlofyActivationDns)
        .callTimeout(if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) 40 else 25, TimeUnit.SECONDS)
        .connectTimeout(if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) 15 else 8, TimeUnit.SECONDS)
        .readTimeout(if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) 30 else 20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun normalizeCode(value: String): String {
        val converted = buildString {
            for (ch in value.trim()) {
                append(
                    when (ch) {
                        in '٠'..'٩' -> ('0'.code + ch.code - '٠'.code).toChar()
                        in '۰'..'۹' -> ('0'.code + ch.code - '۰'.code).toChar()
                        else -> ch
                    }
                )
            }
        }.uppercase().replace(Regex("[\\s-]+"), "")
        return converted.takeIf {
            it.matches(Regex("[0-9]{8,12}")) ||
                it.matches(Regex("[A-F0-9]{24}"))
        } ?: ""
    }

    // Do not use the device wall clock to decide whether a code is expired:
    // Android 9 TV boxes can have incorrect time. The server owns expiry.
    data class SessionStatus(
        val active: Boolean,
        val daysRemaining: Int? = null,
        val expiresAt: Long? = null
    )

    suspend fun sessionStatus(accessToken: String): SessionStatus? =
        withContext(Dispatchers.IO) {
            val request=Request.Builder()
                .url("${StreamCodeSession.HOST}/api/v1/stream/app/session")
                .get().header("Authorization","Bearer $accessToken")
                .header("Cache-Control","no-store").build()
            try {
                client.newCall(request).awaitResponse().use { response ->
                    val source = response.body?.source() ?: return@withContext null
                    source.request(8193)
                    if (source.buffer.size > 8192) return@withContext null
                    decodeSessionStatus(response.code, source.readUtf8())
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }

    // A proxy denial, maintenance page or incomplete JSON is not an
    // authoritative subscription verdict. Never turn it into an inactive code.
    internal fun decodeSessionStatus(status: Int, raw: String): SessionStatus? {
        if (raw.length > 8192) return null
        val body = try {
            com.google.gson.JsonParser.parseString(raw).asJsonObject
        } catch (_: Exception) { return null }
        fun boolean(name: String): Boolean? = body.get(name)?.let {
            if (it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) it.asBoolean else null
        }
        fun number(name: String): Long? = body.get(name)?.let {
            if (it.isJsonPrimitive && it.asJsonPrimitive.isNumber)
                it.asString.toLongOrNull() else null
        }
        val error = body.get("error")?.let {
            if (it.isJsonPrimitive && it.asJsonPrimitive.isString) it.asString else null
        }
        if (status == 401 && boolean("ok") == false &&
            error == "stream_app_session_invalid") return SessionStatus(false)
        if (status !in 200..299 || boolean("ok") != true) return null
        return when (boolean("active")) {
            true -> SessionStatus(true,
                number("daysRemaining")?.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt(),
                number("expiresAt")?.takeIf { it > 0L })
            false -> SessionStatus(false)
            null -> null
        }
    }

    suspend fun verifySession(accessToken: String): Boolean? =
        sessionStatus(accessToken)?.active

    // Only recheck the newly issued token; never replay a redemption POST.
    // A positive server verdict remains mandatory for entering the library.
    suspend fun verifyFreshSession(accessToken: String): Boolean? =
        confirmFreshSession(check = { verifySession(accessToken) })

    // Retry only the read-only session check, never code redemption. Two
    // consecutive authoritative denials are required; a gateway failure is
    // not an inactive subscription. Bound the number of requests.
    internal suspend fun confirmFreshSession(
        check: suspend () -> Boolean?,
        pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) }
    ): Boolean? {
        var consecutiveDenials = 0
        repeat(3) { attempt ->
            when (check()) {
                true -> return true
                false -> {
                    consecutiveDenials++
                    if (consecutiveDenials == 2) return false
                }
                null -> consecutiveDenials = 0
            }
            if (attempt < 2) pause(if (attempt == 0) 400L else 1200L)
        }
        return null
    }

    suspend fun redeem(rawCode: String, deviceKey: String): Activated = withContext(Dispatchers.IO) {
        val code = normalizeCode(rawCode)
        require(code.isNotEmpty()) { "أدخل كود التفعيل الصحيح" }
        val body = JSONObject().put("code", code).put("deviceKey", deviceKey).toString()
        val request = Request.Builder()
            .url("${StreamCodeSession.HOST}/api/v1/stream/app/redeem")
            .post(body.toRequestBody(jsonType))
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()
        client.newCall(request).awaitResponse().use { response ->
            val root = runCatching { JSONObject(response.body?.string().orEmpty()) }
                .getOrElse { JSONObject() }
            if (!response.isSuccessful || !root.optBoolean("ok")) {
                error(when (response.code) {
                    409 -> "الكود مستخدم أو غير متاح. تواصل مع المسؤول"
                    429 -> "محاولات كثيرة، أعد المحاولة لاحقًا"
                    400 -> "كود غير صحيح"
                    else -> "تعذر تفعيل الكود. تحقق من الاتصال"
                })
            }
            val account = root.optJSONObject("account") ?: error("استجابة التفعيل غير مكتملة")
            val token=root.optString("accessToken")
            require(root.optString("tokenType")=="Bearer" &&
                token.matches(Regex("v1\\.[0-9a-f-]{36}\\.[A-Za-z0-9_-]{43}"))) {
                "جلسة التفعيل غير صالحة"
            }
            val activatedAt = account.optLong("activatedAt")
            val expiresAt = account.optLong("expiresAt")
            require(activatedAt > 0 && expiresAt > activatedAt) { "مدة الاشتراك غير صالحة" }
            Activated(token,activatedAt,expiresAt)
        }
    }
}
