package dev.m3vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.m3vpn.core.NativeCore
import dev.m3vpn.core.Server
import dev.m3vpn.data.AppEntry
import dev.m3vpn.data.AppStore
import dev.m3vpn.data.SubscriptionFetcher
import dev.m3vpn.data.loadLaunchableApps
import dev.m3vpn.ui.QrDialog
import dev.m3vpn.ui.SplitAppsDialog
import dev.m3vpn.ui.theme.M3VpnTheme
import dev.m3vpn.vpn.M3VpnService
import dev.m3vpn.vpn.TunnelRuntime
import dev.m3vpn.vpn.VpnController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var store: AppStore
    private val sharedText = MutableStateFlow<String?>(null)

    private var debugTunnel = false
    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            if (debugTunnel) startVpnService() else requestNotificationsAndStart()
        }
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startVpnService() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppStore(this)
        sharedText.value = intentText(intent)
        val initialServers = runCatching {
            NativeCore.parseServersJson(store.serversJson)
        }.getOrDefault(emptyList())

        if (intent?.getBooleanExtra(EXTRA_DEBUG_TUNNEL, false) == true) {
            debugStart()
        }

        setContent {
            M3VpnTheme {
                val incoming by sharedText.collectAsState()
                val apps by produceState(initialValue = emptyList<AppEntry>()) {
                    value = withContext(Dispatchers.IO) { loadLaunchableApps(this@MainActivity) }
                }
                M3VpnScreen(
                    initialText = store.subscriptionText,
                    initialServers = initialServers,
                    incoming = incoming,
                    apps = apps,
                    excluded = store.excludedPackages,
                    dns = store.dnsServer,
                    onImport = ::importSubscription,
                    onConnect = ::connect,
                    onDisconnect = ::disconnect,
                    onToggleExcluded = ::toggleExcluded,
                    onDnsChange = { value ->
                        store.dnsServer = value
                        VpnController.dnsServer = value
                    },
                )
            }
        }
    }

    private fun debugStart() {
        debugTunnel = true
        VpnController.currentConfig = DEBUG_DIRECT_CONFIG
        VpnController.excludedPackages = store.excludedPackages
        VpnController.dnsServer = store.dnsServer
        val prepared = VpnService.prepare(this)
        if (prepared != null) vpnPermission.launch(prepared) else startVpnService()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedText.value = intentText(intent)
    }

    private fun intentText(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
        Intent.ACTION_VIEW -> intent.dataString
        else -> null
    }

    private suspend fun importSubscription(input: String): List<Server> =
        withContext(Dispatchers.IO) {
            require(input.isNotBlank()) { "Пустая подписка" }
            val body = if (input.startsWith("http://") || input.startsWith("https://")) {
                SubscriptionFetcher.fetch(input)
            } else {
                input
            }
            val json = NativeCore.parseSubscription(body)
            val servers = NativeCore.parseServersJson(json)
            store.serversJson = json
            store.subscriptionText = input
            servers
        }

    private fun connect(server: Server) {
        if (!TunnelRuntime.available) {
            Toast.makeText(this, TunnelRuntime.missingMessage, Toast.LENGTH_LONG).show()
            return
        }
        VpnController.currentConfig = NativeCore.buildConfig(server.config.toString())
        VpnController.excludedPackages = store.excludedPackages
        VpnController.dnsServer = store.dnsServer
        val prepared = VpnService.prepare(this)
        if (prepared != null) {
            vpnPermission.launch(prepared)
        } else {
            requestNotificationsAndStart()
        }
    }

    private fun requestNotificationsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startVpnService()
    }

    private fun startVpnService() {
        startForegroundService(
            Intent(this, M3VpnService::class.java).setAction(M3VpnService.ACTION_CONNECT),
        )
    }

    private fun disconnect() {
        startService(
            Intent(this, M3VpnService::class.java).setAction(M3VpnService.ACTION_DISCONNECT),
        )
    }

    companion object {
        private const val EXTRA_DEBUG_TUNNEL = "debug_tunnel"

        // Debug-only loopback tunnel: validates VpnService + libbox openTun
        // without needing a proxy subscription. CI launches the app with
        // `--ez debug_tunnel true`.
        private val DEBUG_DIRECT_CONFIG = """
            {
              "log": { "level": "info" },
              "dns": {
                "servers": [{ "type": "udp", "tag": "remote", "server": "1.1.1.1" }],
                "final": "remote"
              },
              "inbounds": [{
                "type": "tun",
                "tag": "tun-in",
                "interface_name": "tun0",
                "mtu": 1500,
                "address": ["10.0.0.2/30"],
                "auto_route": false,
                "strict_route": false,
                "stack": "gvisor"
              }],
              "outbounds": [
                { "type": "direct", "tag": "proxy" },
                { "type": "block", "tag": "block" }
              ],
              "route": { "final": "proxy", "auto_detect_interface": true }
            }
        """.trimIndent()
    }

    private fun toggleExcluded(packageName: String) {
        val next = store.excludedPackages.toMutableSet()
        if (!next.add(packageName)) next.remove(packageName)
        store.excludedPackages = next
        VpnController.excludedPackages = next
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun M3VpnScreen(
    initialText: String,
    initialServers: List<Server>,
    incoming: String?,
    apps: List<AppEntry>,
    excluded: Set<String>,
    dns: String,
    onImport: suspend (String) -> List<Server>,
    onConnect: (Server) -> Unit,
    onDisconnect: () -> Unit,
    onToggleExcluded: (String) -> Unit,
    onDnsChange: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var subscription by remember { mutableStateOf(initialText) }
    var servers by remember { mutableStateOf(initialServers) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var showSplit by remember { mutableStateOf(false) }
    var dnsValue by remember { mutableStateOf(dns) }
    val vpnState by VpnController.state.collectAsState()

    LaunchedEffect(incoming) {
        if (!incoming.isNullOrBlank()) subscription = incoming
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("m3vpn · ${NativeCore.version()}") })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = subscription,
                onValueChange = { subscription = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.subscription_hint)) },
                minLines = 3,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            error = null
                            try {
                                servers = onImport(subscription.trim())
                            } catch (exception: Exception) {
                                error = exception.message ?: "Ошибка импорта"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = subscription.isNotBlank() && !busy,
                ) {
                    Text(if (busy) "…" else stringResource(R.string.import_subscription))
                }
                OutlinedButton(
                    onClick = { showQr = true },
                    enabled = subscription.isNotBlank(),
                ) {
                    Text("QR")
                }
                OutlinedButton(onClick = { showSplit = true }) {
                    Text("Вне VPN: ${excluded.size}")
                }
            }
            OutlinedTextField(
                value = dnsValue,
                onValueChange = { value ->
                    dnsValue = value
                    onDnsChange(value.trim())
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("DNS") },
                singleLine = true,
            )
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

    if (showQr) {
        QrDialog(text = subscription, onDismiss = { showQr = false })
    }
    if (showSplit) {
        SplitAppsDialog(
            apps = apps,
            selected = excluded,
            onToggle = onToggleExcluded,
            onDismiss = { showSplit = false },
        )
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
