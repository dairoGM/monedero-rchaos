package com.rchaos.monedero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.rchaos.monedero.data.AppError
import com.rchaos.monedero.data.AuthRepository
import com.rchaos.monedero.data.CardLookup
import com.rchaos.monedero.data.ClientRow
import com.rchaos.monedero.data.DayTotals
import com.rchaos.monedero.data.Exchange
import com.rchaos.monedero.data.OpeningDefaults
import com.rchaos.monedero.data.Receipt
import com.rchaos.monedero.data.SyncManager
import com.rchaos.monedero.data.UserDto
import com.rchaos.monedero.data.WalletRepository
import com.rchaos.monedero.ui.screens.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UiState(val ready: Boolean = false, val register: Boolean = false, val busy: Boolean = false, val error: String? = null, val users: UsersState = UsersState(), val receipt: Receipt? = null)

@HiltViewModel
class AppViewModel @Inject constructor(private val auth: AuthRepository, val wallet: WalletRepository, val sync: SyncManager, val sounds: CardSounds) : ViewModel() {
    private val _ui = MutableStateFlow(UiState())
    val ui = _ui.asStateFlow()
    val user = auth.user

    init {
        viewModelScope.launch {
            val first = user.value == null && auth.needsMaster() == true
            _ui.update { it.copy(ready = true, register = first) }
        }
    }

    fun clearError() = _ui.update { it.copy(error = null) }

    /** Una accion a la vez: evita registrar dos veces el mismo cobro por un doble toque. */
    private fun run(then: () -> Unit = {}, block: suspend () -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = try { block(); null } catch (e: AppError) { e.message }
            _ui.update { it.copy(busy = false, error = error) }
            if (error == null) then()
        }
    }

    fun login(u: String, p: String) = run {
        // La app pudo abrirse sin conexion antes de que existiera la cuenta master.
        if (!auth.hasAccounts() && auth.needsMaster() == true) _ui.update { it.copy(register = true) }
        else { auth.login(u, p); sync.request() }
    }
    fun register(n: String, u: String, p: String) = run {
        auth.register(n, u, p); _ui.update { it.copy(register = false) }; sync.request()
    }
    fun changePassword(a: String, b: String) = run { auth.changePassword(a, b); sync.request() }
    fun logout() { auth.logout(); clearError() }

    fun resolve(code: String, then: (CardLookup) -> Unit) = viewModelScope.launch {
        // Otro telefono puede haberla asignado, o liberado y dado a otro cliente.
        sync.freshen(if (wallet.lookup(code) == CardLookup.Free) 4000 else 2500)
        val r = wallet.lookup(code)
        // Una tarjeta anulada suena como un codigo que no sirve.
        sounds.play(when (r) { is CardLookup.Owned -> CardSound.Assigned; CardLookup.Free -> CardSound.Free; is CardLookup.Retired -> CardSound.Foreign })
        then(r)
    }

    fun createClient(d: ClientData, opening: Exchange, code: String, then: (String) -> Unit) {
        var id = ""
        run({ then(id) }) { id = wallet.createClient(d.first, d.last, code, d.phone, d.whatsapp, opening, d.pin); sync.changed() }
    }
    fun assignCard(id: String, code: String, then: () -> Unit) = run(then) { wallet.assignCard(id, code); sync.changed() }
    fun updateClient(id: String, d: ClientData, active: Boolean, then: () -> Unit) = run(then) { wallet.updateClient(id, d.first, d.last, active, d.phone, d.whatsapp, d.pin); sync.changed() }

    fun deleteClient(id: String) = run { wallet.deleteClient(id); sync.changed() }

    fun deposit(c: ClientRow, ex: Exchange, note: String, pin: String, then: () -> Unit) = run(then) {
        val r = wallet.deposit(c.id, ex, note, pin)
        _ui.update { it.copy(receipt = r) }
        sync.changed()
    }

    fun withdraw(c: ClientRow, cents: Long, note: String, then: () -> Unit) = run(then) {
        // Con conexion el servidor autoriza el retiro: dos telefonos no pueden gastar el mismo saldo.
        val strict = sync.freshen()
        val r = wallet.withdraw(c.id, cents, note, strict)
        if (strict) { sync.schedule(); sync.freshen(8000); wallet.settle(r) }
        _ui.update { it.copy(receipt = r) }
        sync.changed()
    }

    fun retryUsers() { _ui.update { it.copy(users = UsersState()) }; viewModelScope.launch { loadUsers() } }
    suspend fun loadUsers() {
        val s = try { UsersState(auth.users()) } catch (e: AppError) { UsersState(null, e.message) }
        _ui.update { it.copy(users = s) }
    }
    fun saveUser(id: String?, n: String, u: String, role: String, active: Boolean, p: String, then: () -> Unit) = run(then) { auth.saveUser(id, n, u, role, active, p) }
    fun saveOpening(d: OpeningDefaults, then: () -> Unit) = run(then) { wallet.keepOpening(auth.saveOpening(d)) }
    fun resetTotals() = run { wallet.keepTotalsReset(auth.resetTotals()) }
    fun dismiss(opId: String) = viewModelScope.launch { wallet.dismiss(opId) }
}

@Composable
fun AppRoot(vm: AppViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    val u = user
    when {
        u == null && !ui.ready -> LoadingScreen()
        u == null && ui.register -> RegisterScreen(ui.busy, ui.error, vm::register)
        u == null -> LoginScreen(ui.busy, ui.error, vm::login)
        u.mustChange -> ChangePasswordScreen(ui.busy, ui.error, vm::changePassword, vm::logout)
        else -> Main(vm, ui, u)
    }
}

private val TABS = setOf("home", "clients", "client/{id}", "users", "sync")

@Composable
private fun Main(vm: AppViewModel, ui: UiState, me: UserDto) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val outbox by vm.wallet.outbox.collectAsStateWithLifecycle(emptyList())
    val sync by vm.sync.state.collectAsStateWithLifecycle()
    val go: (String) -> Unit = { nav.open(it) }
    LaunchedEffect(route) { vm.clearError() }

    Column(Modifier.fillMaxSize().background(C.Bg)) {
        Box(Modifier.weight(1f)) {
            NavHost(nav, "home") {
                composable("home") {
                    val clients by vm.wallet.clients.collectAsStateWithLifecycle(emptyList())
                    val recent by remember { vm.wallet.recent(5) }.collectAsStateWithLifecycle(emptyList())
                    val today = Dates.startOfToday()
                    val totals by remember(today) { vm.wallet.totals(today) }.collectAsStateWithLifecycle(DayTotals(0, 0, 0) to null)
                    HomeScreen(HomeState(me.name, sync.online, outbox.count { it.error == null }, outbox.count { it.error != null }, clients.count { it.balance < 0 }, totals.first, recent, me.isMaster, totals.second), go, vm::logout, ui.busy, ui.error, vm::resetTotals)
                }
                composable("clients") {
                    val clients by vm.wallet.clients.collectAsStateWithLifecycle(emptyList())
                    ClientsScreen(clients, go)
                }
                composable("client/{id}") { e ->
                    val lines by remember { vm.wallet.movements(e.id()).map(::withBalance) }.collectAsStateWithLifecycle(emptyList())
                    WithClient(nav, vm, e.id()) { ClientScreen(it, lines, me.isMaster, nav::popBackStack, go) }
                }
                composable("history/{id}") { e ->
                    val lines by remember { vm.wallet.movements(e.id()).map(::withBalance) }.collectAsStateWithLifecycle(emptyList())
                    WithClient(nav, vm, e.id()) { HistoryScreen(it, lines, nav::popBackStack) }
                }
                composable("amount/{id}/{isIn}") { e ->
                    val isIn = e.arguments?.getString("isIn") == "true"
                    val suggested by vm.wallet.suggested.collectAsStateWithLifecycle(null)
                    val done = { nav.navigate("receipt") { popUpTo("client/{id}") } }
                    // El movimiento cambia el saldo en cuanto se guarda, antes de que responda el servidor:
                    // desde que se confirma, la pantalla sigue con el saldo de antes, salvo que falle.
                    var held by remember { mutableStateOf<ClientRow?>(null) }
                    LaunchedEffect(ui.busy, ui.error) { if (!ui.busy && ui.error != null) held = null }
                    WithClient(nav, vm, e.id()) { now ->
                        val c = held ?: now
                        if (isIn) suggested?.let { s -> DepositScreen(c, s.rate, ui.busy, ui.error, nav::popBackStack, { ex, note, pin -> held = c; vm.deposit(c, ex, note, pin, done) }) }
                        else AmountScreen(c, ui.busy, ui.error, nav::popBackStack, { cents, note -> held = c; vm.withdraw(c, cents, note, done) })
                    }
                }
                composable("receipt") {
                    val r = ui.receipt
                    if (r != null) ReceiptScreen(r, outbox.none { it.ref == r.movement.id }, { nav.navigate("scan") { popUpTo("home") } }, { nav.popBackStack() })
                }
                composable("scan?client={client}", listOf(navArgument("client") { type = NavType.StringType; nullable = true })) { e ->
                    val target = e.arguments?.getString("client")
                    var free by remember { mutableStateOf<String?>(null) }
                    var round by remember { mutableStateOf(0) }
                    androidx.compose.runtime.key(round) {
                        ScannerScreen(if (target == null) "Leer tarjeta" else "Leer tarjeta nueva", nav::popBackStack, { code ->
                            vm.resolve(code) { r ->
                                when {
                                    r is CardLookup.Owned && target == null -> nav.navigate("client/${r.client.id}") { popUpTo("home") }
                                    r is CardLookup.Owned && r.client.id == target -> nav.popBackStack()
                                    r is CardLookup.Owned || r is CardLookup.Retired -> nav.navigate("taken/$code?client=${target.orEmpty()}") { popUpTo("scan?client={client}") { inclusive = true } }
                                    target == null -> nav.navigate("new/$code") { popUpTo("home") }
                                    else -> free = code
                                }
                            }
                        }, ui.error, { vm.sounds.play(CardSound.Foreign) })
                    }
                    val code = free
                    if (code != null && target != null) WithClient(nav, vm, target) { c ->
                        Confirm("¿Asignar $code?", if (c.cardCode == null) "Será la tarjeta de ${c.name}." else "Será la tarjeta de ${c.name}. La anterior, ${c.cardCode}, deja de servir y no se puede volver a usar.", "Asignar", {
                            free = null; vm.assignCard(target, code) { nav.navigate("client/$target") { popUpTo("home") } }
                        }, { free = null; round++ })
                    }
                }
                composable("new/{code}") { e ->
                    val code = e.arguments?.getString("code").orEmpty()
                    val suggested by vm.wallet.suggested.collectAsStateWithLifecycle(null)
                    val pins by produceState<Set<String>?>(null) { value = vm.wallet.pins() }
                    val o = suggested; val taken = pins
                    if (o != null && taken != null) NewCardScreen(code, o, taken, ui.busy, ui.error, nav::popBackStack) { d, ex -> vm.createClient(d, ex, code) { id -> nav.navigate("client/$id") { popUpTo("home") } } }
                }
                composable("taken/{code}?client={client}") { e ->
                    val code = e.arguments?.getString("code").orEmpty(); val target = e.arguments?.getString("client").orEmpty()
                    var r by remember { mutableStateOf<CardLookup?>(null) }
                    LaunchedEffect(code) { r = vm.wallet.lookup(code) }
                    val owner = (r as? CardLookup.Owned)?.client ?: (r as? CardLookup.Retired)?.client
                    if (owner != null) CardTakenScreen(code, r is CardLookup.Retired, owner, nav::popBackStack,
                        { nav.navigate(if (target.isEmpty()) "scan" else "scan?client=$target") { popUpTo("taken/{code}?client={client}") { inclusive = true } } },
                        { nav.navigate("client/${owner.id}") { popUpTo("home") } })
                }
                composable("edit/{id}") { e ->
                    WithClient(nav, vm, e.id()) { c ->
                        val taken by produceState(emptySet<String>()) { value = vm.wallet.pins(c.id) }
                        EditClientScreen(c, taken, ui.busy, ui.error, nav::popBackStack, { d, on -> vm.updateClient(c.id, d, on) { nav.popBackStack() } }, { go("scan?client=${c.id}") }, { vm.deleteClient(c.id) }) }
                }
                composable("users") {
                    val life = LocalLifecycleOwner.current
                    // Se refresca sola mientras esta a la vista.
                    LaunchedEffect(life) { life.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { vm.loadUsers(); delay(15_000) } } }
                    UsersScreen(ui.users, vm::retryUsers, { go("user/new") }, { go("user/${it.id}") })
                }
                composable("user/{id}") { e ->
                    val u = ui.users.list?.firstOrNull { it.id == e.id() }
                    if (u != null || e.id() == "new") UserFormScreen(u, u?.id == me.id, ui.busy, ui.error, nav::popBackStack, ui.users.list.orEmpty().filter { it.id != u?.id }.map { it.username }) { n, un, role, on, p -> vm.saveUser(u?.id, n, un, role, on, p) { nav.popBackStack() } }
                }
                composable("settings") {
                    val opening by vm.wallet.opening.collectAsStateWithLifecycle(null)
                    opening?.let { o -> SettingsScreen(o, ui.busy, ui.error, nav::popBackStack) { d -> vm.saveOpening(d) { nav.popBackStack() } } }
                }
                composable("sync") {
                    val last by vm.wallet.lastSync.collectAsStateWithLifecycle(null)
                    SyncScreen(sync, last, outbox) { vm.dismiss(it) }
                }
            }
        }
        if (route in TABS) BottomBar(if (route == "client/{id}") "clients" else route.orEmpty(), me.isMaster, outbox.size, sync.online, go)
    }
}

private fun androidx.navigation.NavBackStackEntry.id() = arguments?.getString("id").orEmpty()

private fun NavHostController.open(route: String) = navigate(route) {
    launchSingleTop = true
    if (route in TABS) { popUpTo("home") { inclusive = route == "home" } }
}

@Composable
private fun WithClient(nav: NavHostController, vm: AppViewModel, id: String, content: @Composable (ClientRow) -> Unit) {
    val c by remember(id) { vm.wallet.client(id) }.collectAsStateWithLifecycle(null)
    // Si lo eliminan, aqui o en otro telefono, su pantalla se cierra.
    var seen by remember(id) { mutableStateOf(false) }
    val gone = c == null && seen
    LaunchedEffect(c) { if (c != null) seen = true }
    LaunchedEffect(gone) { if (gone) nav.open("clients") }
    c?.let { content(it) } ?: Box(Modifier.fillMaxSize().background(C.Bg))
}
