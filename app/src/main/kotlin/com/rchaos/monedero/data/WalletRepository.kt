package com.rchaos.monedero.data

import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID

private const val STRICT = "strict"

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
    /** Ultima vez que hubo conexion. Al actualizar la app aun no esta anotada: vale la ultima sincronizacion. */
    val lastOnline: Flow<Long?> = combine(dao.metaFlow(SyncEngine.LAST_ONLINE), lastSync) { seen, sync -> seen ?: sync }
    val lastRate = dao.lastRate()
    val opening: Flow<OpeningDefaults> = combine(dao.metaFlow(SyncEngine.OPENING_USD), dao.metaFlow(SyncEngine.OPENING_FEE), dao.metaFlow(SyncEngine.OPENING_RATE)) { usd, fee, rate ->
        OpeningDefaults().let { OpeningDefaults(usd ?: it.usd, fee ?: it.fee, rate) }
    }
    /** Valores que aparecen al asignar: sin tasa configurada se propone la ultima usada. */
    val suggested: Flow<OpeningDefaults> = combine(opening, lastRate) { o, last -> if (o.rate == null) o.copy(rate = last) else o }
    suspend fun keepOpening(d: OpeningDefaults) = dao.putOpening(d)
    fun client(id: String) = dao.client(id)
    fun movements(id: String) = dao.movements(id)
    fun recent(n: Int, onlyOut: Boolean = false) = dao.recent(n, onlyOut)
    /** Totales desde [day] o desde el ultimo reinicio, si fue despues; en ese caso trae tambien su hora. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun totals(day: Long): Flow<Pair<DayTotals, Long?>> = dao.metaFlow(SyncEngine.TOTALS_FROM).distinctUntilChanged().flatMapLatest { r ->
        val reset = r?.takeIf { it >= day }
        dao.totalsFrom(reset?.plus(1) ?: day).map { it to reset }
    }
    suspend fun keepTotalsReset(at: Long) = dao.putMeta(MetaEntity(SyncEngine.TOTALS_FROM, at))

    suspend fun lookup(code: String): CardLookup {
        val card = dao.card(code) ?: return CardLookup.Free
        val client = dao.clientNow(card.clientId) ?: return CardLookup.Free
        return if (card.active) CardLookup.Owned(client) else CardLookup.Retired(client)
    }

    /** [opening]: primera entrega del cliente, con su % de apertura. */
    suspend fun createClient(firstName: String, lastName: String, code: String, phone: String = "", whatsapp: String = "", opening: Exchange? = null, pin: String = Check.newPin()): String = db.withTransaction {
        requireMaster()
        val first = clean(firstName, "el nombre"); val last = clean(lastName, "los apellidos")
        val tel = phone(phone); val wa = phone(whatsapp)
        requirePin(pin); requireFree(code)
        val id = UUID.randomUUID().toString(); val now = System.currentTimeMillis()
        dao.putClients(listOf(ClientEntity(id, first, last, true, now, tel, wa, pin = pin)))
        enqueue(Op.CLIENT_CREATE, id, id, "$first $last", "Cliente nuevo", 
            mapOf("id" to id, "first_name" to first, "last_name" to last, "phone" to tel, "whatsapp" to wa, "pin" to pin, "at" to now))
        putCard(id, code, "$first $last", now)
        if (opening != null) record(id, true, opening.cents, "", ex = opening)
        id
    }

    suspend fun assignCard(clientId: String, code: String) = db.withTransaction {
        requireMaster()
        val c = dao.clientNow(clientId) ?: throw AppError.Rejected("El cliente no existe")
        requireFree(code)
        dao.retireCards(clientId, code)
        putCard(clientId, code, c.name, System.currentTimeMillis())
    }

    suspend fun updateClient(id: String, firstName: String, lastName: String, active: Boolean, phone: String? = null, whatsapp: String? = null, pin: String? = null) = db.withTransaction {
        requireMaster()
        val c = dao.clientNow(id) ?: throw AppError.Rejected("El cliente no existe")
        // Un nombre guardado antes de existir la validacion no debe impedir desactivar al cliente.
        val first = if (firstName == c.firstName) firstName else clean(firstName, "el nombre")
        val last = if (lastName == c.lastName) lastName else clean(lastName, "los apellidos")
        val tel = phone?.let(::phone) ?: c.phone; val wa = whatsapp?.let(::phone) ?: c.whatsapp
        // Un cliente anterior al PIN se puede seguir editando sin ponerselo.
        val code = pin ?: c.pin; if (code != c.pin) requirePin(code, id)
        if (c.firstName == first && c.lastName == last && c.active == active && c.phone == tel && c.whatsapp == wa && c.pin == code) return@withTransaction
        dao.putClients(listOf(ClientEntity(id, first, last, active, c.createdAt, tel, wa, pin = code)))
        val what = if (active == c.active) "Datos del cliente" else if (active) "Cliente reactivado" else "Cliente desactivado"
        enqueue(Op.CLIENT_UPDATE, id, id, "$first $last", what, 
            mapOf("id" to id, "first_name" to first, "last_name" to last, "phone" to tel, "whatsapp" to wa, "pin" to code, "active" to active))
    }

    suspend fun pins(except: String = ""): Set<String> = dao.pins(except).toSet()
    private suspend fun requirePin(pin: String, except: String = "") { Check.pin(pin, dao.pins(except))?.let { throw AppError.Rejected(it) } }

    /** Borra al cliente con sus movimientos, aqui y en el servidor. Sus tarjetas quedan libres para otro. */
    suspend fun deleteClient(id: String) = db.withTransaction {
        requireMaster()
        val c = dao.clientNow(id) ?: throw AppError.Rejected("El cliente no existe")
        dao.purgeClient(id)
        enqueue(Op.CLIENT_DELETE, id, id, c.name, "Cliente eliminado", mapOf("id" to id, "at" to System.currentTimeMillis()))
    }

    /** Entrega en USD: se acredita en CUP con la tasa de ese momento. Exige el [pin] del cliente. Solo el gerente. */
    suspend fun deposit(clientId: String, ex: Exchange, note: String, pin: String): Receipt = db.withTransaction {
        requireMaster(); checkPin(clientId, pin); record(clientId, true, ex.cents, note, ex = ex)
    }

    /** Retiro en CUP. Exige el [pin] del cliente. [strict]: el servidor lo rechaza si ya no hay saldo; despues de enviarlo hay que llamar a [settle]. */
    suspend fun withdraw(clientId: String, cents: Long, note: String, pin: String, strict: Boolean = false): Receipt = db.withTransaction {
        checkPin(clientId, pin); record(clientId, false, cents, note, strict = strict)
    }

    private suspend fun checkPin(clientId: String, pin: String) {
        val c = dao.clientNow(clientId) ?: throw AppError.Rejected("El cliente no existe")
        if (c.pin.isEmpty()) throw AppError.Rejected("Este cliente no tiene PIN")
        if (pin != c.pin) throw AppError.Rejected("PIN inválido")
    }

    private suspend fun record(clientId: String, isIn: Boolean, cents: Long, note: String, ex: Exchange? = null, strict: Boolean = false): Receipt {
        val user = me()
        val c = dao.clientNow(clientId) ?: throw AppError.Rejected("El cliente no existe")
        if (!c.active) throw AppError.Rejected("El cliente está desactivado")
        if (cents <= 0) throw AppError.Rejected("Escribe un importe mayor que cero")
        if (cents > Money.MAX_CENTS) throw AppError.Rejected("El importe es demasiado grande")
        if (!isIn && cents > c.balance) throw AppError.Rejected("Saldo insuficiente. Disponible: ${Money.show(c.balance)}")
        val m = MovementEntity(UUID.randomUUID().toString(), clientId, c.cardCode, isIn, cents, note.trim().take(200),
            System.currentTimeMillis(), user.name, MovementStatus.PENDING, ex?.usd, ex?.rate, ex?.fee)
        dao.putMovements(listOf(m))
        val what = if (!isIn) "Retiro" else if (ex?.fee != null) "Apertura" else "Asignación"
        enqueue(Op.MOVEMENT, clientId, m.id, c.name, "$what ${Money.signed(cents, isIn)}", buildMap {
            put("id", m.id); put("client_id", clientId); put("card_code", c.cardCode); put("type", if (isIn) "in" else "out")
            put("cents", cents); put("note", m.note); put("at", m.at)
            if (ex != null) { put("usd_cents", ex.usd); put("rate_cents", ex.rate); if (ex.fee != null) put("fee_bp", ex.fee) }
            if (strict) put(STRICT, true)
        })
        return Receipt(m, c, c.balance)
    }

    /**
     * Cierra un retiro enviado con strict. Si el servidor lo rechazo, no ocurrio: se borra y se
     * informa. Si no hubo respuesta, pasa a ser un retiro sin conexion y el servidor lo aceptara.
     */
    suspend fun settle(r: Receipt) {
        val error = db.withTransaction {
            val op = dao.queued(r.movement.id) ?: return@withTransaction null
            if (op.error == null) {
                dao.setPayload(op.opId, JsonParser.parseString(op.payload).asJsonObject.apply { remove(STRICT) }.toString())
                return@withTransaction null
            }
            dao.dequeue(op.opId); dao.dropMovement(r.movement.id)
            // El saldo que vale es el del servidor, que viene en su respuesta: el de este telefono puede estar atrasado.
            if (!op.error.startsWith(SyncEngine.NO_FUNDS)) op.error
            else "No se cobró: el saldo ya no alcanza. ${op.error.substringAfter(". ")}"
        }
        if (error != null) throw AppError.Rejected(error)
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
    private fun requireMaster() { if (!me().isMaster) throw AppError.Rejected("Solo el gerente puede hacer esto") }
    private fun clean(s: String, what: String) = Check.tidy(s).also { v -> Check.name(v, what)?.let { throw AppError.Rejected(it) } }
    private fun phone(s: String) = Check.phone(s)?.let { throw AppError.Rejected(it) } ?: Check.digits(s)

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
        accept(api.registerFirst(Check.tidy(name), username, password), password)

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
        guard { api.saveUser(token(), id, Check.tidy(name), username, role, active, password?.ifEmpty { null }) }.also(session::update)

    // Tarjetas para imprimir: solo existen en el servidor.
    suspend fun cards() = guard { api.cards(token()) }
    suspend fun createCards(count: Int) = guard { api.createCards(token(), count) }
    suspend fun markCards(codes: List<String>, printed: Boolean) = guard { api.markCards(token(), codes, printed) }

    suspend fun resetTotals(): Long = guard { api.resetTotals(token()) }.totalsFrom ?: 0
    suspend fun saveOpening(d: OpeningDefaults) = guard { api.saveSettings(token(), d) }.defaults()

    fun logout() = session.signOut()
    private fun token() = session.currentAccount()?.token ?: throw AppError.Unauthorized()
    private suspend fun <T> guard(block: suspend () -> T): T = try { block() } catch (e: AppError.Unauthorized) {
        session.currentId?.let(session::revoke); throw e
    }
}
