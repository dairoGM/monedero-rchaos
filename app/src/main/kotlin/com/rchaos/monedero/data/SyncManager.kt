package com.rchaos.monedero.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.hilt.work.HiltWorker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

data class SyncState(val online: Boolean = true, val syncing: Boolean = false, val error: String? = null, val blocked: Boolean = false)

/** Decide cuando sincronizar, siempre solo: tras cada cambio, al volver la red, cada minuto con la app abierta y en segundo plano. */
class SyncManager(private val context: Context, private val engine: SyncEngine, private val session: SessionStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(SyncState())
    val state = _state.asStateFlow()

    fun start() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        _state.value = SyncState(online = cm.activeNetwork != null)
        cm.registerNetworkCallback(
            NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
            object : ConnectivityManager.NetworkCallback() {
                private val networks = mutableSetOf<Network>()
                private val validated = mutableSetOf<Network>()
                override fun onAvailable(network: Network) { synchronized(networks) { networks += network }; request() }
                // La red puede estar conectada unos segundos antes de tener internet.
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                    val fresh = synchronized(networks) {
                        if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) validated.add(network) else { validated.remove(network); false }
                    }
                    if (fresh) request()
                }
                override fun onLost(network: Network) {
                    val worked = synchronized(networks) { validated.remove(network) }
                    if (synchronized(networks) { networks -= network; networks.isEmpty() }) {
                        // Hasta ahora habia internet, aunque la ultima sincronizacion sea de hace un rato.
                        if (worked && _state.value.online) scope.launch { engine.seen() }
                        _state.update { it.copy(online = false) }
                    }
                }
            }
        )
        scope.launch(Dispatchers.Main) {
            ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { request(); delay(if (_state.value.online) 60_000 else 15_000) }
            }
        }
    }

    fun request() { if (session.user.value != null) scope.launch { sync() } }

    /** Tras un cambio local: intenta ya y deja un trabajo por si se cierra la app o no hay red. */
    fun changed() { schedule(); request() }

    fun schedule() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "sync", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(20, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        )
    }

    suspend fun sync(): Boolean {
        if (session.user.value == null) return true
        _state.update { it.copy(syncing = true) }
        return try {
            val complete = engine.sync()
            _state.value = SyncState(online = true, blocked = !complete)
            true
        } catch (e: AppError.Offline) {
            _state.value = SyncState(online = false); false
        } catch (e: AppError) {
            _state.value = SyncState(online = true, error = e.message); engine.seen(); true
        } finally {
            _state.update { it.copy(syncing = false) }
        }
    }

    /** Sincroniza ahora si la red responde rapido. Devuelve false si hay que seguir sin conexion. */
    suspend fun freshen(ms: Long = 4000): Boolean = _state.value.online && withTimeoutOrNull(ms) { sync() } == true
}

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context, @Assisted params: WorkerParameters, private val sync: SyncManager
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (sync.sync()) Result.success() else Result.retry()
}
