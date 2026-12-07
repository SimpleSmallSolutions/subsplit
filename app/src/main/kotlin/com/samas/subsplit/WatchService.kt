package com.samas.subsplit

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.samas.subsplit.core.LocalHttpServer
import com.samas.subsplit.core.WifiDebouncer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.net.BindException

/**
 * What the subscription server is actually doing, as opposed to what the settings ask for. The Lists
 * screen shows this: "on" in the settings says nothing when the port is taken or Android refused to
 * start the service, and v2rayNG then silently stops getting updates.
 */
sealed interface ServerState {
    data object Stopped : ServerState
    data class Running(val port: Int) : ServerState
    data class Failed(val port: Int, val reason: Reason) : ServerState
    enum class Reason { PORT_BUSY, START_BLOCKED, OTHER }
}

/**
 * The persistent service: (1) serves subscriptions on 127.0.0.1:<port>, (2) watches Wi-Fi:
 * when it is lost a delayed check is scheduled, when it comes back the check is cancelled.
 */
class WatchService : Service() {
    private var server: LocalHttpServer? = null
    private var serverToken = ""
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var wifi: WifiDebouncer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val cfg = Store.get(this)
        if (!cfg.keepServer && !cfg.wifiLossCheck) { stopSelf(); return START_NOT_STICKY }
        val text = listOfNotNull(
            if (cfg.keepServer) getString(R.string.svc_server, cfg.serverPort) else null,
            if (cfg.wifiLossCheck) getString(R.string.svc_wifi, cfg.wifiLossDelayMin) else null,
        ).joinToString("\n")
        val n = App.notification(this, App.CH_SERVICE, getString(R.string.svc_title), text, true)
        ServiceCompat.startForeground(this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)

        // server
        if (cfg.keepServer) {
            if (server?.port != cfg.serverPort || serverToken != cfg.serverToken) {
                server?.stop()
                serverToken = cfg.serverToken
                server = try {
                    LocalHttpServer(cfg.serverPort, File(Store.workDir(this), "out"), cfg.serverToken).also { it.start() }
                } catch (e: Exception) {
                    Log.e(TAG, "server not started", e)
                    failed(this, cfg.serverPort, if (e is BindException) ServerState.Reason.PORT_BUSY else ServerState.Reason.OTHER)
                    null
                }
                server?.let { _state.value = ServerState.Running(it.port) }
            }
        } else { server?.stop(); server = null; _state.value = ServerState.Stopped }

        // Wi-Fi
        if (cfg.wifiLossCheck && netCb == null) registerWifiWatch()
        if (!cfg.wifiLossCheck && netCb != null) unregisterWifiWatch()
        return START_STICKY
    }

    private fun registerWifiWatch() {
        val cm = getSystemService(ConnectivityManager::class.java)
        wifi = WifiDebouncer(
            onLost = {
                val cfg = Store.get(this)
                Log.i(TAG, "Wi-Fi lost, check in ${cfg.wifiLossDelayMin} min")
                Scheduler.scheduleWifiLost(this, cfg.wifiLossDelayMin)
            },
            onBack = {
                Log.i(TAG, "Wi-Fi is back, cancelling the delayed check")
                Scheduler.cancelWifiLost(this)
            })
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                wifi!!.update(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            override fun onLost(network: Network) = wifi!!.update(false)
        }
        cm.registerDefaultNetworkCallback(cb)
        netCb = cb
    }

    private fun unregisterWifiWatch() {
        netCb?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
        netCb = null
    }

    override fun onDestroy() {
        server?.stop(); server = null
        if (_state.value is ServerState.Running) _state.value = ServerState.Stopped
        unregisterWifiWatch()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "subsplit"
        private const val NOTIF_ID = 20
        private const val NOTIF_SERVER_FAILED = 21

        private val _state = MutableStateFlow<ServerState>(ServerState.Stopped)
        val state: StateFlow<ServerState> = _state

        /** Records the failure and says so in a notification: the app is usually closed when this happens. */
        private fun failed(ctx: Context, port: Int, reason: ServerState.Reason) {
            _state.value = ServerState.Failed(port, reason)
            val text = ctx.getString(when (reason) {
                ServerState.Reason.PORT_BUSY -> R.string.server_failed_port
                ServerState.Reason.START_BLOCKED -> R.string.server_failed_blocked
                ServerState.Reason.OTHER -> R.string.server_failed_other
            }, port)
            runCatching {
                ctx.getSystemService(android.app.NotificationManager::class.java).notify(NOTIF_SERVER_FAILED,
                    App.notification(ctx, App.CH_RESULT, ctx.getString(R.string.server_failed_title), text, false))
            }
        }

        /** Brings the service in line with the settings (start / re-read / stop). */
        fun sync(ctx: Context) {
            val cfg = Store.get(ctx)
            val i = Intent(ctx, WatchService::class.java)
            try {
                if (cfg.keepServer || cfg.wifiLossCheck) ContextCompat.startForegroundService(ctx, i)
                else { ctx.stopService(i); _state.value = ServerState.Stopped }
            } catch (e: Exception) {
                // Android 12+ forbids starting an FGS from the background without an exemption (README: battery optimization)
                Log.w(TAG, "service not started: ${e.message}")
                if (cfg.keepServer) failed(ctx, cfg.serverPort, ServerState.Reason.START_BLOCKED)
            }
        }
    }
}
