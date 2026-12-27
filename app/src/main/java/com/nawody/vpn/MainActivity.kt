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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
                var showManual by remember { mutableStateOf(false) }
                var manualConfig by remember { mutableStateOf("") }
                var manualName by remember { mutableStateOf("") }
                var selectedManualProtocol by remember { mutableStateOf(ConfigParser.selectableProtocols.first()) }
                var protocolMenuExpanded by remember { mutableStateOf(false) }
                var pendingExport by remember { mutableStateOf<Profile?>(null) }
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
                val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val profile = pendingExport
                    pendingExport = null
                    if (uri != null && profile != null) runCatching {
                        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(profile.rawConfig) }
                            ?: error("Impossible d'ouvrir le fichier.")
                    }.onSuccess { notice = "Configuration exportée." }
                        .onFailure { notice = "Export impossible : ${it.message ?: "erreur"}" }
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

                val scroll = rememberScrollState()
                Surface(Modifier.fillMaxSize(), color = Color(0xFF090E1B)) {
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                Icon(Icons.Outlined.Shield, contentDescription = "Logo NAWODY", tint = Color(0xFF91A8FF), modifier = Modifier.size(44.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text("NAWODY", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                                Text("VPN • CLIENT MULTI-PROTOCOLE", color = Color(0xFFAAB6CC), fontSize = 11.sp)
                            }
                            IconButton(onClick = { notice = "Paramètres avancés à venir." }) { Icon(Icons.Outlined.Settings, contentDescription = "Paramètres", tint = Color(0xFFAAB6CC)) }
                        }
                        Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF19253A))) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.WifiTethering, contentDescription = null, tint = Color(0xFF91A8FF))
                                    Spacer(Modifier.width(8.dp))
                                    Text("ÉTAT DE LA CONNEXION", color = Color(0xFFAAB6CC), fontWeight = FontWeight.Bold)
                                }
                                Text(tunnelStatus, color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                                OutlinedButton(onClick = { requestDisconnect() }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                                    Spacer(Modifier.width(7.dp))
                                    Text("Déconnecter")
                                }
                            }
                        }
                        Text("AJOUTER UNE CONFIGURATION", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null); Spacer(Modifier.width(5.dp)); Text("Fichier")
                            }
                            OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = null); Spacer(Modifier.width(5.dp)); Text("Coller")
                            }
                        }
                        OutlinedButton(onClick = {
                            qrScanner.startScan().addOnSuccessListener(this@MainActivity) { barcode ->
                                val profile = barcode.rawValue?.let { ConfigParser.parse(it, "QR Code") }
                                if (profile != null) addProfile(profile) else notice = "QR Code vide ou non reconnu."
                            }.addOnFailureListener(this@MainActivity) { notice = "Scan impossible : ${it.message ?: "erreur"}" }
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Scanner un QR Code")
                        }
                        Button(onClick = { showManual = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.Edit, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Saisir une configuration manuellement")
                        }
                        Text("TYPES DE CONFIGURATION", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        val types = listOf(
                            Triple("V2Ray / Xray", "VLESS • VMess • Trojan", Icons.Outlined.Hub),
                            Triple("SSH", "SSH / tunnel", Icons.Outlined.Terminal),
                            Triple("TLS/SSL (stunnel)", "Fichier .conf", Icons.Outlined.Lock),
                            Triple("TLS/SSL", "Connexion sécurisée", Icons.Outlined.VerifiedUser),
                            Triple("HTTP", "Proxy HTTP / CONNECT", Icons.Outlined.Language)
                        )
                        types.chunked(2).forEach { group ->
                            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                group.forEach { (name, subtitle, icon) ->
                                    Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color(0xFF19253A)), shape = RoundedCornerShape(15.dp)) {
                                        Column(Modifier.padding(13.dp)) {
                                            Icon(icon, contentDescription = null, tint = Color(0xFF91A8FF))
                                            Text(name, color = Color.White, fontWeight = FontWeight.Bold)
                                            Text(subtitle, color = Color(0xFFAAB6CC), fontSize = 10.sp)
                                        }
                                    }
                                }
                                if (group.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("MES PROFILS (${profiles.size})", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                Text("Profils conservés dans le coffre chiffré", color = Color(0xFFAAB6CC), fontSize = 11.sp)
                            }
                            Icon(Icons.Outlined.CloudDone, contentDescription = "Stockage sécurisé", tint = Color(0xFF91A8FF))
                        }
                        if (profiles.isEmpty()) Text("Aucun profil enregistré. Importe un fichier ou colle une configuration.", color = Color(0xFFAAB6CC))
                        profiles.forEach { profile ->
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF19253A)), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Dns, contentDescription = null, tint = Color(0xFF91A8FF))
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(profile.name, color = Color.White, fontWeight = FontWeight.Bold)
                                            Text(profile.protocol, color = Color(0xFFAAB6CC), fontSize = 12.sp)
                                        }
                                        IconButton(onClick = {
                                            pendingExport = profile
                                            exportLauncher.launch("${profile.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}.conf")
                                        }) { Icon(Icons.Outlined.FileDownload, contentDescription = "Exporter", tint = Color(0xFF91A8FF)) }
                                    }
                                    if (profile.protocol in setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON")) {
                                        Button(onClick = { requestConnection(profile) }, modifier = Modifier.fillMaxWidth()) { Text("Connecter avec Xray") }
                                    } else Text("Format reconnu • moteur de connexion à intégrer", color = Color(0xFFFFD18B), fontSize = 11.sp)
                                }
                            }
                        }
                        Text(notice, color = Color(0xFFAAB6CC), fontSize = 11.sp)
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
                if (showManual) AlertDialog(
                    onDismissRequest = { showManual = false },
                    title = { Text("Configuration manuelle") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box {
                                OutlinedButton(onClick = { protocolMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(selectedManualProtocol, modifier = Modifier.weight(1f))
                                    Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
                                }
                                DropdownMenu(expanded = protocolMenuExpanded, onDismissRequest = { protocolMenuExpanded = false }) {
                                    ConfigParser.selectableProtocols.forEach { protocol ->
                                        DropdownMenuItem(text = { Text(protocol) }, onClick = {
                                            selectedManualProtocol = protocol
                                            protocolMenuExpanded = false
                                        })
                                    }
                                }
                            }
                            OutlinedTextField(value = manualName, onValueChange = { manualName = it }, label = { Text("Nom du profil") }, singleLine = true)
                            OutlinedTextField(value = manualConfig, onValueChange = { manualConfig = it }, label = { Text("Configuration") }, minLines = 5)
                        }
                    },
                    confirmButton = { TextButton(onClick = {
                        ConfigParser.parse(manualConfig, "Saisie manuelle", selectedManualProtocol)?.let { profile ->
                            addProfile(if (manualName.isBlank()) profile else profile.copy(name = manualName.trim()))
                            manualConfig = ""
                            manualName = ""
                            showManual = false
                        } ?: run { notice = "La configuration est vide." }
                    }) { Text("Enregistrer") } },
                    dismissButton = { TextButton(onClick = { showManual = false }) { Text("Annuler") } }
                )
                )
            }
        }
    }
}
