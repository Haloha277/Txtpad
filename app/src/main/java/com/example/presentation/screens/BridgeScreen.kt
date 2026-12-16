package com.example.presentation.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.bridge.BridgeConnectionState
import com.example.presentation.components.PastelScreenBackdrop
import com.example.presentation.viewmodel.BridgeUiState
import com.example.security.CrashLogger
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTxtPadColors
import java.text.DateFormat
import java.util.Date

@Composable
fun McpBridgeScreen(
    uiState: BridgeUiState,
    onServerUrlChange: (String) -> Unit,
    onUserIdChange: (String) -> Unit,
    onPairDevice: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
    onUnpairDevice: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var lastCrashLog by remember { mutableStateOf(CrashLogger.readLastCrash(context)) }

    val statusColor = when (uiState.runtimeStatus.connectionState) {
        BridgeConnectionState.ONLINE -> colors.success
        BridgeConnectionState.CONNECTING -> colors.accent
        BridgeConnectionState.ERROR -> colors.warning
        BridgeConnectionState.DISCONNECTED,
        BridgeConnectionState.UNPAIRED -> colors.mutedText
    }

    val mcpEndpointUrl = uiState.serverUrlInput.trim().trimEnd('/').let { base ->
        if (base.isNotEmpty()) "$base/mcp" else "https://YOUR-DOMAIN.vercel.app/mcp"
    }
    val canToggleSwitch = !uiState.isPairing &&
        (uiState.storedConfig.isPaired || uiState.serverUrlInput.trim().isNotEmpty())

    PastelScreenBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .navigationBarsPadding()
                .widthIn(max = 680.dp)
                .align(Alignment.TopCenter)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("bridge_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.primaryText)
                }
                Column {
                    Text(
                        "ChatGPT MCP Bridge",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.primaryText
                    )
                    Text(
                        "Auto-reconnect · Outbound HTTPS · Notes stay on device",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live Status Hero Card
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.blueCard,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(colors.cardSurface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val icon = when (uiState.runtimeStatus.connectionState) {
                                            BridgeConnectionState.ONLINE -> Icons.Filled.CheckCircle
                                            BridgeConnectionState.CONNECTING -> Icons.Filled.Sync
                                            else -> Icons.Filled.CloudOff
                                        }
                                        Icon(icon, null, tint = statusColor, modifier = Modifier.size(22.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            "Status: ${uiState.runtimeStatus.connectionState.label}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primaryText
                                        )
                                        val hbText = if (uiState.runtimeStatus.lastHeartbeatEpochMs > 0L) {
                                            val time = DateFormat.getTimeInstance(DateFormat.MEDIUM)
                                                .format(Date(uiState.runtimeStatus.lastHeartbeatEpochMs))
                                            "Last sync: $time"
                                        } else if (uiState.storedConfig.isPaired) {
                                            "Paired · Auto-healing ready"
                                        } else {
                                            "Enter Vercel URL below & toggle ON"
                                        }
                                        Text(
                                            hbText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText
                                        )
                                    }
                                }

                                Switch(
                                    checked = uiState.storedConfig.bridgeEnabled,
                                    onCheckedChange = onToggleBridge,
                                    enabled = canToggleSwitch,
                                    modifier = Modifier.testTag("bridge_enable_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.cardSurface.copy(alpha = 0.85f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("Handled Commands", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                                        Text(
                                            "${uiState.storedConfig.handledCommandCount}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primaryText
                                        )
                                    }
                                }
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.cardSurface.copy(alpha = 0.85f)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text("Last Action", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                                        Text(
                                            uiState.runtimeStatus.lastCommandAction ?: "None yet",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = colors.primaryText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Server Persistence Warning (if Vercel has no Upstash Redis configured)
                val persistenceMode = uiState.runtimeStatus.serverPersistenceMode
                if (persistenceMode == "in-memory-ephemeral" || persistenceMode == "upstash-redis-degraded") {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.yellowCard,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(Icons.Filled.WarningAmber, null, tint = colors.warning, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (persistenceMode == "upstash-redis-degraded") {
                                        "Server Redis connection error ($persistenceMode). Check UPSTASH_REDIS_REST_URL & UPSTASH_REDIS_REST_TOKEN in Vercel env vars to avoid timeouts."
                                    } else {
                                        "Server is running in ephemeral memory mode. Add UPSTASH_REDIS_REST_URL, UPSTASH_REDIS_REST_TOKEN, and TXTPAD_AUTH_SECRET in Vercel Settings → Environment Variables so ChatGPT never hits cross-instance timeouts."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                            }
                        }
                    }
                }

                // Status / Error Banner
                if (uiState.errorMessage != null || uiState.statusBanner != null) {
                    item {
                        val isError = uiState.errorMessage != null
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isError) colors.pinkCard else colors.yellowCard,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Text(
                                text = uiState.errorMessage ?: uiState.statusBanner.orEmpty(),
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText
                            )
                        }
                    }
                }

                // Pairing Card
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Hub, null, tint = colors.accent)
                                Spacer(Modifier.width(8.dp))
                                Text("Server Pairing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }

                            OutlinedTextField(
                                value = uiState.serverUrlInput,
                                onValueChange = onServerUrlChange,
                                label = { Text("MCP Server URL (Vercel)") },
                                placeholder = { Text("https://txtpad-mcp.vercel.app") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bridge_server_url_input")
                            )

                            OutlinedTextField(
                                value = uiState.userIdInput,
                                onValueChange = onUserIdChange,
                                label = { Text("Workspace / User ID") },
                                placeholder = { Text("txtpad-default-user") },
                                singleLine = true,
                                supportingText = {
                                    Text("Must match the User ID entered on the ChatGPT OAuth approval page.")
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bridge_user_id_input")
                            )

                            Text(
                                text = "Device ID: ${uiState.storedConfig.deviceId}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = colors.secondaryText
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onPairDevice,
                                    enabled = !uiState.isPairing,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = colors.ctaNavy),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("bridge_pair_button")
                                ) {
                                    if (uiState.isPairing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = Color.White
                                        )
                                    } else {
                                        Icon(Icons.Filled.Link, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (uiState.storedConfig.isPaired) "Re-Pair Device" else "Pair Device",
                                            color = Color.White
                                        )
                                    }
                                }

                                if (uiState.storedConfig.isPaired) {
                                    OutlinedButton(
                                        onClick = onUnpairDevice,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("bridge_unpair_button")
                                    ) {
                                        Icon(Icons.Filled.LinkOff, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Unpair")
                                    }
                                }
                            }
                        }
                    }
                }

                // Copyable ChatGPT Connector Endpoint + Step-by-Step Guide + Background Battery Tip
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = colors.cardSurface,
                        border = BorderStroke(1.dp, colors.border)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("ChatGPT Custom MCP Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "1. Set UPSTASH_REDIS_REST_URL, UPSTASH_REDIS_REST_TOKEN, and TXTPAD_AUTH_SECRET in Vercel env vars.\n" +
                                    "2. Enter your Vercel URL above and switch Remote Bridge ON (auto-pairs automatically).\n" +
                                    "3. In ChatGPT → Settings → Connectors, add a Custom MCP Connector using OAuth and this MCP URL:",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.inactiveSurface,
                                border = BorderStroke(1.dp, colors.border)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = mcpEndpointUrl,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = colors.primaryText,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(mcpEndpointUrl))
                                            onShowMessage("Copied MCP endpoint URL")
                                        },
                                        modifier = Modifier.testTag("bridge_copy_mcp_url")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, "Copy MCP URL", tint = colors.accent)
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    val appDetailsIntent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                    val started = runCatching {
                                        context.startActivity(batteryIntent)
                                        true
                                    }.getOrElse {
                                        runCatching {
                                            context.startActivity(appDetailsIntent)
                                            true
                                        }.getOrDefault(false)
                                    }
                                    if (!started) {
                                        onShowMessage("Open Android Settings → Apps → TxtPad → Battery → Unrestricted.")
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("bridge_battery_settings_button")
                            ) {
                                Icon(Icons.Filled.BatterySaver, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Allow Background Network (Battery Settings)")
                            }

                            HorizontalDivider(color = colors.border.copy(alpha = 0.5f))

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Lock, null, tint = colors.success, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "PIN/AES locked documents remain strictly unreadable and uneditable from ChatGPT.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                        }
                    }
                }

                // Captured Diagnostic Crash Log (only visible if an uncaught exception occurred previously)
                val crashText = lastCrashLog
                if (crashText != null) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = colors.pinkCard,
                            border = BorderStroke(1.dp, colors.border)
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.BugReport, null, tint = colors.danger)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "Last Crash Log",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.primaryText
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = {
                                                clipboard.setText(AnnotatedString(crashText))
                                                onShowMessage("Copied crash log")
                                            },
                                            modifier = Modifier.testTag("bridge_copy_crash_log")
                                        ) {
                                            Icon(Icons.Filled.ContentCopy, "Copy crash log", tint = colors.primaryText)
                                        }
                                        IconButton(
                                            onClick = {
                                                CrashLogger.clearLastCrash(context)
                                                lastCrashLog = null
                                            },
                                            modifier = Modifier.testTag("bridge_clear_crash_log")
                                        ) {
                                            Icon(Icons.Filled.DeleteOutline, "Clear crash log", tint = colors.primaryText)
                                        }
                                    }
                                }
                                Text(
                                    text = crashText.take(1500),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = colors.primaryText
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
