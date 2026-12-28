package com.rchaos.monedero.data

import androidx.room.withTransaction
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Comprobante: el cliente y su saldo tal como estaban antes del movimiento. */
data class Receipt(val movement: MovementEntity, val client: ClientRow, val before: Long)

sealed interface CardLookup {
    data object Free : CardLookup
    data class Owned(val client: ClientRow) : CardLookup
    /** Tarjeta perdida o cambiada: ya no sirve y no se puede reutilizar. */
    data class Retired(val client: ClientRow) : CardLookup
}

/** Toda operacion se guarda primero en el telefono, junto con su entrada en la cola. */
class WalletRepository(private val db: WalletDb, private val session: SessionStore) {
    private val dao = db.dao()
    val clients: Flow<List<ClientRow>> = dao.clients()
    val outbox = dao.outbox()
    val lastSync = dao.metaFlow(SyncEngine.LAST_SYNC)
    fun client(id: String) = dao.client(id)
    fun movements(id: String) = dao.movements(id)
    fun recent(n: Int) = dao.recent(n)
    fun totalsFrom(from: Long) = dao.totalsFrom(from)

    suspend fun lookup(code: String): CardLookup {
        val card = dao.card(code) ?: return CardLookup.Free
        val client = dao.clientNow(card.clientId) ?: return CardLookup.Free
        return if (card.active) CardLookup.Owned(client) else CardLookup.Retired(client)
    }

    suspend fun createClient(firstName: String, lastName: String, code: String): String = db.withTransaction {
        val first = clean(firstName, "el nombre"); val last = clean(lastName, "los apellidos")
        requireFree(code)
        val id = UUID.randomUUID().toString(); val now = System.currentTimeMillis()
        dao.putClients(listOf(ClientEntity(id, first, last, true, now)))
        enqueue(Op.CLIENT_CREATE, id, id, "$first $last", "Cliente nuevo", mapOf("id" to id, "first_name" to first, "last_name" to last, "at" to now))
        putCard(id, code, "$first $last", now)
        id
    }

    suspend fun assignCard(clientId: String, code: String) = db.withTransaction {
        val c = dao.clientNow(clientId) ?: throw AppError.Rejected("El cliente no existe")
        if (c.cardCode != null) requireMaster()
        requireFree(code)
        dao.retireCards(clientId, code)
        putCard(clientId, code, c.name, System.currentTimeMillis())
    }

    suspend fun updateClient(id: String, firstName: String, lastName: String, active: Boolean) = db.withTransaction {
        requireMaster()
        val first = clean(firstName, "el nombre"); val last = clean(lastName, "los apellidos")
        val c = dao.clientNow(id) ?: throw AppError.Rejected("El cliente no existe")
        if (c.firstName == first && c.lastName == last && c.active == active) return@withTransaction
        dao.putClients(listOf(ClientEntity(id, first, last, active, c.createdAt)))
        val what = if (active == c.active) "Datos del cliente" else if (active) "Cliente reactivado" else "Cliente desactivado"
        enqueue(Op.CLIENT_UPDATE, id, id, "$first $last", what, mapOf("id" to id, "first_name" to first, "last_name" to last, "active" to active))
    }

    suspend fun addMovement(clientId: String, isIn: Boolean, cents: Long, note: String): Receipt = db.withTransaction {
        val user = me()
        val c = dao.clientNow(clientId) ?: throw AppError.Rejected("El cliente no existe")
        if (!c.active) throw AppError.Rejected("El cliente está desactivado")
        if (cents <= 0 || cents > Money.MAX_CENTS) throw AppError.Rejected("Escribe un importe mayor que cero")
        if (!isIn && cents > c.balance) throw AppError.Rejected("Saldo insuficiente. Disponible: ${Money.show(c.balance)}")
        val m = MovementEntity(UUID.randomUUID().toString(), clientId, c.cardCode, isIn, cents, note.trim().take(200),
            System.currentTimeMillis(), user.name, MovementStatus.PENDING)
        dao.putMovements(listOf(m))
        enqueue(Op.MOVEMENT, clientId, m.id, c.name, (if (isIn) "Asignación " else "Retiro ") + Money.signed(cents, isIn),
            mapOf("id" to m.id, "client_id" to clientId, "card_code" to c.cardCode, "type" to if (isIn) "in" else "out", "cents" to cents, "note" to m.note, "at" to m.at))
        Receipt(m, c, c.balance)
    }

    suspend fun dismiss(opId: String) = dao.dequeue(opId)

    private suspend fun putCard(clientId: String, code: String, name: String, at: Long) {
        dao.putCards(listOf(CardEntity(code, clientId, true, at)))
        enqueue(Op.CARD_ASSIGN, clientId, code, name, "Tarjeta $code", mapOf("client_id" to clientId, "code" to code, "at" to at))
    }

    private suspend fun requireFree(code: String) {
        if (CardCode.parse(code) != code) throw AppError.Rejected("Ese código no es de una tarjeta RCHAO’S")
        if (dao.card(code) != null) throw AppError.Rejected("Esta tarjeta ya fue asignada a un cliente")
    }

    private fun me() = session.user.value ?: throw AppError.Unauthorized()
    private fun requireMaster() { if (!me().isMaster) throw AppError.Rejected("Solo la cuenta master puede hacer esto") }
    private fun clean(s: String, what: String) = s.trim().replace(Regex("\\s+"), " ").take(80).ifEmpty { throw AppError.Rejected("Escribe $what") }

    private suspend fun enqueue(type: String, clientId: String, ref: String, label: String, detail: String, data: Map<String, Any?>) =
        dao.enqueue(OutboxEntity(opId = UUID.randomUUID().toString(), type = type, clientId = clientId, ref = ref, payload = Gson().toJson(data),
            authorId = me().id, createdAt = System.currentTimeMillis(), label = label, detail = detail))
}

class AuthRepository(private val api: Api, private val session: SessionStore) {
    val user = session.user

    fun hasAccounts() = session.hasAccounts()

    /** null si no hay conexion para saberlo. */
    suspend fun needsMaster(): Boolean? = try { !api.status().hasUsers } catch (e: AppError) { null }

    suspend fun register(name: String, username: String, password: String) =
        accept(api.registerFirst(name.trim(), username, password), password)

    suspend fun login(username: String, password: String) {
        val known = session.byUsername(username)
        try {
            accept(api.login(username, password, known?.token), password)
        } catch (e: AppError.Offline) {
            if (known == null) throw AppError.Rejected("Sin conexión. La primera vez que entras en este teléfono hace falta internet.")
            if (!session.matches(known, password)) throw AppError.Rejected("Usuario o contraseña incorrectos")
            session.activate(known.user.id)
        }
    }

    private fun accept(r: AuthDto, password: String) {
        if (r.error != null || r.token == null || r.user == null) throw AppError.Rejected(r.error ?: "Respuesta no válida del servidor")
        session.signIn(r.user, r.token, password)
    }

    suspend fun changePassword(current: String, new: String) {
        val token = token()
        session.signIn(guard { api.changePassword(token, current, new) }, token, new)
    }

    suspend fun users() = guard { api.users(token()) }
    suspend fun saveUser(id: String?, name: String, username: String, role: String, active: Boolean, password: String?) =
        guard { api.saveUser(token(), id, name.trim(), username, role, active, password?.ifEmpty { null }) }.also(session::update)

    fun logout() = session.signOut()
    private fun token() = session.currentAccount()?.token ?: throw AppError.Unauthorized()
    private suspend fun <T> guard(block: suspend () -> T): T = try { block() } catch (e: AppError.Unauthorized) {
        session.currentId?.let(session::revoke); throw e
    }
}
