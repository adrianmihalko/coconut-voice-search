package io.github.adrianmihalko.coconutvoicesearch.shared

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.InputStream

/**
 * Installs an APK through a PackageInstaller session; used by the installer and for updates from
 * inside the app. On Android 13+ an app opened from a downloaded file can't have an accessibility
 * service, and Android TV has no way to lift that. Apps installed through a session can.
 */
class ApkInstaller(private val context: Context, private val target: String) {
    private val action = "${context.packageName}.INSTALL_RESULT"
    private var onResult: ((error: String?) -> Unit)? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> onResult?.invoke(null)
                else -> onResult?.invoke(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty())
            }
        }
    }

    init {
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else context.registerReceiver(receiver, filter)
    }

    fun close() = context.unregisterReceiver(receiver)

    /**
     * Hands [apk] to Android, blocking until it is all there. Android then asks the user, and
     * [onResult] gets null once installed or what went wrong. Throws if it doesn't get that far.
     */
    fun install(apk: InputStream, onResult: (error: String?) -> Unit) {
        this.onResult = onResult
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(target)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("app.apk", 0, -1).use { output ->
                    apk.copyTo(output)
                    session.fsync(output)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getBroadcast(context, id, Intent(action).setPackage(context.packageName), flags)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}
