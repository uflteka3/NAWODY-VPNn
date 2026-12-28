package com.nawody.vpn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun AccountScreen(
    teal: Color,
    signedInEmail: String?,
    busy: Boolean,
    message: String,
    serverStatus: String,
    onAuthenticate: (String, String, Boolean) -> Unit,
    onLogout: () -> Unit,
    onBackup: (String) -> Unit,
    onRestore: (String) -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var createAccount by remember { mutableStateOf(false) }
    var recoveryPhrase by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Compte NAWODY", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (signedInEmail != null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Connecté", color = teal, fontWeight = FontWeight.Bold)
                    Text(signedInEmail, style = MaterialTheme.typography.titleMedium)
                    Text("Ton compte est prêt. La sauvegarde est chiffrée sur ton téléphone avant son envoi.", color = Color.DarkGray)
                    OutlinedTextField(value = recoveryPhrase, onValueChange = { recoveryPhrase = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Phrase de récupération (16 caractères minimum)") }, enabled = !busy, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text("Garde cette phrase secrète hors de ton téléphone. Elle est nécessaire pour restaurer tes profils sur un autre appareil.", color = Color.DarkGray)
                    Button(onClick = { onBackup(recoveryPhrase); recoveryPhrase = "" }, enabled = !busy && recoveryPhrase.length >= 16, modifier = Modifier.fillMaxWidth()) { Text("SAUVEGARDER LES PROFILS") }
                    OutlinedButton(onClick = { onRestore(recoveryPhrase); recoveryPhrase = "" }, enabled = !busy && recoveryPhrase.length >= 16, modifier = Modifier.fillMaxWidth()) { Text("RESTAURER LES PROFILS") }
                    OutlinedButton(onClick = onLogout, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Se déconnecter")
                    }
                }
            }
        } else {
            Text(if (createAccount) "Créer ton compte" else "Connecte-toi à ton compte")
            OutlinedTextField(
                value = email, onValueChange = { email = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("Adresse e-mail") },
                singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("Mot de passe") },
                singleLine = true, enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )
            if (createAccount) Text("10 caractères minimum. Choisis un mot de passe unique.", color = Color.Gray)
            Button(
                onClick = { onAuthenticate(email.trim(), password, createAccount) },
                enabled = !busy && email.isNotBlank() && password.length >= (if (createAccount) 10 else 1),
                modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = teal)
            ) { Text(if (busy) "Patiente…" else if (createAccount) "CRÉER LE COMPTE" else "SE CONNECTER") }
            OutlinedButton(
                onClick = { createAccount = !createAccount },
                enabled = !busy, modifier = Modifier.fillMaxWidth()
            ) { Text(if (createAccount) "J'ai déjà un compte" else "Créer un compte") }
        }
        if (message.isNotBlank()) Text(message, color = Color.DarkGray)
        Spacer(Modifier.height(4.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Protection des sauvegardes", fontWeight = FontWeight.Bold)
                Text("La phrase de récupération n’est jamais envoyée au serveur. Sans elle, les sauvegardes ne peuvent pas être déchiffrées. Conserve-la dans un endroit sûr.", color = Color.DarkGray)
            }
        }
        Text(serverStatus, color = Color.Gray)
    }
}
