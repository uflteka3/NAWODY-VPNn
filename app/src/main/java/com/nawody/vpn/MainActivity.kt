package com.nawody.vpn

import android.app.Activity
import android.net.VpnService
import android.os.Bundle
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
import com.nawody.vpn.ui.theme.NawodyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NawodyTheme {
                val profiles = remember { mutableStateListOf<Profile>() }
                var notice by remember { mutableStateOf("Importe un profil pour commencer.") }
                var showPaste by remember { mutableStateOf(false) }
                var pasted by remember { mutableStateOf("") }
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.onSuccess { content ->
                        val p = content?.let { ConfigParser.parse(it, "Fichier") }
                        if (p != null) { profiles.add(p); notice = "${p.protocol} importé. Moteur VPN non intégré." }
                        else notice = "Fichier vide ou illisible."
                    }.onFailure { notice = "Lecture impossible : ${it.message ?: "erreur"}" }
                }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    notice = if (result.resultCode == Activity.RESULT_OK) "Autorisation Android accordée ; aucun moteur n'est encore intégré." else "Autorisation VPN refusée."
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("NAWODY", style = MaterialTheme.typography.headlineLarge)
                        Text("VPN • CLIENT UNIVERSEL", style = MaterialTheme.typography.labelMedium)
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("ÉTAT", style = MaterialTheme.typography.labelMedium)
                                Text("Prêt à configurer", style = MaterialTheme.typography.titleLarge)
                                Text("Aucun tunnel actif")
                                Button(onClick = {
                                    val intent = VpnService.prepare(this@MainActivity)
                                    if (intent == null) notice = "Permission déjà accordée ; moteur VPN à intégrer."
                                    else permission.launch(intent)
                                }, modifier = Modifier.fillMaxWidth()) { Text("Autorisation VPN Android") }
                            }
                        }
                        Text("IMPORTER UN PROFIL", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Fichier") }
                            OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.weight(1f)) { Text("Coller un lien") }
                        }
                        Text(notice, style = MaterialTheme.typography.bodySmall)
                        Text("PROFILS (${profiles.size})", style = MaterialTheme.typography.titleMedium)
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(profiles, key = { it.id }) { p ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                        Text(p.name, style = MaterialTheme.typography.titleSmall)
                                        Text(p.protocol, style = MaterialTheme.typography.bodySmall)
                                        Text("Importé • connexion non disponible", style = MaterialTheme.typography.labelSmall)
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
                        val p = ConfigParser.parse(pasted, "Collage")
                        if (p != null) { profiles.add(p); notice = "${p.protocol} importé. Moteur VPN non intégré." } else notice = "Configuration vide."
                        pasted = ""; showPaste = false
                    }) { Text("Importer") } },
                    dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Annuler") } }
                )
            }
        }
    }
}
