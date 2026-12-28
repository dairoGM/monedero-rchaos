package com.rchaos.monedero.data

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Avisa al servidor de quien tiene la app abierta. Sin red no pasa nada: deja de contar como conectado. */
class Presence(private val api: Api, private val session: SessionStore, private val every: Long = 30_000) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        scope.launch(Dispatchers.Main) { ProcessLifecycleOwner.get().lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { run() } }
    }

    /** Conectado mientras se ejecuta y haya un usuario dentro; al cancelarse avisa de que se va. */
    suspend fun run() = session.user.map { it?.id }.distinctUntilChanged().collectLatest { id ->
        val token = id?.let { session.account(it)?.token } ?: return@collectLatest
        try {
            while (true) { ping(token, true); delay(every) }
        } finally {
            scope.launch { ping(token, false) }
        }
    }

    private suspend fun ping(token: String, online: Boolean) { try { api.presence(token, online) } catch (_: AppError) { } }
}
