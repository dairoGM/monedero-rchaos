package com.rchaos.monedero.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "clients")
data class ClientEntity(
    @PrimaryKey val id: String, val firstName: String, val lastName: String, val active: Boolean, val createdAt: Long,
    @ColumnInfo(defaultValue = "") val phone: String = "", @ColumnInfo(defaultValue = "") val whatsapp: String = "",
    /** Hasta la version 1.8.3 los eliminados se conservaban ocultos. Ahora se borran: ver [WalletDao.purgeClient]. */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    /** Vacio en los clientes anteriores a la version 1.6. */
    @ColumnInfo(defaultValue = "") val pin: String = ""
)

@Entity(tableName = "cards", indices = [Index("clientId")])
data class CardEntity(@PrimaryKey val code: String, val clientId: String, val active: Boolean, val assignedAt: Long)

object MovementStatus { const val SYNCED = 0; const val PENDING = 1; const val REJECTED = 2 }

@Entity(tableName = "movements", indices = [Index("clientId", "at"), Index("at")])
data class MovementEntity(
    @PrimaryKey val id: String, val clientId: String, val cardCode: String?, val isIn: Boolean, val cents: Long,
    val note: String, val at: Long, val by: String, val status: Int,
    /** Ver [Exchange]. Nulos en los retiros y en lo anterior a la version 1.3. */
    val usd: Long? = null, val rate: Long? = null, val fee: Long? = null
) {
    val exchange get() = if (usd != null && rate != null) Exchange(usd, rate, fee) else null
}

/** Cola de cambios hechos en este telefono que el servidor aun no ha confirmado. */
@Entity(tableName = "outbox", indices = [Index("opId", unique = true)])
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val opId: String, val type: String, val clientId: String, val ref: String, val payload: String,
    val authorId: String, val createdAt: Long, val label: String, val detail: String, val error: String? = null
)

@Entity(tableName = "meta")
data class MetaEntity(@PrimaryKey val key: String, val value: Long)

data class ClientRow(
    val id: String, val firstName: String, val lastName: String, val active: Boolean, val createdAt: Long,
    val cardCode: String?, val cardAt: Long?, val balance: Long, val phone: String = "", val whatsapp: String = "", val pin: String = ""
) {
    val name get() = "$firstName $lastName"
}

data class RecentRow(val id: String, val clientId: String, val name: String, val isIn: Boolean, val cents: Long, val at: Long, val status: Int)
/** Importes en centesimas; [usdIn] es lo recibido en USD. */
data class DayTotals(val totalIn: Long, val totalOut: Long, val usdIn: Long)

private const val CLIENT_ROW = """SELECT c.id, c.firstName, c.lastName, c.active, c.createdAt, c.phone, c.whatsapp, c.pin, k.code AS cardCode, k.assignedAt AS cardAt,
    COALESCE((SELECT SUM(CASE WHEN m.isIn THEN m.cents ELSE -m.cents END) FROM movements m WHERE m.clientId = c.id AND m.status < 2), 0) AS balance
    FROM clients c LEFT JOIN cards k ON k.clientId = c.id AND k.active = 1"""

@Dao
interface WalletDao {
    @Query("$CLIENT_ROW WHERE c.deleted = 0 ORDER BY c.active DESC, c.firstName COLLATE NOCASE, c.lastName COLLATE NOCASE")
    fun clients(): Flow<List<ClientRow>>
    @Query("$CLIENT_ROW WHERE c.id = :id AND c.deleted = 0") fun client(id: String): Flow<ClientRow?>
    @Query("$CLIENT_ROW WHERE c.id = :id AND c.deleted = 0") suspend fun clientNow(id: String): ClientRow?
    /** Los PIN de los demas clientes. */
    @Query("SELECT pin FROM clients WHERE pin <> '' AND deleted = 0 AND id <> :except") suspend fun pins(except: String): List<String>
    @Query("SELECT * FROM cards WHERE code = :code") suspend fun card(code: String): CardEntity?
    @Query("SELECT * FROM movements WHERE clientId = :id ORDER BY at DESC, id DESC") fun movements(id: String): Flow<List<MovementEntity>>
    @Query("""SELECT m.id, m.clientId, c.firstName || ' ' || c.lastName AS name, m.isIn, m.cents, m.at, m.status
        FROM movements m JOIN clients c ON c.id = m.clientId AND c.deleted = 0 WHERE m.status < 2 AND (m.isIn = 0 OR NOT :onlyOut) ORDER BY m.at DESC, m.id DESC LIMIT :n""")
    fun recent(n: Int, onlyOut: Boolean): Flow<List<RecentRow>>
    @Query("""SELECT COALESCE(SUM(CASE WHEN isIn THEN cents ELSE 0 END), 0) AS totalIn,
        COALESCE(SUM(CASE WHEN isIn THEN 0 ELSE cents END), 0) AS totalOut,
        COALESCE(SUM(CASE WHEN isIn THEN usd END), 0) AS usdIn FROM movements WHERE at >= :from AND status < 2""")
    fun totalsFrom(from: Long): Flow<DayTotals>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putClients(x: List<ClientEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCards(x: List<CardEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMovements(x: List<MovementEntity>)
    @Query("UPDATE cards SET active = 0 WHERE clientId = :clientId AND code <> :except") suspend fun retireCards(clientId: String, except: String)
    @Query("DELETE FROM cards WHERE code = :code AND clientId = :clientId") suspend fun dropCard(code: String, clientId: String)
    @Query("DELETE FROM cards WHERE clientId = :clientId") suspend fun dropCards(clientId: String)
    @Query("DELETE FROM movements WHERE clientId = :clientId") suspend fun dropMovements(clientId: String)
    @Query("DELETE FROM clients WHERE id = :id") suspend fun dropClient(id: String)
    /** Borra al cliente con sus tarjetas y movimientos. La cola no se toca: el servidor debe enterarse, o rechazar lo que quede. */
    @Transaction suspend fun purgeClient(id: String) { dropMovements(id); dropCards(id); dropClient(id) }
    @Query("UPDATE movements SET status = :status WHERE id = :id") suspend fun setMovementStatus(id: String, status: Int)
    @Query("DELETE FROM movements WHERE id = :id") suspend fun dropMovement(id: String)
    @Query("SELECT id FROM movements WHERE status = 0") suspend fun syncedMovements(): List<String>

    /** Ultima tasa usada en cualquier telefono. */
    @Query("SELECT rate FROM movements WHERE rate IS NOT NULL AND status < 2 ORDER BY at DESC, id DESC LIMIT 1") fun lastRate(): Flow<Long?>

    @Insert suspend fun enqueue(x: OutboxEntity)
    @Query("SELECT * FROM outbox ORDER BY seq") fun outbox(): Flow<List<OutboxEntity>>
    @Query("SELECT * FROM outbox WHERE error IS NULL ORDER BY seq") suspend fun pending(): List<OutboxEntity>
    @Query("DELETE FROM outbox WHERE opId = :opId") suspend fun dequeue(opId: String)
    @Query("UPDATE outbox SET error = :error WHERE opId = :opId") suspend fun reject(opId: String, error: String)
    @Query("SELECT * FROM outbox WHERE ref = :ref") suspend fun queued(ref: String): OutboxEntity?
    @Query("SELECT payload FROM outbox WHERE opId = :opId") suspend fun payload(opId: String): String?
    @Query("UPDATE outbox SET payload = :payload WHERE opId = :opId") suspend fun setPayload(opId: String, payload: String)

    @Query("SELECT value FROM meta WHERE `key` = :key") suspend fun meta(key: String): Long?
    @Query("SELECT value FROM meta WHERE `key` = :key") fun metaFlow(key: String): Flow<Long?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMeta(x: MetaEntity)
    @Transaction suspend fun putOpening(d: OpeningDefaults) {
        putMeta(MetaEntity(SyncEngine.OPENING_USD, d.usd)); putMeta(MetaEntity(SyncEngine.OPENING_FEE, d.fee))
        d.rate?.let { putMeta(MetaEntity(SyncEngine.OPENING_RATE, it)) }
    }
}

/** Lo que descargo una version anterior no trae los datos nuevos: se vuelve a pedir todo. */
class Redownload : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL("DELETE FROM meta WHERE `key` = '${SyncEngine.CURSOR}'")
}

@Database(entities = [ClientEntity::class, CardEntity::class, MovementEntity::class, OutboxEntity::class, MetaEntity::class], version = 5,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3, spec = Redownload::class), AutoMigration(from = 3, to = 4, spec = Redownload::class),
        AutoMigration(from = 4, to = 5, spec = Redownload::class)])
abstract class WalletDb : RoomDatabase() {
    abstract fun dao(): WalletDao
}
