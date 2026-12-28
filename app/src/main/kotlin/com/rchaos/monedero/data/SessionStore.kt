package com.rchaos.monedero.data

import android.content.SharedPreferences
import android.util.Base64
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Cuenta que ya entro en este telefono. La huella permite entrar sin conexion. */
data class Account(val user: UserDto, val token: String?, val salt: String, val hash: String)

/** Las preferencias llegan cifradas (ver AppModule). Nunca se guarda la contrasena. */
class SessionStore(private val prefs: SharedPreferences) {
    private val gson = Gson()
    private val _user = MutableStateFlow(currentAccount()?.user)
    val user = _user.asStateFlow()

    val currentId: String? get() = prefs.getString("current", null)
    fun account(id: String): Account? = prefs.getString("acc_$id", null)?.let { gson.fromJson(it, Account::class.java) }
    fun currentAccount(): Account? = currentId?.let(::account)?.takeIf { it.token != null }
    fun hasAccounts() = prefs.all.keys.any { it.startsWith("acc_") }
    fun byUsername(username: String): Account? = prefs.all.keys.filter { it.startsWith("acc_") }
        .mapNotNull { account(it.removePrefix("acc_")) }.firstOrNull { it.user.username == username.trim().lowercase() }

    private fun put(a: Account) = prefs.edit().putString("acc_${a.user.id}", gson.toJson(a)).commit()

    fun signIn(user: UserDto, token: String, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        put(Account(user, token, salt.b64(), derive(password, salt).b64()))
        activate(user.id)
    }

    fun activate(id: String) {
        prefs.edit().putString("current", id).commit()
        _user.value = currentAccount()?.user
    }

    fun update(user: UserDto) {
        val a = account(user.id) ?: return
        if (a.user != user) put(a.copy(user = user))
        if (currentId == user.id) _user.value = user
    }

    /** Solo cierra la pantalla: la cuenta queda para enviar lo pendiente y entrar sin conexion. */
    fun signOut() {
        prefs.edit().remove("current").commit()
        _user.value = null
    }

    fun revoke(id: String) {
        account(id)?.let { put(it.copy(token = null, hash = "")) }
        if (currentId == id) signOut()
    }

    fun matches(a: Account, password: String): Boolean = a.token != null && a.hash.isNotEmpty() &&
        MessageDigest.isEqual(derive(password, Base64.decode(a.salt, Base64.NO_WRAP)), Base64.decode(a.hash, Base64.NO_WRAP))

    private fun derive(password: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded
    private fun ByteArray.b64() = Base64.encodeToString(this, Base64.NO_WRAP)
}
