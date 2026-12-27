package com.nawody.vpn

import android.app.Activity
import android.net.VpnService
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nawody.vpn.data.ConfigParser
import com.nawody.vpn.data.Profile
import com.nawody.vpn.data.ProfileStore
import com.nawody.vpn.vpn.NawodyVpnService
import com.nawody.vpn.ui.theme.NawodyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NawodyTheme {
                val profiles = remember { mutableStateListOf<Profile>() }
                val scope = rememberCoroutineScope()
                val qrScanner = remember {
                    GmsBarcodeScanning.getClient(
                        this@MainActivity,
                        GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                            .build()
                    )
                }

                var notice by remember { mutableStateOf("Chargement des profils…") }
                var tunnelStatus by remember { mutableStateOf("Aucun tunnel actif") }
                var storageReady by remember { mutableStateOf(false) }
                var showPaste by remember { mutableStateOf(false) }
                var pasted by remember { mutableStateOf("") }
                var pendingConnection by remember { mutableStateOf<Profile?>(null) }

                DisposableEffect(Unit) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(context: Context?, intent: Intent?) {
                            val state = intent?.getStringExtra(NawodyVpnService.EXTRA_STATE) ?: return
                            tunnelStatus = state
                            notice = state
                        }
                    }
                    val filter = IntentFilter(NawodyVpnService.ACTION_STATE)
                    if (Build.VERSION.SDK_INT >= 33) {
                        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    } else {
                        @Suppress("DEPRECATION")
                        registerReceiver(receiver, filter)
                    }
                    onDispose { unregisterReceiver(receiver) }
                }

                fun startVpn(profile: Profile) {
                    val serviceIntent = Intent(this@MainActivity, NawodyVpnService::class.java).apply {
                        action = NawodyVpnService.ACTION_CONNECT
                        putExtra(NawodyVpnService.EXTRA_RAW_CONFIG, profile.rawConfig)
                        putExtra(NawodyVpnService.EXTRA_PROTOCOL, profile.protocol)
                        putExtra(NawodyVpnService.EXTRA_NAME, profile.name)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                    else startService(serviceIntent)
                    tunnelStatus = "Connexion en cours…"
                    notice = "Démarrage du moteur Xray demandé pour ${profile.name}."
                }

                fun persistProfiles() {
                    val snapshot = profiles.toList()
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) { ProfileStore(this@MainActivity).save(snapshot) }
                        }.onFailure {
                            notice = "Enregistrement sécurisé impossible : ${it.message ?: "erreur"}"
                        }
                    }
                }

                fun addProfile(profile: Profile) {
                    if (!storageReady) {
                        notice = "Stockage sécurisé indisponible : import bloqué pour préserver les profils existants."
                        return
                    }
                    if (profiles.none { it.rawConfig == profile.rawConfig }) {
                        profiles.add(profile)
                        persistProfiles()
                        notice = "${profile.protocol} importé ; la connexion est disponible uniquement pour les formats Xray pris en charge."
                    } else {
                        notice = "Ce profil est déjà présent."
                    }
                }

                LaunchedEffect(Unit) {
                    runCatching {
                        withContext(Dispatchers.IO) { ProfileStore(this@MainActivity).load() }
                    }.onSuccess { saved ->
                        profiles.addAll(saved)
                        storageReady = true
                        notice = if (saved.isEmpty()) "Importe un profil pour commencer." else "${saved.size} profil(s) chargé(s) depuis le stockage chiffré."
                    }.onFailure {
                        storageReady = false
                        notice = "Lecture du stockage sécurisé impossible. Les données existantes sont conservées ; nouvel import bloqué."
                    }
                }

                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.onSuccess { content ->
                        val profile = content?.let { ConfigParser.parse(it, "Fichier") }
                        if (profile != null) addProfile(profile) else notice = "Fichier vide ou illisible."
                    }.onFailure { notice = "Lecture impossible : ${it.message ?: "erreur"}" }
                }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    val selected = pendingConnection
                    pendingConnection = null
                    if (result.resultCode == Activity.RESULT_OK && selected != null) {
                        startVpn(selected)
                    } else {
                        notice = "Autorisation VPN refusée ou connexion annulée."
                    }
                }

                fun requestConnection(profile: Profile) {
                    pendingConnection = profile
                    val prepare = VpnService.prepare(this@MainActivity)
                    if (prepare == null) {
                        pendingConnection = null
                        startVpn(profile)
                    } else {
                        permission.launch(prepare)
                    }
                }

                fun requestDisconnect() {
                    startService(
                        Intent(this@MainActivity, NawodyVpnService::class.java)
                            .setAction(NawodyVpnService.ACTION_DISCONNECT)
                    )
                    tunnelStatus = "Arrêt en cours…"
                    notice = "Arrêt du tunnel demandé."
                }

                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("NAWODY", style = MaterialTheme.typography.headlineLarge)
                        Text("VPN • CLIENT UNIVERSEL", style = MaterialTheme.typography.labelMedium)
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("ÉTAT", style = MaterialTheme.typography.labelMedium)
                                Text(tunnelStatus, style = MaterialTheme.typography.titleLarge)
                                Text("État communiqué par le service VPN")
                                OutlinedButton(onClick = { requestDisconnect() }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Déconnecter")
                                }
                            }
                        }
                        Text("IMPORTER UN PROFIL", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Fichier") }
                            OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.weight(1f)) { Text("Coller un lien") }
                        }
                        OutlinedButton(onClick = {
                            qrScanner.startScan()
                                .addOnSuccessListener(this@MainActivity) { barcode ->
                                    val value = barcode.rawValue
                                    val profile = value?.let { ConfigParser.parse(it, "QR Code") }
                                    if (profile != null) addProfile(profile) else notice = "QR Code vide ou format non reconnu."
                                }
                                .addOnCanceledListener { notice = "Lecture QR annulée." }
                                .addOnFailureListener(this@MainActivity) {
                                    notice = "Lecture QR impossible : ${it.message ?: "erreur"}"
                                }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Scanner un QR Code") }
                        Text(notice, style = MaterialTheme.typography.bodySmall)
                        Text("PROFILS (${profiles.size})", style = MaterialTheme.typography.titleMedium)
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(profiles, key = { it.id }) { profile ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                        Text(profile.name, style = MaterialTheme.typography.titleSmall)
                                        Text(profile.protocol, style = MaterialTheme.typography.bodySmall)
                                        Text("Enregistré localement", style = MaterialTheme.typography.labelSmall)
                                        if (profile.protocol in setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON")) {
                                            Button(
                                                onClick = { requestConnection(profile) },
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Connecter avec Xray") }
                                        } else {
                                            Text("Moteur non disponible pour ce protocole", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (showPaste) AlertDialog(
                    onDismissRequest = { showPaste = false },
                    title = { Text("Importer une configuration") },
                    text = { OutlinedTextField(value = pasted, onValueChange = { pasted = it }, label = { Text("URI ou configuration") }, minLines = 3) },
                    confirmButton = { TextButton(onClick = {
                        val profile = ConfigParser.parse(pasted, "Collage")
                        if (profile != null) addProfile(profile) else notice = "Configuration vide."
                        pasted = ""
                        showPaste = false
                    }) { Text("Importer") } },
                    dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Annuler") } }
                )
            }
        }
    }
}
