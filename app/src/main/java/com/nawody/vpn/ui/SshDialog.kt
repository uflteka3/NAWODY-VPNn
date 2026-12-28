package com.nawody.vpn.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nawody.vpn.data.SshSettings

/** Formulaire SSH : serveur, compte, puis SNI, proxy et payload facultatifs. */
@Composable
fun SshDialog(
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    initial: SshSettings? = null,
    initialName: String = ""
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var host by rememberSaveable { mutableStateOf(initial?.host.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((initial?.port ?: 22).toString()) }
    var user by rememberSaveable { mutableStateOf(initial?.user.orEmpty()) }
    var password by rememberSaveable { mutableStateOf(initial?.password.orEmpty()) }
    var tls by rememberSaveable { mutableStateOf(initial?.tls ?: false) }
    var sni by rememberSaveable { mutableStateOf(initial?.sni.orEmpty()) }
    var proxy by rememberSaveable {
        mutableStateOf(initial?.takeIf { it.proxyHost.isNotBlank() }?.let { "${it.proxyHost}:${it.proxyPort}" }.orEmpty())
    }
    var payload by rememberSaveable { mutableStateOf(initial?.payload.orEmpty()) }
    var udpgw by rememberSaveable { mutableStateOf(initial?.udpgwPort?.takeIf { it > 0 }?.toString().orEmpty()) }
    var dnsttDomain by rememberSaveable { mutableStateOf(initial?.dnsttDomain.orEmpty()) }
    var dnsttKey by rememberSaveable { mutableStateOf(initial?.dnsttKey.orEmpty()) }
    var resolver by rememberSaveable { mutableStateOf(initial?.dnsttResolver.orEmpty()) }
    var error by rememberSaveable { mutableStateOf("") }

    fun save() {
        runCatching {
            val (proxyHost, proxyPort) =
                if (proxy.isBlank()) "" to 0 else SshSettings.splitAddress(proxy, 80)
            val (_, serverPort) = SshSettings.splitAddress("serveur:${port.trim()}", 22)
            val udpgwPort = if (udpgw.isBlank()) 0 else SshSettings.splitAddress("udpgw:${udpgw.trim()}", 7300).second
            val uri = SshSettings(
                host.trim(), serverPort, user.trim(), password,
                tls, sni.trim(), proxyHost, proxyPort, payload.trim(), udpgwPort,
                dnsttDomain.trim(), dnsttKey.trim(), resolver.trim()
            ).toUri(name.trim().ifBlank { host.trim() })
            require(dnsttDomain.isBlank() || dnsttKey.isNotBlank()) { "Clé publique SlowDNS manquante." }
            SshSettings.parse(uri)
            onSave(uri)
        }.onFailure { error = it.message ?: "Profil invalide." }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Profil SSH") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, "Nom du profil")
                Field(host, { host = it }, "Serveur SSH")
                Field(port, { port = it }, "Port", KeyboardType.Number)
                Field(user, { user = it }, "Utilisateur")
                OutlinedTextField(
                    password, { password = it }, Modifier.fillMaxWidth(),
                    label = { Text("Mot de passe") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("TLS / SSL", Modifier.weight(1f))
                    Switch(checked = tls, onCheckedChange = {
                        tls = it
                        if (it && port == "22") port = "443"
                    })
                }
                if (tls) Field(sni, { sni = it }, "SNI (facultatif)")
                Field(proxy, { proxy = it }, "Proxy hôte:port (facultatif)")
                OutlinedTextField(
                    payload, { payload = it }, Modifier.fillMaxWidth(),
                    label = { Text("Payload (facultatif)") }, minLines = 3, maxLines = 6
                )
                Text(
                    "Balises : [host] [port] [host_port] [crlf] [split] [ua]",
                    style = MaterialTheme.typography.bodySmall
                )
                Field(udpgw, { udpgw = it }, "Port UDPGW, ex. 7300 (facultatif)", KeyboardType.Number)
                Text("SlowDNS (facultatif, ignore TLS, proxy et payload)", style = MaterialTheme.typography.titleSmall)
                Field(dnsttDomain, { dnsttDomain = it }, "Domaine NS, ex. t.mondomaine.com")
                if (dnsttDomain.isNotBlank()) {
                    Field(dnsttKey, { dnsttKey = it }, "Clé publique du serveur")
                    Field(resolver, { resolver = it }, "DNS (défaut 8.8.8.8)")
                }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = ::save, enabled = host.isNotBlank() && user.isNotBlank()) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    keyboard: KeyboardType = KeyboardType.Uri
) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard)
    )
}
