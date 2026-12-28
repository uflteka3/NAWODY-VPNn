package com.nawody.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nawody.vpn.engines.xray.XrayLog
import com.nawody.vpn.ui.theme.NawodyMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun JournalScreen(events: List<String>) {
    val context = LocalContext.current
    var engine by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        while (true) {
            engine = withContext(Dispatchers.IO) { XrayLog.tail(context) }
            delay(1500)
        }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Button(onClick = {
                val text = (events + "--- Moteur Xray ---" + engine).joinToString("\n")
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Journal NAWODY", text))
            }) { Text("Copier le journal") }
        }
        item { Text("Le journal peut contenir l'adresse de ton serveur.", color = NawodyMuted) }
        item { Text("Application", fontWeight = FontWeight.Bold) }
        if (events.isEmpty()) item { Text("Aucun événement pour le moment.") }
        items(events.asReversed()) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        item { Text("Moteur Xray (le plus récent en haut)", fontWeight = FontWeight.Bold) }
        items(engine.asReversed()) { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
