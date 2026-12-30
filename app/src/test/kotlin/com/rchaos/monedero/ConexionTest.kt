package com.rchaos.monedero

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rchaos.monedero.data.Api
import com.rchaos.monedero.data.MetaEntity
import com.rchaos.monedero.data.SessionStore
import com.rchaos.monedero.data.SyncEngine
import com.rchaos.monedero.data.SyncManager
import com.rchaos.monedero.data.WalletDb
import com.rchaos.monedero.data.WalletRepository
import com.rchaos.monedero.ui.LastOnline
import com.rchaos.monedero.ui.MonederoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConexionTest {
    @get:Rule val rule = createComposeRule()

    private fun today(h: Int, m: Int, s: Int = 0) = LocalDate.now().atTime(LocalTime.of(h, m, s)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun see(t: String) = rule.onNodeWithText("Última conexión: " + t.replace(' ', '\u00A0').replace("hoy,\u00A0", "hoy, ").replace("ayer,\u00A0", "ayer, ")).assertExists()

    private fun change(f: () -> Unit) { rule.runOnUiThread { f(); Snapshot.sendApplyNotifications() }; repeat(3) { rule.mainClock.advanceTimeByFrame() } }

    @Test fun conConexionAvanzaYSinEllaSeQuedaEnLaUltima() {
        var online by mutableStateOf(true); var last by mutableStateOf<Long?>(today(9, 5)); var time = today(15, 4, 50)
        rule.mainClock.autoAdvance = false
        rule.setContent { MonederoTheme { LastOnline(online, last, clock = { time }) } }
        see("hoy, 3:04 p. m.")
        // Cambia al empezar el minuto, no un minuto despues.
        time = today(15, 5); rule.mainClock.advanceTimeBy(10_100); see("hoy, 3:05 p. m.")
        change { online = false }; see("hoy, 9:05 a. m.")
        time = today(18, 0); rule.mainClock.advanceTimeBy(120_000); see("hoy, 9:05 a. m.")
        change { last = today(20, 30) - 86_400_000 }; see("ayer, 8:30 p. m.")
        change { online = true }; see("hoy, 6:00 p. m.")
    }

    @Test fun alPerderLaRedSeAnotaLaHora() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, WalletDb::class.java).build(); val session = SessionStore(app.getSharedPreferences("con", 0))
        val wallet = WalletRepository(db, session); val manager = SyncManager(app, SyncEngine(Api("http://127.0.0.1:9/", "x"), db, session), session)
        assertNull(wallet.lastOnline.first())
        // Al actualizar desde una version que no lo anotaba.
        db.dao().putMeta(MetaEntity(SyncEngine.LAST_SYNC, 7)); assertEquals(7L, wallet.lastOnline.first())
        manager.start()
        val red = shadowOf(app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).networkCallbacks.last()
        val wifi = ShadowNetwork.newInstance(71); val valid = ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        // Una red sin internet no cuenta.
        red.onAvailable(wifi); red.onLost(wifi); assertFalse(manager.state.value.online); assertEquals(7L, wallet.lastOnline.first())
        val again = SyncManager(app, SyncEngine(Api("http://127.0.0.1:9/", "x"), db, session), session); again.start()
        val red2 = shadowOf(app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).networkCallbacks.first { it !== red }
        assertTrue(again.state.value.online)
        val before = System.currentTimeMillis(); red2.onAvailable(wifi); red2.onCapabilitiesChanged(wifi, valid); red2.onLost(wifi)
        withTimeout(5_000) { wallet.lastOnline.first { it!! >= before } }
        assertFalse(again.state.value.online); assertEquals(7L, wallet.lastSync.first())
        db.close()
    }
}
