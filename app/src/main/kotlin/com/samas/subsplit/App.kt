package com.samas.subsplit

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.res.Configuration
import com.samas.subsplit.core.Msg
import com.samas.subsplit.ui.MainActivity

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        applyLanguage(resources.configuration)
        Scheduler.apply(this, Store.get(this))
        WatchService.sync(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLanguage(newConfig)
    }

    /**
     * The core keeps its own texts (log, errors) outside Android resources, so it has to be told
     * the language; channel names are re-registered because the system caches them.
     */
    private fun applyLanguage(config: Configuration) {
        Msg.lang = if (config.locales[0].language == "ru") Msg.Lang.RU else Msg.Lang.EN
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(CH_RUN, getString(R.string.ch_run), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CH_SERVICE, getString(R.string.ch_service), NotificationManager.IMPORTANCE_MIN),
            NotificationChannel(CH_RESULT, getString(R.string.ch_result), NotificationManager.IMPORTANCE_LOW),
        ))
    }

    companion object {
        const val CH_RUN = "run"
        const val CH_SERVICE = "service"
        const val CH_RESULT = "result"

        const val ACTION_RUN = "com.samas.subsplit.action.RUN"
        const val ACTION_SERVER_START = "com.samas.subsplit.action.SERVER_START"
        const val ACTION_SERVER_STOP = "com.samas.subsplit.action.SERVER_STOP"
        const val ACTION_DONE = "com.samas.subsplit.action.DONE"
        const val ACTION_STARTED = "com.samas.subsplit.action.STARTED"

        fun openAppIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)

        fun notification(ctx: Context, channel: String, title: String, text: String?, ongoing: Boolean): Notification =
            Notification.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(openAppIntent(ctx))
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .build()
    }
}

object Net {
    private fun caps(ctx: Context): NetworkCapabilities? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    }

    /** The app's active network is Wi-Fi (with a VPN: when the VPN reports Wi-Fi as its underlying network). */
    fun isWifi(ctx: Context) = caps(ctx)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    /** The app's traffic goes through a VPN (so Subsplit is not excluded in v2rayNG). */
    fun isVpn(ctx: Context) = caps(ctx)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
}
