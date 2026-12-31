package com.autometrics.ferrumobd.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.autometrics.ferrumobd.MainActivity
import com.autometrics.ferrumobd.ui.AppSettingsStore
import com.autometrics.ferrumobd.vpn.WireGuardManager

/**
 * Starts the persistent OBDLog foreground service (and optionally WireGuard + MainActivity) on device boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        Log.i("OBDLogBoot", "Boot completed ($action): starting keep-alive service")
        val settings = AppSettingsStore(context).loadSettings()
        if (!settings.autoStartOnBoot) return

        runCatching { ObdForegroundService.startKeepAlive(context) }

        if (WireGuardManager.isAutoConnectEnabled(context) && WireGuardManager.prepareIntent(context) == null) {
            WireGuardManager.connect(context) { st ->
                Log.i("OBDLogBoot", "WireGuard boot state: ${st.statusText}")
            }
        }

        runCatching {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("extra_boot_launch", true)
            }
            context.startActivity(launch)
        }
    }
}
