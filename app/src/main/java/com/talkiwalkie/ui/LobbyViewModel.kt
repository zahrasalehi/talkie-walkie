package com.talkiwalkie.ui

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.talkiwalkie.WalkieService
import com.talkiwalkie.model.Peer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class MicMode { PTT, LOCKED }

data class LobbyUiState(
    val ssid: String = "",
    val myDisplayName: String = "",
    val peers: List<Peer> = emptyList(),
    val isTransmitting: Boolean = false,
    val micMode: MicMode = MicMode.PTT,
    val isBackgroundActive: Boolean = false
)

class LobbyViewModel(app: Application) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow(LobbyUiState())
    val uiState: StateFlow<LobbyUiState> = _uiState.asStateFlow()

    private var service: WalkieService? = null
    private var stateJob: Job? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val svc = (binder as WalkieService.WalkieBinder).service
            service = svc
            stateJob = viewModelScope.launch {
                svc.uiState.collect { _uiState.value = it }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            stateJob?.cancel()
            service = null
        }
    }

    init {
        val ctx = app.applicationContext
        // startService makes the service a "started" service — it won't die when we unbind.
        // bindService then attaches us for state + action forwarding.
        ctx.startService(Intent(ctx, WalkieService::class.java))
        ctx.bindService(Intent(ctx, WalkieService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    fun onPttDown()             = service?.onPttDown()
    fun onPttUp()               = service?.onPttUp()
    fun toggleMicLock()         = service?.toggleMicLock()
    fun setMyName(name: String) = service?.setMyName(name)
    fun activateBackground()    = service?.goForeground()
    fun deactivateBackground()  = service?.goBackground()
    fun refreshDiscovery()      = service?.refreshDiscovery()

    override fun onCleared() {
        super.onCleared()
        stateJob?.cancel()
        getApplication<Application>().unbindService(connection)
    }
}
