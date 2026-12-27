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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.nawody.vpn.data.ApiStatusClient
import com.nawody.vpn.data.AuthClient
import com.nawody.vpn.data.Profile
import com.nawody.vpn.data.ProfileStore
import com.nawody.vpn.vpn.NawodyVpnService
import com.nawody.vpn.ui.theme.NawodyTheme
import com.nawody.vpn.ui.AccountScreen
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
                var apiStatusMessage by remember { mutableStateOf("Vérification du serveur…") }
                var apiOnline by remember { mutableStateOf(false) }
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
                var selectedProfileId by remember { mutableStateOf<String?>(null) }
                var selectedTunnelMode by remember { mutableStateOf("SSH • TLS/SSL (stunnel)") }
                var serverNameIndication by remember { mutableStateOf("") }
                var showTunnelPicker by remember { mutableStateOf(false) }
                var showSniDialog by remember { mutableStateOf(false) }
                var selectedTab by remember { mutableStateOf("Accueil") }
                var signedInEmail by remember { mutableStateOf<String?>(null) }
                var accountBusy by remember { mutableStateOf(false) }
                var accountMessage by remember { mutableStateOf("Connecte-toi pour accéder à ton compte NAWODY.") }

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

                LaunchedEffect(Unit) {
                    runCatching {
                        withContext(Dispatchers.IO) { ApiStatusClient.check() }
                    }.onSuccess { status ->
                        apiOnline = status.online
                        apiStatusMessage = status.message
                    }.onFailure {
                        apiOnline = false
                        apiStatusMessage = "API indisponible • vérifie ta connexion"
                    }
                }

                LaunchedEffect(Unit) {
                    runCatching {
                        withContext(Dispatchers.IO) { AuthClient.restoreSession(this@MainActivity) }
                    }.onSuccess { user ->
                        signedInEmail = user?.email
                        if (user != null) accountMessage = "Session restaurée en toute sécurité."
                    }.onFailure { error ->
                        accountMessage = error.message ?: "Impossible de restaurer la session."
                    }
                }

                fun authenticateAccount(email: String, password: String, create: Boolean) {
                    scope.launch {
                        accountBusy = true
                        accountMessage = if (create) "Création du compte…" else "Connexion…"
                        runCatching {
                            withContext(Dispatchers.IO) {
                                if (create) AuthClient.register(this@MainActivity, email, password)
                                else AuthClient.login(this@MainActivity, email, password)
                            }
                        }.onSuccess { user ->
                            signedInEmail = user.email
                            accountMessage = if (create) "Compte créé et session sécurisée." else "Connexion réussie."
                        }.onFailure { error ->
                            accountMessage = error.message ?: "Connexion impossible."
                        }
                        accountBusy = false
                    }
                }

                fun backupAccountProfiles(phrase: String) {
                    val secret = phrase.toCharArray()
                    scope.launch {
                        accountBusy = true
                        accountMessage = "Chiffrement et sauvegarde des profils…"
                        runCatching {
                            withContext(Dispatchers.IO) { AuthClient.backupProfiles(this@MainActivity, profiles.toList(), secret) }
                        }.onSuccess { accountMessage = "Sauvegarde chiffrée terminée." }
                            .onFailure { error -> accountMessage = error.message ?: "Sauvegarde impossible." }
                        secret.fill('\u0000')
                        accountBusy = false
                    }
                }

                fun restoreAccountProfiles(phrase: String) {
                    val secret = phrase.toCharArray()
                    scope.launch {
                        accountBusy = true
                        accountMessage = "Téléchargement et déchiffrement…"
                        runCatching {
                            withContext(Dispatchers.IO) { AuthClient.restoreProfiles(this@MainActivity, secret) }
                        }.onSuccess { restored ->
                            val merged = profiles.toList().filterNot { local -> restored.any { it.id == local.id } } + restored
                            profiles.clear()
                            profiles.addAll(merged)
                            withContext(Dispatchers.IO) { ProfileStore(this@MainActivity).save(merged) }
                            accountMessage = "${restored.size} profil(s) restauré(s), ${merged.size} au total après fusion."
                            notice = accountMessage
                        }.onFailure { error -> accountMessage = error.message ?: "Restauration impossible." }
                        secret.fill('\u0000')
                        accountBusy = false
                    }
                }

                fun logoutAccount() {
                    scope.launch {
                        accountBusy = true
                        runCatching { withContext(Dispatchers.IO) { AuthClient.logout(this@MainActivity) } }
                            .onSuccess {
                                signedInEmail = null
                                accountMessage = "Déconnexion effectuée."
                            }
                            .onFailure { error ->
                                signedInEmail = null
                                accountMessage = error.message ?: "Session locale effacée."
                            }
                        accountBusy = false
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
                val exportAllLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                    if (uri != null) runCatching {
                        val bundle = profiles.joinToString("\n\n") { p -> "# NAWODY | " + p.name + " | " + p.protocol + "\n" + p.rawConfig }
                        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(bundle) }
                            ?: error("Impossible d'ouvrir le fichier.")
                    }.onSuccess { notice = "Toutes les configurations ont été exportées." }
                        .onFailure { notice = "Export groupé impossible : " + (it.message ?: "erreur") }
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

                val teal = Color(0xFF168A9B)
                val page = Color(0xFFF4F5F6)
                val ink = Color(0xFF20252B)
                val selectedProfile = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()
                Surface(Modifier.fillMaxSize(), color = page) {
                    Column(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxWidth().background(teal)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                IconButton(onClick = { notice = "Menu NAWODY" }) { Icon(Icons.Outlined.Menu, "Menu", tint = Color.White) }
                                Text("NAWODY", Modifier.weight(1f), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                IconButton(onClick = { notice = "Paramètres à venir" }) { Icon(Icons.Outlined.Settings, "Paramètres", tint = Color.White) }
                                IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Outlined.InsertDriveFile, "Importer", tint = Color.White) }
                            }
                            Row(Modifier.fillMaxWidth()) {
                                listOf("Accueil", "Journal", "Outils", "Aide", "Compte").forEach { tab ->
                                    Column(Modifier.weight(1f).clickable { selectedTab = tab }.padding(10.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                        Text(tab, color = Color.White, fontWeight = if (selectedTab == tab) FontWeight.Bold else FontWeight.Normal)
                                        if (selectedTab == tab) Spacer(Modifier.padding(top = 5.dp).width(48.dp).height(3.dp).background(Color.White))
                                    }
                                }
                            }
                        }
                        if (selectedTab == "Accueil") {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                Button(onClick = {
                                    val p = selectedProfile
                                    if (p == null) notice = "Importe une configuration pour commencer."
                                    else if (p.protocol in setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON")) requestConnection(p)
                                    else notice = "Moteur " + p.protocol + " non intégré : ce profil ne peut pas encore démarrer."
                                }, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(30.dp), colors = ButtonDefaults.buttonColors(containerColor = teal)) {
                                    Icon(Icons.Outlined.PowerSettingsNew, null); Spacer(Modifier.width(8.dp)); Text("DÉMARRER", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                Card(Modifier.fillMaxWidth().clickable { showTunnelPicker = true }, colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp), shape = RoundedCornerShape(7.dp)) {
                                    Row(Modifier.padding(17.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Tune, null, tint = teal); Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) { Text("TYPE DE TUNNEL", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold); Text(selectedTunnelMode, color = ink, fontSize = 18.sp) }
                                        Icon(Icons.Outlined.ChevronRight, null, tint = Color.Gray)
                                    }
                                }
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp), shape = RoundedCornerShape(7.dp)) {
                                    Row(Modifier.fillMaxWidth().clickable { showSniDialog = true }.padding(17.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) { Text("INDICATION DE NOM DE SERVEUR (SNI)", color = Color.DarkGray, fontWeight = FontWeight.Bold, fontSize = 13.sp); Text(serverNameIndication.ifBlank { "Configurer le SNI" }, color = ink, fontSize = 16.sp) }
                                        Icon(Icons.Outlined.Edit, null, tint = Color.Gray)
                                    }
                                }
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(7.dp)) { Row(Modifier.padding(15.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Icon(Icons.Outlined.Info, null, tint = teal); Spacer(Modifier.width(10.dp)); Text("NAWODY VPN • Client multi-protocole", color = Color.DarkGray) } }
                                Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(7.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Cloud, null, tint = if (apiOnline) teal else Color.Gray)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("SERVEUR NAWODY", color = Color.DarkGray, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            Text(apiStatusMessage, color = if (apiOnline) teal else Color.Gray, fontSize = 13.sp)
                                        }
                                    }
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Text("PROFILS (" + profiles.size + ")", Modifier.weight(1f), color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold); IconButton(onClick = { exportAllLauncher.launch("nawody-profils.txt") }, enabled = profiles.isNotEmpty()) { Icon(Icons.Outlined.FileDownload, "Exporter tout", tint = teal) } }
                                if (profiles.isEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) { Icon(Icons.Outlined.CloudUpload, null, tint = teal, modifier = Modifier.size(40.dp)); Text("Aucune configuration", color = ink, fontWeight = FontWeight.Bold); Text("Importe un fichier ou colle une configuration.", color = Color.Gray) } }
                                profiles.forEach { profile ->
                                    Card(colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp), shape = RoundedCornerShape(7.dp)) {
                                        Row(Modifier.fillMaxWidth().clickable { selectedProfileId = profile.id }.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            RadioButton(selected = selectedProfile?.id == profile.id, onClick = { selectedProfileId = profile.id }, colors = RadioButtonDefaults.colors(selectedColor = teal))
                                            Column(Modifier.weight(1f)) { Text(profile.name, color = ink, fontWeight = FontWeight.Bold); Text(profile.protocol, color = Color.Gray, fontSize = 12.sp); Text(if (profile.protocol in setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON")) "Moteur Xray disponible • trafic à tester" else "Importé • moteur à intégrer", color = teal, fontSize = 11.sp) }
                                            IconButton(onClick = { pendingExport = profile; exportLauncher.launch("nawody.conf") }) { Icon(Icons.Outlined.FileDownload, "Exporter", tint = teal) }
                                            IconButton(onClick = { profiles.remove(profile); persistProfiles(); if (selectedProfileId == profile.id) selectedProfileId = null; notice = "Profil supprimé." }) { Icon(Icons.Outlined.DeleteOutline, "Supprimer", tint = Color.Gray) }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick = { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = teal)) { Icon(Icons.Outlined.FolderOpen, null); Text("Fichier") }; OutlinedButton(onClick = { showPaste = true }, Modifier.weight(1f)) { Icon(Icons.Outlined.ContentPaste, null); Text("Coller") } }
                                OutlinedButton(onClick = { showManual = true }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Edit, null); Text("Configuration manuelle") }
                                OutlinedButton(onClick = { qrScanner.startScan().addOnSuccessListener(this@MainActivity) { barcode -> val p = barcode.rawValue?.let { ConfigParser.parse(it, "QR Code") }; if (p != null) addProfile(p) else notice = "QR Code non reconnu." }.addOnFailureListener(this@MainActivity) { notice = "Scan impossible." } }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.QrCodeScanner, null); Text("Scanner un QR Code") }
                                Text(notice, color = Color.Gray, fontSize = 12.sp)
                            }
                        } else if (selectedTab == "Compte") {
                            AccountScreen(
                                teal = teal,
                                signedInEmail = signedInEmail,
                                busy = accountBusy,
                                message = accountMessage,
                                onAuthenticate = ::authenticateAccount,
                                onLogout = ::logoutAccount,
                                onBackup = ::backupAccountProfiles,
                                onRestore = ::restoreAccountProfiles
                            )
                        } else {
                            Column(Modifier.weight(1f).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(selectedTab, color = ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                                Text(when (selectedTab) { "Journal" -> tunnelStatus + "\\n" + notice; "Outils" -> "Diagnostic DNS • Résolution de nom • Test serveur"; else -> "Importe une configuration fournie par ton serveur. Le moteur disponible est indiqué sur chaque profil." }, color = Color.DarkGray)
                            }
                        }
                    }
                }
                if (showSniDialog) AlertDialog(
                    onDismissRequest = { showSniDialog = false },
                    title = { Text("Nom de serveur (SNI)") },
                    text = { OutlinedTextField(value = serverNameIndication, onValueChange = { serverNameIndication = it }, label = { Text("Exemple : vpn.example.com") }, singleLine = true) },
                    confirmButton = { TextButton(onClick = { showSniDialog = false }) { Text("ENREGISTRER") } },
                    dismissButton = { TextButton(onClick = { serverNameIndication = ""; showSniDialog = false }) { Text("EFFACER") } }
                )
                if (showTunnelPicker) AlertDialog(onDismissRequest = { showTunnelPicker = false }, title = { Text("Type de tunnel") }, text = { Column { listOf("SSH • Direct", "SSH • Proxy HTTP", "SSH • TLS/SSL (stunnel)", "SSH • TLS/SSL Proxy", "V2Ray / Xray", "Shadowsocks", "HTTP Proxy").forEach { mode -> Row(Modifier.fillMaxWidth().clickable { selectedTunnelMode = mode }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { RadioButton(selected = selectedTunnelMode == mode, onClick = { selectedTunnelMode = mode }); Text(mode) } } } }, confirmButton = { TextButton(onClick = { showTunnelPicker = false }) { Text("ENREGISTRER") } })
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
            }
        }
    }
}
