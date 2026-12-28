package com.nawody.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.nawody.vpn.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nawody.vpn.data.Profile
import com.nawody.vpn.ui.theme.NawodyGreen
import com.nawody.vpn.ui.theme.NawodyMuted
import com.nawody.vpn.ui.theme.NawodyTeal
import com.nawody.vpn.vpn.TunnelPhase
import com.nawody.vpn.vpn.TunnelStatus

@Composable
fun HomeScreen(
    status: TunnelStatus,
    profiles: List<Profile>,
    selected: Profile?,
    isSupported: (Profile) -> Boolean,
    onPower: () -> Unit,
    onSelect: (Profile) -> Unit,
    onAdd: () -> Unit,
    onExport: (Profile) -> Unit,
    onExportAll: () -> Unit,
    onDelete: (Profile) -> Unit,
    onEdit: (Profile) -> Unit,
    onExportLocked: (Profile) -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { PowerPanel(status, selected, onPower) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Profils (${profiles.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (profiles.isNotEmpty()) {
                    IconButton(onClick = onExportAll) { Icon(painterResource(R.drawable.ic_download), "Exporter tout", tint = NawodyTeal) }
                }
                FilledTonalButton(onClick = onAdd) {
                    Icon(Icons.Outlined.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Ajouter")
                }
            }
        }
        if (profiles.isEmpty()) item {
            Text(
                "Aucun profil. Touche « Ajouter » pour coller un lien, ouvrir un fichier ou scanner un QR Code.",
                Modifier.fillMaxWidth().padding(24.dp),
                color = NawodyMuted,
                textAlign = TextAlign.Center
            )
        }
        items(profiles, key = { it.id }) { profile ->
            ProfileRow(profile, profile.id == selected?.id, isSupported(profile), onSelect, onExport, onDelete, onEdit, onExportLocked)
        }
    }
}

@Composable
private fun PowerPanel(status: TunnelStatus, selected: Profile?, onPower: () -> Unit) {
    val color = when (status.phase) {
        TunnelPhase.ACTIVE -> NawodyGreen
        TunnelPhase.ERROR -> MaterialTheme.colorScheme.error
        else -> NawodyTeal
    }
    val action = when (status.phase) {
        TunnelPhase.ACTIVE -> "Arrêter"
        TunnelPhase.CONNECTING -> "Annuler"
        TunnelPhase.STOPPING -> "Arrêt…"
        else -> "Démarrer"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(
            onClick = onPower,
            enabled = status.phase != TunnelPhase.STOPPING,
            modifier = Modifier.size(148.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_power), null, Modifier.size(46.dp))
                Text(action, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(status.message, color = color, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        val running = status.phase == TunnelPhase.ACTIVE || status.phase == TunnelPhase.CONNECTING
        val name = if (running) status.profileName else selected?.name
        Text(name ?: "Aucun profil sélectionné", color = NawodyMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProfileRow(
    profile: Profile,
    selected: Boolean,
    supported: Boolean,
    onSelect: (Profile) -> Unit,
    onExport: (Profile) -> Unit,
    onDelete: (Profile) -> Unit,
    onEdit: (Profile) -> Unit,
    onExportLocked: (Profile) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onSelect(profile) },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = if (selected) BorderStroke(2.dp, NawodyTeal) else null
    ) {
        Row(Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = { onSelect(profile) })
            Column(Modifier.weight(1f)) {
                Text(profile.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (supported) profile.protocol else "${profile.protocol} • pas encore pris en charge",
                    color = NawodyMuted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Modifier") }, onClick = { menu = false; onEdit(profile) })
                    DropdownMenuItem(text = { Text("Exporter avec mot de passe") }, onClick = { menu = false; onExportLocked(profile) })
                    DropdownMenuItem(text = { Text("Exporter") }, onClick = { menu = false; onExport(profile) })
                    DropdownMenuItem(text = { Text("Supprimer") }, onClick = { menu = false; onDelete(profile) })
                }
            }
        }
    }
}
