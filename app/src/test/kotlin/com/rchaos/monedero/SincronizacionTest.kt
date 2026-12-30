package com.rchaos.monedero

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rchaos.monedero.data.*
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RC
import java.net.HttpURLConnection
import java.net.URL

/** Atajo de las pruebas: asigna a tasa 1, o retira. */
private suspend fun WalletRepository.addMovement(id: String, isIn: Boolean, cents: Long, note: String, strict: Boolean = false) =
    if (isIn) deposit(id, Exchange(cents, 1_00), note, pinOf(id)) else withdraw(id, cents, note, pinOf(id), strict)
private suspend fun WalletRepository.pinOf(id: String) = client(id).first()?.pin.orEmpty()

/** Dos telefonos contra el esquema real (supabase/test/servidor.mjs). Necesita MONEDERO_URL. */
@RunWith(RobolectricTestRunner::class)
@RC(application = Application::class)
class SincronizacionTest {
    private val url = System.getProperty("monedero.url").orEmpty()
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private var n = 0

    inner class Phone(page: Int = 1000) {
        val session = SessionStore(ctx.getSharedPreferences("tel${n++}", 0))
        val db = Room.inMemoryDatabaseBuilder(ctx, WalletDb::class.java).build()
        val wallet = WalletRepository(db, session)
        val auth = AuthRepository(Api(url, "x"), session)
        val offAuth = AuthRepository(Api("http://127.0.0.1:9/", "x"), session)
        val engine = SyncEngine(Api(url, "x"), db, session, page)
        val offline = SyncEngine(Api("http://127.0.0.1:9/", "x"), db, session)
        suspend fun balance(id: String) = db.dao().clientNow(id)!!.balance
        suspend fun outbox() = db.dao().outbox().first()
    }

    private fun post(path: String) = (URL(url + path).openConnection() as HttpURLConnection).run { requestMethod = "POST"; doOutput = true; outputStream.close(); assertEquals(200, responseCode) }
    private suspend fun rejects(text: String, block: suspend () -> Unit) {
        try { block() } catch (e: AppError) { assertTrue("${e.message}", e.message!!.contains(text)); return }
        fail("se esperaba: $text")
    }

    @Before fun reset() { assumeTrue("sin MONEDERO_URL", url.isNotEmpty()); post("__reset") }

    /** Telefono A con el gerente y telefono B con un vendedor, salvo que [role] diga otra cosa. */
    private suspend fun pair(page: Int = 1000, role: String = "operator"): Pair<Phone, Phone> {
        val a = Phone(); val b = Phone(page)
        assertEquals(true, a.auth.needsMaster())
        a.auth.register("Lisandra Gómez", "master", "clave-master")
        a.auth.saveUser(null, "Ernesto Ruiz", "ernesto", role, true, "clave-ernesto")
        b.auth.login("ernesto", "clave-ernesto")
        assertTrue(b.session.user.value!!.mustChange)
        b.auth.changePassword("clave-ernesto", "nueva-ernesto")
        assertFalse(b.session.user.value!!.mustChange)
        return a to b
    }

    @Test fun trabajaSinConexionYLuegoSincroniza() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient(" Yaneisy ", "Morales  Peña", "RC-000148-7K2M")
        a.wallet.addMovement(id, true, 5000_00, "efectivo"); a.wallet.addMovement(id, false, 850_25, "")
        rejects("servidor") { a.offline.sync() }
        assertEquals(4, a.outbox().size); assertEquals(4149_75, a.balance(id))
        assertTrue(a.engine.sync()); assertTrue(a.outbox().isEmpty())
        b.engine.sync()
        assertEquals(4149_75, b.balance(id))
        val r = b.wallet.lookup("RC-000148-7K2M") as CardLookup.Owned
        assertEquals("Yaneisy Morales Peña", r.client.name)
        assertEquals(setOf("Lisandra Gómez"), b.wallet.movements(id).first().map { it.by }.toSet())
    }

    @Test fun respuestaPerdidaNoDuplicaElCobro() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); a.wallet.addMovement(id, true, 100_00, ""); a.engine.sync()
        a.wallet.addMovement(id, false, 30_00, ""); post("__cortar")
        rejects("servidor") { a.engine.sync() }; post("__cortar")
        assertEquals(1, a.outbox().size)
        a.engine.sync(); b.engine.sync()
        assertEquals(70_00, a.balance(id)); assertEquals(70_00, b.balance(id)); assertEquals(2, b.wallet.movements(id).first().size)
    }

    @Test fun mismaTarjetaAsignadaEnDosTelefonosSinConexion() = runBlocking {
        val (a, b) = pair(role = "master")
        val ana = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA")
        val beto = b.wallet.createClient("Beto", "Sosa", "RC-000001-AAAA"); b.wallet.addMovement(beto, true, 50_00, "")
        a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertTrue(b.outbox().single().error!!.contains("ya pertenece a Ana Ruiz"))
        for (p in listOf(a, b)) {
            assertEquals(ana, (p.wallet.lookup("RC-000001-AAAA") as CardLookup.Owned).client.id)
            assertNull(p.db.dao().clientNow(beto)!!.cardCode); assertEquals(50_00, p.balance(beto))
        }
        b.wallet.assignCard(beto, "RC-000002-BBBB"); b.engine.sync(); a.engine.sync()
        assertEquals("RC-000002-BBBB", a.db.dao().clientNow(beto)!!.cardCode)
    }

    @Test fun dobleGastoSinConexionQuedaVisibleEnNegativo() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); a.wallet.addMovement(id, true, 100_00, ""); a.engine.sync(); b.engine.sync()
        rejects("Saldo insuficiente") { a.wallet.addMovement(id, false, 100_01, "") }
        rejects("mayor que cero") { a.wallet.addMovement(id, true, 0, "") }
        a.wallet.addMovement(id, false, 80_00, ""); b.wallet.addMovement(id, false, 60_00, "")
        a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertEquals(-40_00, a.balance(id)); assertEquals(-40_00, b.balance(id))
    }

    @Test fun cambioDeTarjetaConservaSaldoYAnulaLaVieja() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); a.wallet.addMovement(id, true, 100_00, ""); a.engine.sync(); b.engine.sync()
        rejects("gerente") { b.wallet.assignCard(id, "RC-000002-BBBB") }
        rejects("gerente") { b.wallet.updateClient(id, "Xenia", "Yera", true) }
        a.wallet.assignCard(id, "RC-000002-BBBB"); a.wallet.updateClient(id, "Ana María", "Ruiz", true)
        a.engine.sync(); b.engine.sync()
        assertTrue(b.wallet.lookup("RC-000001-AAAA") is CardLookup.Retired)
        val c = (b.wallet.lookup("RC-000002-BBBB") as CardLookup.Owned).client
        assertEquals("Ana María Ruiz", c.name); assertEquals(100_00, c.balance); assertEquals(1, b.wallet.clients.first().size)
        rejects("ya fue asignada") { a.wallet.createClient("Otro", "Más", "RC-000001-AAAA") }
        a.wallet.updateClient(id, "Ana María", "Ruiz", false); a.engine.sync(); b.engine.sync()
        rejects("desactivado") { b.wallet.addMovement(id, false, 1, "") }
    }

    @Test fun elVendedorSoloRetira() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA", pin = "0482"); a.wallet.addMovement(id, true, 100_00, ""); a.engine.sync(); b.engine.sync()
        rejects("gerente") { b.wallet.createClient("Beto", "Sosa", "RC-000002-BBBB") }
        rejects("gerente") { b.wallet.deposit(id, Exchange(10_00, 950_00), "", "0482") }
        rejects("gerente") { b.wallet.deleteClient(id) }
        assertTrue(b.outbox().isEmpty())
        // Lo que solo esta en el servidor lo rechaza el servidor.
        rejects("gerente") { b.auth.users() }; rejects("gerente") { b.auth.saveOpening(OpeningDefaults()) }; rejects("gerente") { b.auth.resetTotals() }
        rejects("gerente") { b.auth.cards() }; rejects("gerente") { b.auth.createCards(1) }; rejects("gerente") { b.auth.markCards(listOf("RC-000101-AAAA"), true) }
        rejects("PIN inválido") { b.wallet.withdraw(id, 30_00, "", "1111") }
        b.wallet.withdraw(id, 30_00, "", "0482"); b.engine.sync(); a.engine.sync()
        assertTrue(b.outbox().isEmpty()); assertEquals(70_00L, a.balance(id))
        assertEquals(listOf(30_00L), b.wallet.recent(5, onlyOut = true).first().map { it.cents }); assertEquals(2, b.wallet.recent(5).first().size)
    }

    @Test fun tarjetasGeneradas() = runBlocking {
        val (a, _) = pair()
        assertTrue(a.auth.cards().isEmpty())
        val codes = a.auth.createCards(3)
        assertEquals(3, codes.toSet().size); codes.forEach { assertEquals(it, CardCode.parse(it)) }
        val id = a.wallet.createClient("Ana", "Ruiz", codes[0]); a.engine.sync()
        val list = a.auth.markCards(codes.take(2), true)
        assertEquals(codes.toSet(), list.filter { it.code in codes }.map { it.code }.toSet()); assertEquals(codes.take(2).toSet(), list.filter { it.printedAt != null }.map { it.code }.toSet())
        assertEquals("Ana Ruiz", list.first { it.code == codes[0] }.client); assertNull(list.first { it.code == codes[1] }.client)
        assertTrue(a.auth.markCards(codes, false).all { it.printedAt == null })
        a.wallet.assignCard(id, codes[1]); a.engine.sync()
        a.auth.cards().let { l -> assertTrue(l.first { it.code == codes[0] }.retired); assertEquals("Ana Ruiz", l.first { it.code == codes[1] }.client) }
        assertTrue(a.auth.createCards(2).none { it in codes })
    }

    @Test fun elUsuarioMasterNoSeDesactiva() = runBlocking {
        val (a, b) = pair(role = "master")
        val m = b.auth.users().first { it.username == "master" }; assertTrue(m.isProtected)
        rejects("El usuario master no se puede desactivar") { b.auth.saveUser(m.id, m.name, m.username, m.role, false, null) }
        assertTrue(a.engine.sync()); assertTrue(b.auth.users().first { it.id == m.id }.active)
    }

    @Test fun cambiosDeUnUsuarioDesactivadoLosEnviaElGerente() = runBlocking {
        val (a, b) = pair(role = "master")
        val id = b.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); b.wallet.addMovement(id, true, 100_00, "")
        val e = a.auth.users().first { it.username == "ernesto" }
        a.auth.saveUser(e.id, e.name, e.username, e.role, false, null)
        rejects("sesión") { b.engine.sync() }
        assertNull(b.session.user.value); assertEquals(3, b.outbox().size)
        rejects("Usuario o contraseña") { b.offAuth.login("ernesto", "nueva-ernesto") }
        a.auth.saveUser(null, "Yosvany Prieto", "yosvany", "operator", true, "clave-yosvany")
        b.auth.login("yosvany", "clave-yosvany")
        assertFalse(b.engine.sync()); assertEquals(3, b.outbox().size)
        b.auth.logout(); b.auth.login("master", "clave-master")
        assertTrue(b.engine.sync()); assertTrue(b.outbox().isEmpty())
        a.engine.sync()
        assertEquals(100_00, a.balance(id)); assertEquals("Ernesto Ruiz", a.wallet.movements(id).first().single().by)
    }

    @Test fun entrarSinConexion() = runBlocking {
        val (a, b) = pair(role = "master")
        b.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); b.auth.logout()
        rejects("incorrectos") { b.offAuth.login("ernesto", "clave-ernesto") }
        rejects("primera vez") { b.offAuth.login("master", "clave-master") }
        b.offAuth.login("Ernesto", "nueva-ernesto")
        assertEquals("Ernesto Ruiz", b.session.user.value!!.name)
        b.engine.sync(); a.engine.sync()
        assertEquals(1, a.wallet.clients.first().size)
        rejects("incorrectos") { a.auth.login("master", "otra-cosa") }
    }

    @Test fun dosRetirosALaVezConConexionSoloPasaUno() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); a.wallet.addMovement(id, true, 50_00, ""); a.engine.sync(); b.engine.sync()
        // Los dos telefonos ven 50 y aceptan el retiro antes de que ninguno llegue al servidor.
        val ra = a.wallet.addMovement(id, false, 50_00, "", strict = true); val rb = b.wallet.addMovement(id, false, 50_00, "", strict = true)
        listOf(a, b).map { p -> async(Dispatchers.IO) { p.engine.sync() } }.awaitAll()
        val errors = listOf(a to ra, b to rb).map { (p, r) -> try { p.wallet.settle(r); null } catch (e: AppError.Rejected) { e.message } }
        assertEquals(1, errors.count { it == null })
        assertEquals("No se cobró: el saldo ya no alcanza. Disponible: 0.00 CUP", errors.single { it != null })
        for (p in listOf(a, b)) { p.engine.sync(); assertEquals(0L, p.balance(id)); assertEquals(2, p.wallet.movements(id).first().size); assertTrue(p.outbox().isEmpty()) }
    }

    @Test fun movimientosBorradosAManoEnElServidor() = runBlocking {
        val (a, b) = pair(page = 2)
        val ana = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); val beto = a.wallet.createClient("Beto", "Sosa", "RC-000002-BBBB")
        a.wallet.addMovement(ana, true, 50_00, ""); a.wallet.addMovement(ana, false, 5_00, ""); a.engine.sync(); b.engine.sync()
        post("__vaciar")
        // Lo que llega despues del borrado se conserva, aunque ocupe varias paginas.
        repeat(5) { a.wallet.addMovement(beto, true, 10_00, "") }; a.engine.sync(); b.engine.sync()
        assertEquals(45_00, b.balance(ana)); assertEquals(50_00, b.balance(beto))

        val r = b.wallet.addMovement(ana, false, 15_00, "", strict = true)
        // Lo que se cobra mientras tanto sin esperar respuesta tampoco se pierde.
        val later = b.wallet.addMovement(beto, false, 1_00, "").movement.id
        b.engine.sync()
        val error = try { b.wallet.settle(r); null } catch (e: AppError.Rejected) { e.message }
        assertEquals("No se cobró: el saldo ya no alcanza. Disponible: 0.00 CUP", error)
        assertEquals(0L, b.balance(ana)); assertTrue(b.wallet.movements(ana).first().isEmpty()); assertTrue(b.outbox().isEmpty())
        assertEquals(49_00, b.balance(beto)); assertEquals(6, b.wallet.movements(beto).first().size); assertTrue(b.wallet.movements(beto).first().any { it.id == later })
        rejects("Saldo insuficiente. Disponible: 0.00 CUP") { b.wallet.addMovement(ana, false, 15_00, "", strict = true) }

        // El otro telefono: la descarga completa quedo a medias al cerrarse la app, con un retiro aun sin enviar.
        a.db.dao().putMeta(MetaEntity(SyncEngine.REBUILD, 1)); a.wallet.addMovement(beto, false, 2_00, "")
        rejects("servidor") { a.offline.sync() }
        assertEquals(45_00, a.balance(ana)); assertEquals(48_00, a.balance(beto))
        a.engine.sync(); assertEquals(0L, a.balance(ana)); assertEquals(47_00, a.balance(beto)); assertEquals(0L, a.db.dao().meta(SyncEngine.REBUILD))
        a.wallet.addMovement(ana, true, 20_00, ""); a.engine.sync(); b.engine.sync()
        val ok = b.wallet.addMovement(ana, false, 15_00, "", strict = true); b.engine.sync(); b.wallet.settle(ok); a.engine.sync()
        for (p in listOf(a, b)) { assertEquals(5_00, p.balance(ana)); assertEquals(47_00, p.balance(beto)); assertTrue(p.outbox().isEmpty()) }
    }

    @Test fun siSeCortaDuranteElRetiroQuedaComoSinConexion() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA"); a.wallet.addMovement(id, true, 50_00, ""); a.engine.sync(); b.engine.sync()
        val r = a.wallet.addMovement(id, false, 50_00, "", strict = true)
        rejects("servidor") { a.offline.sync() }; a.wallet.settle(r)
        b.wallet.addMovement(id, false, 50_00, ""); b.engine.sync()
        a.engine.sync(); b.engine.sync()
        assertTrue(a.outbox().isEmpty()); assertEquals(-50_00, a.balance(id)); assertEquals(-50_00, b.balance(id))
    }

    @Test fun pinDelCliente() = runBlocking {
        val (a, b) = pair(role = "master")
        repeat(50) { assertNull(Check.pin(Check.newPin())) }
        val used = (0..8999).map { "%04d".format(it) }.toSet(); repeat(20) { assertTrue(Check.newPin(used) >= "9000") }
        val ana = b.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA", pin = "0482"); b.engine.sync(); a.engine.sync()
        assertEquals("0482", a.wallet.client(ana).first()!!.pin); assertEquals(setOf("0482"), a.wallet.pins()); assertTrue(a.wallet.pins(ana).isEmpty())
        rejects("otro cliente") { a.wallet.createClient("Beto", "Sosa", "RC-000002-BBBB", pin = "0482") }
        rejects("4 números") { a.wallet.createClient("Beto", "Sosa", "RC-000002-BBBB", pin = "12") }

        a.wallet.updateClient(ana, "Ana", "Ruiz", true, pin = "7777"); a.engine.sync(); b.engine.sync()
        assertTrue(a.outbox().isEmpty()); assertEquals("7777", b.wallet.client(ana).first()!!.pin)
        // Asignar y retirar exigen el PIN vigente.
        for (p in listOf("", "0482", "777")) rejects("PIN inválido") { b.wallet.deposit(ana, Exchange(10_00, 950_00), "", p) }
        assertEquals(0L, b.balance(ana)); assertTrue(b.outbox().isEmpty())
        b.wallet.deposit(ana, Exchange(10_00, 950_00), "", "7777")
        for (p in listOf("", "0482", "777")) rejects("PIN inválido") { b.wallet.withdraw(ana, 100_00, "", p) }
        assertEquals(9_500_00L, b.balance(ana)); b.wallet.withdraw(ana, 100_00, "", "7777"); assertEquals(9_400_00L, b.balance(ana)); b.engine.sync()
        rejects("genera uno") { a.wallet.updateClient(ana, "Ana", "Ruiz", true, pin = "") }
        // Anterior al PIN: se edita sin ponerselo.
        a.db.dao().putClients(listOf(ClientEntity("viejo", "Eva", "Paz", true, 1))); a.wallet.updateClient("viejo", "Eva", "Pérez", true, pin = "")
        assertEquals("", a.wallet.client("viejo").first()!!.pin)
        rejects("no tiene PIN") { a.wallet.deposit("viejo", Exchange(10_00, 950_00), "", "") }; rejects("no tiene PIN") { a.wallet.withdraw("viejo", 1_00, "", "") }
        // Sin conexion dos telefonos pueden coincidir: no se pierde ninguna alta.
        a.wallet.createClient("Leo", "Gil", "RC-000003-CCCC", pin = "5555"); val c = b.wallet.createClient("Mía", "Gil", "RC-000004-DDDD", pin = "5555")
        a.db.dao().dequeue(a.outbox().first { it.clientId == "viejo" }.opId); a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertTrue(a.outbox().isEmpty() && b.outbox().isEmpty()); assertEquals("5555", a.wallet.client(c).first()!!.pin)
    }

    @Test fun aperturaYAsignacionEnUsd() = runBlocking {
        val (a, b) = pair(role = "master")
        assertEquals(OpeningDefaults(50_00, 5_00), b.wallet.opening.first()); assertNull(b.wallet.suggested.first().rate)
        val id = b.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA", opening = Exchange(50_00, 950_00, 5_00))
        assertEquals(45_125_00L, b.balance(id))
        b.engine.sync(); a.engine.sync()
        assertEquals(45_125_00L, a.balance(id)); assertEquals(Exchange(50_00, 950_00, 5_00), a.wallet.movements(id).first().single().exchange); assertEquals(950_00L, a.wallet.lastRate.first())
        a.wallet.deposit(id, Exchange(20_00, 960_50), "", a.wallet.pinOf(id)); a.wallet.withdraw(id, 1_000_00, "", a.wallet.pinOf(id))
        a.engine.sync(); b.engine.sync()
        assertTrue(a.outbox().isEmpty()); assertEquals(45_125_00L + 19_210_00 - 1_000_00, b.balance(id))
        assertNull(b.wallet.movements(id).first().first { !it.isIn }.exchange); assertEquals(OpeningDefaults(50_00, 5_00, 960_50), b.wallet.suggested.first())

        val d = OpeningDefaults(25_50, 7_50, 970_00); assertEquals(d, a.auth.saveOpening(d)); b.engine.sync(); assertEquals(d, b.wallet.opening.first()); assertEquals(d, b.wallet.suggested.first())
        // Sin tasa, como guarda una app anterior: se conserva la que habia.
        a.auth.saveOpening(OpeningDefaults(30_00, 5_00)); b.engine.sync(); assertEquals(OpeningDefaults(30_00, 5_00, 970_00), b.wallet.opening.first())
        // Reiniciar pone a cero los totales de los dos telefonos sin tocar saldos ni movimientos.
        val day = System.currentTimeMillis() - 3_600_000; val saldo = b.balance(id)
        assertEquals(DayTotals(45_125_00L + 19_210_00, 1_000_00, 70_00) to null, b.wallet.totals(day).first())

        val corte = a.auth.resetTotals(); a.wallet.keepTotalsReset(corte); b.engine.sync()
        for (t in listOf(a, b)) assertEquals(DayTotals(0, 0, 0) to corte, t.wallet.totals(day).first())
        assertEquals(saldo, b.balance(id)); assertEquals(3, b.wallet.movements(id).first().size)
        Thread.sleep(5); b.wallet.deposit(id, Exchange(10_00, 970_00), "", b.wallet.pinOf(id)); b.engine.sync(); a.engine.sync()
        assertEquals(DayTotals(9_700_00, 0, 10_00) to corte, a.wallet.totals(day).first())
        // Al dia siguiente el reinicio ya no cuenta.
        assertNull(a.wallet.totals(corte + 1).first().second)
        rejects("mayor que cero") { b.wallet.createClient("Beto", "Sosa", "RC-000002-BBBB", opening = Exchange(0, 950_00, 5_00)) }
        assertEquals(1, b.wallet.clients.first().size)
    }

    @Test fun eliminarClienteLoBorraYLiberaLaTarjeta() = runBlocking {
        val (a, b) = pair(); val card = "RC-000001-AAAA"
        fun Phone.rows(id: String) = listOf("clients WHERE id", "cards WHERE clientId", "movements WHERE clientId").sumOf { t -> db.query("SELECT COUNT(*) FROM $t = ?", arrayOf(id)).use { it.moveToFirst(); it.getInt(0) } }
        val ana = a.wallet.createClient("Ana", "Ruiz", card); a.wallet.addMovement(ana, true, 100_00, ""); a.engine.sync(); b.engine.sync()
        rejects("gerente") { b.wallet.deleteClient(ana) }
        // Sin conexion: se elimina y la tarjeta se da a otro cliente en el mismo telefono.
        a.wallet.deleteClient(ana)
        assertEquals(CardLookup.Free, a.wallet.lookup(card)); assertTrue(a.wallet.clients.first().isEmpty()); assertTrue(a.wallet.recent(5).first().isEmpty())
        assertEquals(0L, a.wallet.totals(0).first().first.totalIn); assertEquals(0, a.rows(ana)); assertEquals(3, b.rows(ana))
        rejects("no existe") { a.wallet.addMovement(ana, false, 1_00, "") }
        val beto = a.wallet.createClient("Beto", "Sosa", card)
        // El otro telefono aun no lo sabe y cobra al cliente eliminado.
        b.wallet.addMovement(ana, false, 30_00, "")
        a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertTrue(b.outbox().single().error!!.contains("eliminado"))
        for (p in listOf(a, b)) { assertEquals(0, p.rows(ana)); assertEquals(0L, p.wallet.totals(0).first().first.totalOut); assertEquals(beto, (p.wallet.lookup(card) as CardLookup.Owned).client.id); assertEquals(listOf("Beto Sosa"), p.wallet.clients.first().map { it.name }); assertEquals(0L, p.balance(beto)) }
        // Un telefono nuevo descarga todo desde cero.
        val c = Phone(); c.auth.login("master", "clave-master"); c.engine.sync()
        assertEquals(beto, (c.wallet.lookup(card) as CardLookup.Owned).client.id); assertEquals(1, c.wallet.clients.first().size); assertEquals(0, c.rows(ana))
    }

    @Test fun cambioDeUsdACup() {
        assertEquals(45_125_00L, Exchange(50_00, 950_00, 5_00).cents); assertEquals(47_500_00L, Exchange(50_00, 950_00).cents); assertEquals(47_500_00L, Exchange(50_00, 950_00, 0).cents)
        Exchange(10_01, 950_00, 5_00).let { assertEquals(50L, it.feeUsd); assertEquals(9_034_50L, it.cents) }
        assertTrue(Exchange(99_999_999_99, 99_999_999_99).cents > Money.MAX_CENTS)
        assertEquals("950", Money.short(950_00)); assertEquals("1,050.5", Money.short(1050_50)); assertEquals("7.5", Money.short(7_50))
        assertEquals(950_50L, Check.hundredths("950,5")); for (x in listOf("", "9.505", "1,200.50", "-5", "abc", ".5")) assertNull(x, Check.hundredths(x))
        assertNull(Check.fee("0")); assertNull(Check.fee("7.5")); assertNotNull(Check.fee("100")); assertNotNull(Check.fee("")); assertNotNull(Check.amount("0", "x")); assertEquals("x", Check.amount(" ", "x"))
    }

    @Test fun usuariosConectados() = runBlocking {
        val (a, b) = pair()
        suspend fun online() = a.auth.users().filter { it.online }.map { it.username }.toSet()
        suspend fun until(vararg who: String) = withTimeout(10_000) { while (online() != who.toSet()) delay(50) }
        assertEquals(emptySet<String>(), online()); assertNull(a.auth.users().first { it.username == "ernesto" }.seenAgo)
        val pa = launch(Dispatchers.IO) { Presence(Api(url, "x"), a.session, 200).run() }
        val pb = launch(Dispatchers.IO) { Presence(Api(url, "x"), b.session, 200).run() }
        until("master", "ernesto")
        b.auth.logout(); until("master")                                   // salir de la sesion
        b.auth.login("ernesto", "nueva-ernesto"); until("master", "ernesto")
        pb.cancelAndJoin(); until("master")                                // cerrar la app
        assertNotNull(a.auth.users().first { it.username == "ernesto" }.seenAgo)
        rejects("gerente") { b.auth.users() }
        pa.cancelAndJoin()
    }

    @Test fun telefonoYWhatsappLleganAlOtroTelefono() = runBlocking {
        val (a, b) = pair()
        val id = a.wallet.createClient("Ana", "Ruiz", "RC-000001-AAAA", "+53 5367-6370", ""); a.engine.sync(); b.engine.sync()
        b.db.dao().clientNow(id)!!.let { assertEquals("+5353676370", it.phone); assertEquals("", it.whatsapp) }
        a.wallet.updateClient(id, "Ana", "Ruiz", true, "", "53676370"); a.engine.sync(); b.engine.sync()
        b.db.dao().clientNow(id)!!.let { assertEquals("", it.phone); assertEquals("53676370", it.whatsapp) }
        rejects("entre 6 y 15") { a.wallet.updateClient(id, "Ana", "Ruiz", true, "123", "") }
        a.db.dao().putClients(listOf(ClientEntity("viejo", "Ana 2", "R", true, 1))); a.wallet.updateClient("viejo", "Ana 2", "R", false)
        assertFalse(a.db.dao().clientNow("viejo")!!.active)
        rejects("solo letras") { a.wallet.createClient("An4", "Ruiz", "RC-000002-BBBB") }
    }

    @Test fun actualizarDesdeLaVersion1ConservaLosDatos() = runBlocking {
        val file = ctx.getDatabasePath("vieja.db").apply { parentFile!!.mkdirs(); delete() }
        val schema = JsonParser.parseString(java.io.File("schemas/com.rchaos.monedero.data.WalletDb/1.json").readText()).asJsonObject["database"].asJsonObject
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            schema["entities"].asJsonArray.map { it.asJsonObject }.forEach { e ->
                val t = e["tableName"].asString
                d.execSQL(e["createSql"].asString.replace("\${TABLE_NAME}", t))
                e["indices"]?.asJsonArray?.forEach { d.execSQL(it.asJsonObject["createSql"].asString.replace("\${TABLE_NAME}", t)) }
            }
            schema["setupQueries"].asJsonArray.forEach { d.execSQL(it.asString) }
            d.execSQL("INSERT INTO clients VALUES ('1', 'Ana', 'Ruiz', 1, 5)"); d.execSQL("INSERT INTO movements VALUES ('m', '1', NULL, 1, 7500, '', 5, 'Ana', 1)"); d.execSQL("INSERT INTO meta VALUES ('cursor', 99)")
            d.version = 1
        }
        val db = Room.databaseBuilder(ctx, WalletDb::class.java, "vieja.db").build()
        db.dao().clientNow("1")!!.let { assertEquals("Ana Ruiz", it.name); assertEquals(75_00, it.balance); assertEquals("", it.phone) }
        assertNull(db.dao().movements("1").first().single().exchange); assertNull(db.dao().meta(SyncEngine.CURSOR))
        db.close()
    }

    @Test fun validacionDeFormularios() {
        assertNull(Check.name(" María José ", "el nombre")); assertNull(Check.name("O'Farrill-Peña", "los apellidos")); assertEquals("Escribe el nombre", Check.name("  ", "el nombre"))
        for (x in listOf("Ana3", "@na", "-Ana", "😀😀")) assertTrue(x, Check.name(x, "el nombre")!!.contains("solo letras")); assertTrue(Check.name("A", "el nombre")!!.contains("2 letras"))
        assertNull(Check.fullName("Ernesto Ruiz")); assertTrue(Check.fullName("Ernesto ")!!.contains("apellidos"))
        assertNull(Check.username("Ernesto.r")); assertTrue(Check.username("er")!!.contains("3")); assertTrue(Check.username("peña")!!.contains("acentos")); assertTrue(Check.username("Master", listOf("master"))!!.contains("ya existe"))
        assertNull(Check.password("clave-123")); assertTrue(Check.password("corta")!!.contains("Tiene 5")); assertNotNull(Check.password("        ")); assertNotNull(Check.password("ñ".repeat(37)))
        assertNull(Check.phone("")); assertNull(Check.phone("+53 (5) 367-6370")); for (x in listOf("12345", "+", "5367a370", "53+676370", "1".repeat(16), "--")) assertNotNull(x, Check.phone(x))
    }

    @Test fun descargaPorPaginas() = runBlocking {
        val (a, b) = pair(page = 7)
        repeat(12) { i -> val id = a.wallet.createClient("Cliente", "Prueba", "RC-%06d-AAAA".format(i)); repeat(4) { a.wallet.addMovement(id, true, 1_00, "") } }
        a.engine.sync(); b.engine.sync()
        val rows = b.wallet.clients.first()
        assertEquals(12, rows.size); assertTrue(rows.all { it.balance == 4_00L && it.cardCode != null })
    }

    @Test fun importesYCodigos() {
        var t = ""; "1200.505".forEach { t = Money.press(t, it) }
        assertEquals("1200.50", t); assertEquals(1200_50, Money.parse(t)); assertEquals("1,200.50", Money.typing(t))
        assertEquals(0, Money.parse("")); assertEquals(1200_00, Money.parse("1200.")); assertEquals("−40.00 CUP", Money.show(-40_00))
        assertEquals("5", Money.press("0", '5')); assertEquals("0.", Money.press("", '.'))
        assertEquals("RC-000148-7K2M", CardCode.parse(" rc-000148-7k2m\n")); assertNull(CardCode.parse("7501031311309")); assertNull(CardCode.parse("https://x.com/RC-000148-7K2M"))
        assertEquals("RC-000148-7K2M", CardCode.parseTyped("rc 000148 7k2m")); assertNull(CardCode.parseTyped("RC-14"))
    }
}
