package dev.m3vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.m3vpn.core.NativeCore
import dev.m3vpn.core.Server
import dev.m3vpn.ui.theme.M3VpnTheme
import dev.m3vpn.vpn.M3VpnService
import dev.m3vpn.vpn.VpnController

class MainActivity : ComponentActivity() {
    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) startVpn()
        }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            M3VpnTheme {
                M3VpnScreen(
                    onImport = ::importSubscription,
                    onConnect = ::connect,
                    onDisconnect = ::disconnect,
                )
            }
        }
    }

    private fun importSubscription(body: String): List<Server> =
        NativeCore.parseServers(body)

    private fun connect(server: Server) {
        VpnController.currentConfig = NativeCore.buildConfig(server.config.toString())
        val prepared = VpnService.prepare(this)
        if (prepared != null) {
            vpnPermission.launch(prepared)
        } else {
            startVpn()
        }
    }

    private fun startVpn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startForegroundService(
            Intent(this, M3VpnService::class.java).setAction(M3VpnService.ACTION_CONNECT),
        )
    }

    private fun disconnect() {
        startService(
            Intent(this, M3VpnService::class.java).setAction(M3VpnService.ACTION_DISCONNECT),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun M3VpnScreen(
    onImport: (String) -> List<Server>,
    onConnect: (Server) -> Unit,
    onDisconnect: () -> Unit,
) {
    var subscription by remember { mutableStateOf("") }
    var servers by remember { mutableStateOf(emptyList<Server>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val vpnState by VpnController.state.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("m3vpn · ${NativeCore.version()}") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = subscription,
                onValueChange = { subscription = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.subscription_hint)) },
                minLines = 3,
            )
            Button(
                onClick = {
                    error = try {
                        servers = onImport(subscription.trim())
                        null
                    } catch (exception: RuntimeException) {
                        exception.message
                    }
                },
                enabled = subscription.isNotBlank(),
            ) {
                Text(stringResource(R.string.import_subscription))
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (servers.isEmpty()) {
                Text(stringResource(R.string.no_servers), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(servers, key = { it.id }) { server ->
                        ServerRow(
                            server = server,
                            running = vpnState.running,
                            onConnect = { onConnect(server) },
                            onDisconnect = onDisconnect,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerRow(
    server: Server,
    running: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(server.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${server.protocol.uppercase()} · ${server.host ?: "—"}:${server.port ?: ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (running) {
                OutlinedButton(onClick = onDisconnect) {
                    Text(stringResource(R.string.disconnect))
                }
            } else {
                Button(onClick = onConnect) {
                    Text(stringResource(R.string.connect))
                }
            }
        }
    }
}
