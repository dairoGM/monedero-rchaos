package com.rchaos.monedero.data

import androidx.room.withTransaction
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Envia la cola en orden y descarga lo que cambio en el servidor.
 *
 * Cada operacion se envia con la sesion de quien la hizo. Si esa sesion ya no vale
 * (cuenta desactivada o clave cambiada), la envia el gerente en su nombre. Mientras
 * nadie pueda enviarla la cola se detiene ahi: las siguientes podrian depender de ella.
 *
 * Si el servidor rechaza un retiro por falta de saldo, este telefono puede tener movimientos
 * que alli ya no existen: se descarga todo de nuevo y se quitan los que no lleguen.
 */
class SyncEngine(private val api: Api, private val db: WalletDb, private val session: SessionStore, private val pageSize: Int = 1000) {
    private val dao = db.dao()
    private val mutex = Mutex()
    /** Movimientos recibidos desde que se empezo a descargar; solo sirve para [REBUILD]. */
    private val received = mutableSetOf<String>()

    /** Devuelve false si quedaron cambios que necesitan que entre su autor o el gerente. */
    suspend fun sync(): Boolean = mutex.withLock {
        val me = session.currentAccount() ?: throw AppError.Unauthorized()
        val myToken = me.token!!
        var blocked = false
        // Si la descarga completa se corto a medias no se sabe que habia llegado: empieza otra vez.
        received.clear()
        if (dao.meta(REBUILD) == 1L) dao.putMeta(MetaEntity(CURSOR, 0))
        while (true) {
            val pending = if (blocked) emptyList() else dao.pending()
            val author = pending.firstOrNull()?.authorId
            val run = pending.takeWhile { it.authorId == author }.take(200)
            val cursor = dao.meta(CURSOR) ?: 0L

            val res = if (author == null || author == me.user.id) {
                try {
                    api.sync(myToken, run.json(null), cursor, pageSize)
                } catch (e: AppError.Unauthorized) {
                    session.revoke(me.user.id); throw e
                }
            } else {
                val own = session.account(author)?.token?.let { token ->
                    try { api.sync(token, run.json(null), cursor, pageSize) } catch (e: AppError.Unauthorized) { session.revoke(author); null }
                }
                own ?: if (me.user.isMaster) {
                    try { api.sync(myToken, run.json(author), cursor, pageSize) } catch (e: AppError.Unauthorized) { session.revoke(me.user.id); throw e }
                } else { blocked = true; continue }
            }
            if (res.user.id == me.user.id) session.update(res.user)
            val again = apply(run, res)
            if (!again && !res.more && run.size == pending.size) break
        }
        if (dao.meta(REBUILD) == 1L) dropMissing()
        dao.putMeta(MetaEntity(LAST_SYNC, System.currentTimeMillis())); seen()
        !blocked
    }

    /** Anota que en este momento hay conexion. */
    suspend fun seen() = dao.putMeta(MetaEntity(LAST_ONLINE, System.currentTimeMillis()))

    /** Quita los movimientos confirmados que el servidor ya no tiene. Los pendientes y los rechazados se quedan. */
    private suspend fun dropMissing() = db.withTransaction {
        (dao.syncedMovements() - received).forEach { dao.dropMovement(it) }
        dao.putMeta(MetaEntity(REBUILD, 0))
    }

    private fun List<OutboxEntity>.json(by: String?) = JsonArray().also { arr ->
        forEach { op ->
            arr.add(JsonObject().apply {
                addProperty("id", op.opId); addProperty("type", op.type)
                add("data", JsonParser.parseString(op.payload))
                if (by != null) addProperty("by", by)
            })
        }
    }

    /** Devuelve true si hay que descargar todo de nuevo (el servidor rechazo un cambio local). */
    private suspend fun apply(run: List<OutboxEntity>, res: SyncDto): Boolean = db.withTransaction {
        var reload = false
        val byId = run.associateBy { it.opId }
        res.results.forEach { r ->
            val op = byId[r.id] ?: return@forEach
            if (r.ok) {
                if (op.type == Op.MOVEMENT) dao.setMovementStatus(op.ref, MovementStatus.SYNCED)
                dao.dequeue(op.opId)
            } else if (dao.payload(op.opId) == op.payload) { // Si cambio mientras se enviaba, se vuelve a enviar.
                dao.reject(op.opId, r.error ?: "Rechazado por el servidor")
                when (op.type) {
                    Op.MOVEMENT -> {
                        dao.setMovementStatus(op.ref, MovementStatus.REJECTED)
                        if (r.error.orEmpty().startsWith(NO_FUNDS)) { dao.putMeta(MetaEntity(REBUILD, 1)); reload = true }
                    }
                    Op.CARD_ASSIGN -> { dao.dropCard(op.ref, op.clientId); reload = true }
                    else -> reload = true
                }
            }
        }
        val waiting = dao.pending()
        val dirtyClients = waiting.filter { it.type == Op.CLIENT_CREATE || it.type == Op.CLIENT_UPDATE || it.type == Op.CLIENT_DELETE }.map { it.clientId }.toSet()
        val deleting = waiting.filter { it.type == Op.CLIENT_DELETE }.map { it.clientId }.toSet()
        val dirtyCards = waiting.filter { it.type == Op.CARD_ASSIGN }.map { it.clientId }.toSet()

        dao.putClients(res.clients.filter { !it.deleted && it.id !in dirtyClients }.map { ClientEntity(it.id, it.firstName, it.lastName, it.active, it.createdAt, it.phone.orEmpty(), it.whatsapp.orEmpty(), pin = it.pin.orEmpty()) })
        // Antes que las tarjetas: una liberada puede venir ya asignada a otro cliente.
        res.clients.filter { it.deleted }.forEach { dao.purgeClient(it.id) }
        res.cards.filter { it.clientId !in deleting }.sortedBy { it.active }.forEach { c ->
            // Un cambio de tarjeta aun sin enviar manda sobre la tarjeta que conoce el servidor.
            val active = c.active && c.clientId !in dirtyCards
            if (active) dao.retireCards(c.clientId, c.code)
            dao.putCards(listOf(CardEntity(c.code, c.clientId, active, c.assignedAt)))
        }
        dao.putMovements(res.movements.filter { it.clientId !in deleting }.map {
            MovementEntity(it.id, it.clientId, it.cardCode, it.type == "in", it.cents, it.note, it.at, it.by, MovementStatus.SYNCED, it.usd, it.rate, it.fee)
        })
        if (reload) received.clear() else res.movements.mapTo(received) { it.id }
        res.settings?.let { s -> dao.putOpening(s.defaults()); s.totalsFrom?.let { dao.putMeta(MetaEntity(TOTALS_FROM, it)) } }
        dao.putMeta(MetaEntity(CURSOR, if (reload) 0 else res.cursor))
        reload
    }

    companion object {
        const val CURSOR = "cursor"
        /** 1 mientras falte terminar una descarga completa. */
        const val REBUILD = "rebuild"
        /** Asi empieza el rechazo de app_apply_op cuando el retiro supera el saldo del servidor. */
        const val NO_FUNDS = "Saldo insuficiente"
        const val LAST_SYNC = "last_sync"
        const val LAST_ONLINE = "last_online"
        const val OPENING_FEE = "opening_fee"
        const val OPENING_USD = "opening_usd"
        const val OPENING_RATE = "opening_rate"
        const val TOTALS_FROM = "totals_from"
    }
}

object Op {
    const val CLIENT_CREATE = "client_create"
    const val CLIENT_UPDATE = "client_update"
    const val CLIENT_DELETE = "client_delete"
    const val CARD_ASSIGN = "card_assign"
    const val MOVEMENT = "movement"
}
