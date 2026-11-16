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
import java.io.File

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
                server = try { LocalHttpServer(cfg.serverPort, File(Store.workDir(this), "out"), cfg.serverToken).also { it.start() } }
                catch (e: Exception) { Log.e(TAG, "server not started", e); null }
            }
        } else { server?.stop(); server = null }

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
        unregisterWifiWatch()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "subsplit"
        private const val NOTIF_ID = 20

        /** Brings the service in line with the settings (start / re-read / stop). */
        fun sync(ctx: Context) {
            val cfg = Store.get(ctx)
            val i = Intent(ctx, WatchService::class.java)
            try {
                if (cfg.keepServer || cfg.wifiLossCheck) ContextCompat.startForegroundService(ctx, i)
                else ctx.stopService(i)
            } catch (e: Exception) {
                // Android 12+ forbids starting an FGS from the background without an exemption (README: battery optimization)
                Log.w(TAG, "service not started: ${e.message}")
            }
        }
    }
}
