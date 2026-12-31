package com.autometrics.ferrumobd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autometrics.ferrumobd.BuildConfig
import com.autometrics.ferrumobd.update.AppUpdater
import com.autometrics.ferrumobd.update.RemoteApkInfo
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
internal fun UpdatePromptDialog(
    remoteInfo: RemoteApkInfo,
    serverUrl: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember { AppUpdater(context.applicationContext) }

    var downloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableStateOf<Long?>(null) }
    var readyFile by remember { mutableStateOf<File?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun triggerDownloadOrInstall() {
        if (downloading) return
        val cached = readyFile
        if (cached != null && cached.exists()) {
            val started = updater.installApk(context, cached)
            if (!started) {
                infoMessage = "Autorize 'Instalar apps desconhecidos' para o OBDLog e toque em 'Instalar APK'."
            }
            return
        }

        scope.launch {
            downloading = true
            downloadedBytes = 0L
            totalBytes = null
            errorMessage = null
            infoMessage = null
            try {
                val apkFile = updater.downloadLatestApk(serverUrl) { done, total ->
                    downloadedBytes = done
                    totalBytes = total
                }
                downloading = false
                readyFile = apkFile
                val started = updater.installApk(context, apkFile)
                if (!started) {
                    infoMessage = "Autorize 'Instalar apps desconhecidos' para o OBDLog e toque em 'Instalar APK'."
                }
            } catch (e: Exception) {
                downloading = false
                errorMessage = e.message ?: "Erro ao baixar atualização do servidor."
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        containerColor = CardElevated,
        shape = CardShape,
        title = {
            Text(
                text = "Nova atualização disponível",
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = buildString {
                        append("Instalada: v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})\n")
                        append("Disponível: v${remoteInfo.versionName.ifBlank { "?" }} (#${remoteInfo.versionCode})")
                        remoteInfo.sha?.take(7)?.let { append(" · $it") }
                    },
                    color = TextSecondary,
                    fontSize = 13.sp,
                )

                if (downloading) {
                    Text(
                        text = formatDownloadProgress(downloadedBytes, totalBytes),
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                    val total = totalBytes
                    if (total != null && total > 0L) {
                        LinearProgressIndicator(
                            progress = { (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = AccentCyan,
                            trackColor = TrackDark,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = AccentCyan,
                            trackColor = TrackDark,
                        )
                    }
                }

                infoMessage?.let { msg ->
                    Text(text = msg, color = AccentAmber, fontSize = 12.sp)
                }

                errorMessage?.let { err ->
                    Text(text = err, color = AccentRed, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            PillButton(
                label = when {
                    downloading -> "Baixando..."
                    readyFile != null -> "Instalar APK"
                    else -> "Atualizar agora"
                },
                bgColor = if (downloading) TrackDark else AccentCyan,
                textColor = if (downloading) TextMuted else BgCanvas,
                height = 36.dp,
                onClick = { triggerDownloadOrInstall() },
            )
        },
        dismissButton = {
            if (!downloading) {
                TextButton(onClick = onDismiss) {
                    Text("Depois", color = TextMuted)
                }
            }
        },
    )
}

private fun formatDownloadProgress(done: Long, total: Long?): String {
    val doneMb = done.toDouble() / (1024.0 * 1024.0)
    return if (total != null && total > 0L) {
        val totalMb = total.toDouble() / (1024.0 * 1024.0)
        val pct = ((done * 100L) / total).coerceIn(0L, 100L)
        String.format(Locale.US, "Baixando APK: %.1f / %.1f MB (%d%%)", doneMb, totalMb, pct)
    } else {
        String.format(Locale.US, "Baixando APK: %.1f MB", doneMb)
    }
}
