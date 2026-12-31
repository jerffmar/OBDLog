package com.autometrics.ferrumobd.vpn

import android.content.Context
import android.content.Intent
import com.wireguard.android.backend.Backend
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import java.io.ByteArrayInputStream

data class WireGuardUiState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val autoConnect: Boolean = false,
    val assignedIp: String = "",
    val statusText: String = "Desconectado",
    val configText: String = "",
)

/**
 * Embedded official WireGuard tunnel manager (`com.wireguard.android:tunnel`, rootless `VpnService`).
 * Adds minimal RAM overhead inside the OBDLog process (~10-18 MB) compared to running a separate VPN app.
 */
object WireGuardManager {
    private const val PREFS = "obdlog_wg_prefs"
    private const val KEY_CONFIG = "config_text"
    private const val KEY_AUTO = "auto_connect"

    @Volatile
    private var backend: Backend? = null

    private val tunnel = object : Tunnel {
        override fun getName(): String = "obdlog_wg0"
        override fun onStateChange(newState: Tunnel.State) {}
    }

    private fun ensureBackend(context: Context): Backend {
        return backend ?: synchronized(this) {
            backend ?: GoBackend(context.applicationContext).also { backend = it }
        }
    }

    fun loadConfig(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CONFIG, "").orEmpty()

    fun saveConfig(context: Context, text: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CONFIG, text.trim())
            .apply()
    }

    fun isAutoConnectEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, false)

    fun setAutoConnect(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_AUTO, enabled)
            .apply()
    }

    fun parseAssignedIp(configText: String): String {
        val m = Regex("""(?im)^Address\s*=\s*([^\r\n,]+)""").find(configText) ?: return ""
        return m.groupValues[1].trim()
    }

    fun currentState(context: Context): WireGuardUiState {
        val cfg = loadConfig(context)
        val auto = isAutoConnectEnabled(context)
        val ip = parseAssignedIp(cfg)
        val up = runCatching { ensureBackend(context).getState(tunnel) == Tunnel.State.UP }.getOrDefault(false)
        return WireGuardUiState(
            connected = up,
            connecting = false,
            autoConnect = auto,
            assignedIp = ip,
            statusText = if (up) "Conectado ($ip)" else "Desconectado",
            configText = cfg,
        )
    }

    /** Returns the Android VPN consent Intent if permission hasn't been granted yet, or null if ready. */
    fun prepareIntent(context: Context): Intent? =
        runCatching { GoBackend.VpnService.prepare(context) }.getOrNull()

    fun connect(context: Context, onState: (WireGuardUiState) -> Unit) {
        val cfgText = loadConfig(context)
        val auto = isAutoConnectEnabled(context)
        val ip = parseAssignedIp(cfgText)
        if (cfgText.isBlank()) {
            onState(WireGuardUiState(false, false, auto, "", "Cole o .conf antes de conectar", cfgText))
            return
        }
        onState(WireGuardUiState(false, true, auto, ip, "Conectando...", cfgText))
        Thread({
            try {
                val cfg = Config.parse(ByteArrayInputStream(cfgText.toByteArray(Charsets.UTF_8)))
                ensureBackend(context).setState(tunnel, Tunnel.State.UP, cfg)
                onState(WireGuardUiState(true, false, auto, ip, "Conectado ($ip)", cfgText))
            } catch (e: Exception) {
                onState(WireGuardUiState(false, false, auto, ip, "Erro VPN: ${e.message ?: "falha"}", cfgText))
            }
        }, "obdlog-wg-up").apply { isDaemon = true; start() }
    }

    fun disconnect(context: Context, onState: (WireGuardUiState) -> Unit) {
        val cfgText = loadConfig(context)
        val auto = isAutoConnectEnabled(context)
        val ip = parseAssignedIp(cfgText)
        Thread({
            runCatching { ensureBackend(context).setState(tunnel, Tunnel.State.DOWN, null) }
            onState(WireGuardUiState(false, false, auto, ip, "Desconectado", cfgText))
        }, "obdlog-wg-down").apply { isDaemon = true; start() }
    }
}
