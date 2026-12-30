package com.rchaos.monedero.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UserDto(
    val id: String, val name: String, val username: String, val role: String,
    val active: Boolean = true, @SerializedName("must_change") val mustChange: Boolean = false,
    /** Solo llegan en la lista de usuarios. [seenAgo] en segundos; null si nunca se ha conectado. */
    val online: Boolean = false, @SerializedName("seen_ago") val seenAgo: Long? = null
) {
    /** En la base los roles siguen siendo "master" (gerente) y "operator" (vendedor). */
    val isMaster get() = role == "master"
    /** La cuenta master no se puede desactivar. El servidor comprueba lo mismo. */
    val isProtected get() = username == "master"
    val roleName get() = if (isMaster) "Gerente" else "Vendedor"
}

/** Tarjeta generada para imprimir. [client]: a quien pertenece; [retired]: ya fue sustituida. */
data class IssuedCard(val code: String, @SerializedName("created_at") val createdAt: Long, @SerializedName("printed_at") val printedAt: Long?, val client: String?, val retired: Boolean = false)

data class StatusDto(@SerializedName("has_users") val hasUsers: Boolean)
data class AuthDto(val token: String?, val user: UserDto?, val error: String?)
data class OpResult(val id: String, val ok: Boolean, val error: String?)
data class ClientDto(
    val id: String, @SerializedName("first_name") val firstName: String, @SerializedName("last_name") val lastName: String,
    val active: Boolean, @SerializedName("created_at") val createdAt: Long, val phone: String?, val whatsapp: String?, val deleted: Boolean = false, val pin: String?
)
data class CardDto(val code: String, @SerializedName("client_id") val clientId: String, val active: Boolean, @SerializedName("assigned_at") val assignedAt: Long)
data class MovementDto(
    val id: String, @SerializedName("client_id") val clientId: String, @SerializedName("card_code") val cardCode: String?,
    val type: String, val cents: Long, val note: String, val at: Long, val by: String,
    @SerializedName("usd_cents") val usd: Long?, @SerializedName("rate_cents") val rate: Long?, @SerializedName("fee_bp") val fee: Long?
)
data class SettingsDto(@SerializedName("opening_fee_bp") val openingFee: Long, @SerializedName("opening_usd_cents") val openingUsd: Long, @SerializedName("rate_cents") val rate: Long?, @SerializedName("totals_from") val totalsFrom: Long? = null) {
    fun defaults() = OpeningDefaults(openingUsd, openingFee, rate)
}
data class SyncDto(
    val user: UserDto, val results: List<OpResult>, val cursor: Long, val more: Boolean,
    val clients: List<ClientDto>, val cards: List<CardDto>, val movements: List<MovementDto>,
    val settings: SettingsDto?
)

interface RpcService {
    @POST("rest/v1/rpc/{fn}")
    suspend fun call(@Path("fn") fn: String, @Body body: JsonObject): JsonElement
}

class Api(baseUrl: String, key: String) {
    private val gson = Gson()
    private val service = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).writeTimeout(40, TimeUnit.SECONDS)
                .addInterceptor { it.proceed(it.request().newBuilder().header("apikey", key).build()) }
                .build()
        )
        // PostgREST elige la funcion por los nombres recibidos: los nulos tambien se envian.
        .addConverterFactory(GsonConverterFactory.create(GsonBuilder().serializeNulls().create()))
        .build().create(RpcService::class.java)

    private suspend fun <T> rpc(fn: String, type: Class<T>, vararg args: Pair<String, Any?>): T {
        val body = JsonObject().apply {
            args.forEach { (k, v) -> add(k, if (v == null) JsonNull.INSTANCE else v as? JsonElement ?: gson.toJsonTree(v)) }
        }
        try {
            return gson.fromJson(service.call(fn, body), type) ?: throw AppError.Offline()
        } catch (e: HttpException) {
            val err = runCatching { gson.fromJson(e.response()?.errorBody()?.string(), JsonObject::class.java) }.getOrNull()
            val msg = err?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
            throw when {
                msg == "SESION_INVALIDA" -> AppError.Unauthorized()
                e.code() >= 500 || e.code() == 429 || msg == null -> AppError.Offline()
                else -> AppError.Rejected(msg)
            }
        } catch (e: IOException) {
            throw AppError.Offline()
        } catch (e: JsonParseException) {
            throw AppError.Offline()
        }
    }

    suspend fun status() = rpc("app_status", StatusDto::class.java)
    suspend fun registerFirst(name: String, username: String, password: String) =
        rpc("app_register_first", AuthDto::class.java, "p_name" to name, "p_username" to username, "p_password" to password)
    suspend fun login(username: String, password: String, oldToken: String?) =
        rpc("app_login", AuthDto::class.java, "p_username" to username, "p_password" to password, "p_old_token" to oldToken)
    suspend fun changePassword(token: String, current: String, new: String) =
        rpc("app_change_password", UserDto::class.java, "p_token" to token, "p_current" to current, "p_new" to new)
    suspend fun users(token: String): List<UserDto> =
        rpc("app_list_users", Array<UserDto>::class.java, "p_token" to token).toList()
    suspend fun saveUser(token: String, id: String?, name: String, username: String, role: String, active: Boolean, password: String?) =
        rpc("app_save_user", UserDto::class.java, "p_token" to token, "p_id" to id, "p_name" to name, "p_username" to username,
            "p_role" to role, "p_active" to active, "p_password" to password)
    suspend fun presence(token: String, online: Boolean) { rpc("app_presence", JsonObject::class.java, "p_token" to token, "p_online" to online) }
    suspend fun saveSettings(token: String, d: OpeningDefaults) =
        rpc("app_save_settings", SettingsDto::class.java, "p_token" to token, "p_opening_fee_bp" to d.fee, "p_opening_usd_cents" to d.usd, "p_rate_cents" to d.rate)
    suspend fun resetTotals(token: String) = rpc("app_reset_totals", SettingsDto::class.java, "p_token" to token)
    suspend fun cards(token: String) = rpc("app_list_cards", Array<IssuedCard>::class.java, "p_token" to token).toList()
    suspend fun createCards(token: String, count: Int) = rpc("app_create_cards", Array<String>::class.java, "p_token" to token, "p_count" to count).toList()
    suspend fun markCards(token: String, codes: List<String>, printed: Boolean) =
        rpc("app_mark_cards", Array<IssuedCard>::class.java, "p_token" to token, "p_codes" to codes, "p_printed" to printed).toList()
    suspend fun sync(token: String, ops: JsonArray, cursor: Long, limit: Int = 1000) =
        rpc("app_sync", SyncDto::class.java, "p_token" to token, "p_ops" to ops, "p_cursor" to cursor, "p_limit" to limit)
}
