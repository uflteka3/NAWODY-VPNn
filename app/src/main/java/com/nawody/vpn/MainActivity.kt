package com.nawody.vpn

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.nawody.vpn.data.ApiStatusClient
import com.nawody.vpn.data.AuthClient
import com.nawody.vpn.data.ConfigParser
import com.nawody.vpn.data.LockedConfig
import com.nawody.vpn.data.SshSettings
import com.nawody.vpn.data.Profile
import com.nawody.vpn.data.ProfileStore
import com.nawody.vpn.ui.AccountScreen
import com.nawody.vpn.ui.EditRawDialog
import com.nawody.vpn.ui.PasswordDialog
import com.nawody.vpn.ui.HomeScreen
import com.nawody.vpn.ui.JournalScreen
import com.nawody.vpn.ui.SshDialog
import com.nawody.vpn.ui.theme.NawodyTeal
import com.nawody.vpn.ui.theme.NawodyTheme
import com.nawody.vpn.vpn.NawodyVpnService
import com.nawody.vpn.vpn.TunnelPhase
import com.nawody.vpn.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SUPPORTED_PROTOCOLS = setOf("VLESS / Xray", "VMess / Xray", "Trojan / Xray", "Shadowsocks", "Xray JSON", "SSH")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        setContent {
            NawodyTheme {
                val profiles = remember { mutableStateListOf<Profile>() }
                val scope = rememberCoroutineScope()
                val snackbar = remember { SnackbarHostState() }
                val preferences = remember { getSharedPreferences("nawody_ui", Context.MODE_PRIVATE) }
                val status by VpnState.status.collectAsState()
                val log by VpnState.log.collectAsState()
                val qrScanner = remember {
                    GmsBarcodeScanning.getClient(
                        this@MainActivity,
                        GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                    )
                }

                var storageReady by remember { mutableStateOf(false) }
                var selectedTab by rememberSaveable { mutableStateOf("Accueil") }
                var selectedProfileId by remember { mutableStateOf(preferences.getString("selected", null)) }
                var showAdd by rememberSaveable { mutableStateOf(false) }
                var pendingEdit by remember { mutableStateOf<Profile?>(null) }
                var pendingLock by remember { mutableStateOf<Profile?>(null) }
                var lockedText by remember { mutableStateOf<String?>(null) }
                var lockedOutput by remember { mutableStateOf<String?>(null) }
                var showSsh by rememberSaveable { mutableStateOf(false) }
                var showManual by rememberSaveable { mutableStateOf(false) }
                var pasted by rememberSaveable { mutableStateOf("") }
                var showPaste by rememberSaveable { mutableStateOf(false) }
                var manualConfig by rememberSaveable { mutableStateOf("") }
                var manualName by rememberSaveable { mutableStateOf("") }
                var manualProtocol by rememberSaveable { mutableStateOf(ConfigParser.selectableProtocols.first()) }
                var protocolMenu by remember { mutableStateOf(false) }
                var pendingExport by remember { mutableStateOf<Profile?>(null) }
                var pendingDelete by remember { mutableStateOf<Profile?>(null) }
                var pendingConnection by remember { mutableStateOf<Profile?>(null) }
                var apiStatusMessage by remember { mutableStateOf("Vérification du serveur…") }
                var signedInEmail by remember { mutableStateOf<String?>(null) }
                var accountBusy by remember { mutableStateOf(false) }
                var accountMessage by remember { mutableStateOf("Connecte-toi pour accéder à ton compte NAWODY.") }

                fun toast(message: String) {
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(message)
                    }
                }
                fun persistProfiles() {
                    val snapshot = profiles.toList()
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { ProfileStore(this@MainActivity).save(snapshot) } }
                            .onFailure { toast("Enregistrement sécurisé impossible : ${it.message ?: "erreur"}") }
                    }
                }

                fun select(profile: Profile) {
                    selectedProfileId = profile.id
                    preferences.edit().putString("selected", profile.id).apply()
                }

                fun addProfiles(found: List<Profile>) {
                    if (!storageReady) {
                        toast("Stockage sécurisé indisponible : import bloqué.")
                        return
                    }
                    val recognized = found.filter { it.protocol != "Format non reconnu" }
                    val fresh = recognized.distinctBy { it.rawConfig }
                        .filter { new -> profiles.none { it.rawConfig == new.rawConfig } }
                    when {
                        recognized.isEmpty() -> toast("Format non reconnu : rien n'a été importé.")
                        fresh.isEmpty() -> toast("Déjà présent dans tes profils.")
                        else -> {
                            profiles.addAll(fresh)
                            persistProfiles()
                            select(fresh.first())
                            toast("${fresh.size} profil(s) ajouté(s).")
                        }
                    }
                }

                fun importText(text: String, source: String) {
                    if (LockedConfig.isLocked(text)) lockedText = text
                    else addProfiles(ConfigParser.parseAll(text, source))
                }

                fun replaceProfile(updated: Profile) {
                    val index = profiles.indexOfFirst { it.id == updated.id }
                    if (index >= 0) {
                        profiles[index] = updated
                        persistProfiles()
                        toast("Profil modifié.")
                    }
                }

                val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }

                LaunchedEffect(Unit) {
                    runCatching { withContext(Dispatchers.IO) { ProfileStore(this@MainActivity).load() } }
                        .onSuccess { saved ->
                            profiles.clear()
                            profiles.addAll(saved)
                            storageReady = true
                        }
                        .onFailure {
                            toast("Lecture du stockage sécurisé impossible. Données conservées, import bloqué.")
                        }
                }

                LaunchedEffect(selectedTab) {
                    if (selectedTab == "Compte") {
                        apiStatusMessage = "Vérification du serveur (jusqu'à 1 minute au réveil)…"
                        runCatching { withContext(Dispatchers.IO) { ApiStatusClient.check() } }
                            .onSuccess { apiStatusMessage = it.message }
                            .onFailure { apiStatusMessage = "Serveur de comptes injoignable." }
                    }
                }

                LaunchedEffect(Unit) {
                    runCatching { withContext(Dispatchers.IO) { AuthClient.restoreSession(this@MainActivity) } }
                        .onSuccess { user ->
                            signedInEmail = user?.email
                            if (user != null) accountMessage = "Session restaurée."
                        }
                        .onFailure { accountMessage = it.message ?: "Impossible de restaurer la session." }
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
                    if (!storageReady || profiles.isEmpty()) {
                        accountMessage = "Aucun profil à sauvegarder : la sauvegarde existante est conservée."
                        return
                    }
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
                    if (!storageReady) {
                        accountMessage = "Stockage sécurisé indisponible : restauration bloquée."
                        return
                    }
                    val secret = phrase.toCharArray()
                    scope.launch {
                        accountBusy = true
                        accountMessage = "Téléchargement et déchiffrement…"
                        val snapshot = profiles.toList()
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val restored = AuthClient.restoreProfiles(this@MainActivity, secret)
                                val merged = snapshot.filterNot { local -> restored.any { it.id == local.id } } + restored
                                ProfileStore(this@MainActivity).save(merged)
                                restored to merged
                            }
                        }.onSuccess { (restored, merged) ->
                            profiles.clear()
                            profiles.addAll(merged)
                            accountMessage = "${restored.size} profil(s) restauré(s), ${merged.size} au total après fusion."
                            toast(accountMessage)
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
                    if (uri != null) scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                            }
                        }.onSuccess { importText(it, "Fichier") }
                            .onFailure { toast("Lecture impossible : ${it.message ?: "erreur"}") }
                    }
                }

                fun write(uri: android.net.Uri, content: String) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                            ?: error("Impossible d'ouvrir le fichier.")
                    }.onSuccess { toast("Export terminé.") }
                        .onFailure { toast("Export impossible : ${it.message ?: "erreur"}") }
                }
                val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val profile = pendingExport
                    pendingExport = null
                    if (uri != null && profile != null) write(uri, profile.rawConfig)
                }
                val lockedExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
                    val content = lockedOutput
                    lockedOutput = null
                    if (uri != null && content != null) write(uri, content)
                }
                val exportAllLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                    if (uri != null) write(uri, profiles.joinToString("\n\n") { "# NAWODY | ${it.name} | ${it.protocol}\n${it.rawConfig}" })
                }

                fun startVpn(profile: Profile) {
                    startForegroundService(
                        Intent(this@MainActivity, NawodyVpnService::class.java)
                            .setAction(NawodyVpnService.ACTION_CONNECT)
                            .putExtra(NawodyVpnService.EXTRA_RAW_CONFIG, profile.rawConfig)
                            .putExtra(NawodyVpnService.EXTRA_PROTOCOL, profile.protocol)
                            .putExtra(NawodyVpnService.EXTRA_NAME, profile.name)
                    )
                }

                val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    val profile = pendingConnection
                    pendingConnection = null
                    if (result.resultCode == Activity.RESULT_OK && profile != null) startVpn(profile)
                    else toast("Autorisation VPN refusée.")
                }

                val selectedProfile = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()

                fun onPower() {
                    if (status.phase == TunnelPhase.ACTIVE || status.phase == TunnelPhase.CONNECTING) {
                        startService(
                            Intent(this@MainActivity, NawodyVpnService::class.java)
                                .setAction(NawodyVpnService.ACTION_DISCONNECT)
                        )
                        return
                    }
                    val profile = selectedProfile
                    if (profile == null) {
                        showAdd = true
                    } else if (profile.protocol !in SUPPORTED_PROTOCOLS) {
                        toast("${profile.protocol} n'est pas encore pris en charge.")
                    } else {
                        val prepare = VpnService.prepare(this@MainActivity)
                        if (prepare == null) startVpn(profile)
                        else {
                            pendingConnection = profile
                            vpnPermission.launch(prepare)
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbar) },
                    topBar = {
                        Text(
                            "NAWODY VPN",
                            Modifier.fillMaxWidth().background(NawodyTeal).statusBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            listOf(
                                "Accueil" to rememberVectorPainter(Icons.Outlined.Home),
                                "Journal" to painterResource(R.drawable.ic_history),
                                "Compte" to rememberVectorPainter(Icons.Outlined.Person)
                            ).forEach { (tab, icon) ->
                                NavigationBarItem(
                                    selected = selectedTab == tab,
                                    onClick = { selectedTab = tab },
                                    icon = { Icon(icon, null) },
                                    label = { Text(tab) }
                                )
                            }
                        }
                    }
                ) { inner ->
                    Box(Modifier.fillMaxSize().padding(inner)) {
                        when (selectedTab) {
                            "Compte" -> AccountScreen(
                                teal = NawodyTeal,
                                signedInEmail = signedInEmail,
                                busy = accountBusy,
                                message = accountMessage,
                                serverStatus = apiStatusMessage,
                                onAuthenticate = ::authenticateAccount,
                                onLogout = ::logoutAccount,
                                onBackup = ::backupAccountProfiles,
                                onRestore = ::restoreAccountProfiles
                            )
                            "Journal" -> JournalScreen(log)
                            else -> HomeScreen(
                                status = status,
                                profiles = profiles,
                                selected = selectedProfile,
                                isSupported = { it.protocol in SUPPORTED_PROTOCOLS },
                                onPower = ::onPower,
                                onSelect = ::select,
                                onAdd = { showAdd = true },
                                onExport = { pendingExport = it; exportLauncher.launch("nawody.conf") },
                                onExportAll = { exportAllLauncher.launch("nawody-profils.txt") },
                                onDelete = { pendingDelete = it },
                                onEdit = { pendingEdit = it },
                                onExportLocked = { pendingLock = it }
                            )
                        }
                    }
                }

                if (showAdd) AlertDialog(
                    onDismissRequest = { showAdd = false },
                    title = { Text("Ajouter un profil") },
                    text = {
                        Column {
                            TextButton(onClick = { showAdd = false; showSsh = true }, modifier = Modifier.fillMaxWidth()) { Text("Créer un profil SSH (SNI, payload)") }
                            TextButton(onClick = { showAdd = false; showPaste = true }, modifier = Modifier.fillMaxWidth()) { Text("Coller un lien ou une configuration") }
                            TextButton(onClick = { showAdd = false; picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Ouvrir un fichier") }
                            TextButton(onClick = {
                                showAdd = false
                                qrScanner.startScan()
                                    .addOnSuccessListener(this@MainActivity) { importText(it.rawValue.orEmpty(), "QR Code") }
                                    .addOnFailureListener(this@MainActivity) { toast("Scan impossible.") }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Scanner un QR Code") }
                            TextButton(onClick = { showAdd = false; showManual = true }, modifier = Modifier.fillMaxWidth()) { Text("Saisie manuelle") }
                        }
                    },
                    confirmButton = { TextButton(onClick = { showAdd = false }) { Text("Fermer") } }
                )
                if (showSsh) SshDialog(
                    onDismiss = { showSsh = false },
                    onSave = { uri ->
                        addProfiles(ConfigParser.parseAll(uri, "Formulaire SSH"))
                        showSsh = false
                    }
                )
                pendingEdit?.let { profile ->
                    val ssh = if (profile.protocol == "SSH") runCatching { SshSettings.parse(profile.rawConfig) }.getOrNull() else null
                    if (ssh != null) SshDialog(
                        onDismiss = { pendingEdit = null },
                        onSave = { uri ->
                            ConfigParser.parse(uri, profile.source)?.let { replaceProfile(it.copy(id = profile.id)) }
                            pendingEdit = null
                        },
                        initial = ssh,
                        initialName = profile.name
                    ) else EditRawDialog(profile, onDismiss = { pendingEdit = null }) { updated ->
                        val protocol = ConfigParser.parse(updated.rawConfig, updated.source)?.protocol
                        if (protocol == null || protocol == "Format non reconnu") toast("Format non reconnu : profil non modifié.")
                        else replaceProfile(updated.copy(protocol = protocol))
                        pendingEdit = null
                    }
                }
                pendingLock?.let { profile ->
                    PasswordDialog("Protéger le fichier", onDismiss = { pendingLock = null }) { password ->
                        pendingLock = null
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.Default) {
                                    LockedConfig.lock("# NAWODY | ${profile.name} | ${profile.protocol}\n${profile.rawConfig}", password)
                                }
                            }.onSuccess {
                                lockedOutput = it
                                lockedExportLauncher.launch("nawody.nwd")
                            }.onFailure { toast("Chiffrement impossible.") }
                        }
                    }
                }
                lockedText?.let { locked ->
                    PasswordDialog("Ouvrir le fichier protégé", onDismiss = { lockedText = null }) { password ->
                        lockedText = null
                        scope.launch {
                            runCatching { withContext(Dispatchers.Default) { LockedConfig.unlock(locked, password) } }
                                .onSuccess { addProfiles(ConfigParser.parseAll(it, "Fichier protégé")) }
                                .onFailure { toast("Mot de passe incorrect ou fichier abîmé.") }
                        }
                    }
                }
                pendingDelete?.let { profile ->
                    AlertDialog(
                        onDismissRequest = { pendingDelete = null },
                        title = { Text("Supprimer ce profil ?") },
                        text = { Text(profile.name) },
                        confirmButton = { TextButton(onClick = {
                            profiles.remove(profile)
                            persistProfiles()
                            pendingDelete = null
                        }) { Text("Supprimer") } },
                        dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Annuler") } }
                    )
                }
                if (showPaste) AlertDialog(
                    onDismissRequest = { showPaste = false },
                    title = { Text("Coller une configuration") },
                    text = { OutlinedTextField(value = pasted, onValueChange = { pasted = it }, label = { Text("Lien(s) ou configuration") }, minLines = 3, maxLines = 8) },
                    confirmButton = { TextButton(onClick = {
                        importText(pasted, "Collage")
                        pasted = ""
                        showPaste = false
                    }, enabled = pasted.isNotBlank()) { Text("Importer") } },
                    dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Annuler") } }
                )
                if (showManual) AlertDialog(
                    onDismissRequest = { showManual = false },
                    title = { Text("Saisie manuelle") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box {
                                OutlinedButton(onClick = { protocolMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(manualProtocol, Modifier.weight(1f))
                                    Icon(Icons.Outlined.ArrowDropDown, null)
                                }
                                DropdownMenu(expanded = protocolMenu, onDismissRequest = { protocolMenu = false }) {
                                    ConfigParser.selectableProtocols.forEach { protocol ->
                                        DropdownMenuItem(text = { Text(protocol) }, onClick = { manualProtocol = protocol; protocolMenu = false })
                                    }
                                }
                            }
                            OutlinedTextField(value = manualName, onValueChange = { manualName = it }, label = { Text("Nom du profil") }, singleLine = true)
                            OutlinedTextField(value = manualConfig, onValueChange = { manualConfig = it }, label = { Text("Configuration") }, minLines = 4, maxLines = 8)
                        }
                    },
                    confirmButton = { TextButton(onClick = {
                        ConfigParser.parse(manualConfig, "Saisie manuelle", manualProtocol)?.let { profile ->
                            addProfiles(listOf(if (manualName.isBlank()) profile else profile.copy(name = manualName.trim())))
                            manualConfig = ""
                            manualName = ""
                            showManual = false
                        }
                    }, enabled = manualConfig.isNotBlank()) { Text("Enregistrer") } },
                    dismissButton = { TextButton(onClick = { showManual = false }) { Text("Annuler") } }
                )
            }
        }
    }
}
