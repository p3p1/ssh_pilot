package app.sshpilot

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import org.connectbot.terminal.Terminal

@Composable
fun SshPilotApp(vm: MainViewModel, widthClass: WindowWidthSizeClass, unlock: suspend () -> Unit) {
    // Telefono chiuso = Compact: una colonna. Fold aperto = Medium/Expanded: elenco e terminale affiancati.
    val wide = widthClass != WindowWidthSizeClass.Compact
    val active = vm.activeId?.let { vm.sessions[it] }

    BackHandler(enabled = !wide && vm.activeId != null) { vm.activeId = null }

    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        vm.pendingTrust?.let { req ->
            AlertDialog(
                onDismissRequest = { req.answer.complete(false) },
                title = { Text("Nuovo host") },
                text = {
                    Text("Primo collegamento a ${req.host}.\n\nImpronta della chiave:\n${req.fingerprint}\n\nConfrontala con quella del server (ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub) se vuoi essere sicuro.")
                },
                confirmButton = { TextButton(onClick = { req.answer.complete(true) }) { Text("Fidati") } },
                dismissButton = { TextButton(onClick = { req.answer.complete(false) }) { Text("Rifiuta") } },
            )
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                vm.message?.let {
                    Text(
                        it, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().padding(8.dp)
                    )
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        HostPane(vm, unlock, Modifier.width(360.dp).fillMaxHeight())
                        VerticalDivider()
                        TerminalPane(active, Modifier.weight(1f).fillMaxHeight())
                    }
                } else if (active != null) {
                    TerminalPane(active, Modifier.fillMaxSize())
                } else {
                    HostPane(vm, unlock, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun HostPane(vm: MainViewModel, unlock: suspend () -> Unit, modifier: Modifier) {
    var showAdd by remember { mutableStateOf(false) }
    var showIdentity by remember { mutableStateOf(false) }
    var showSync by remember { mutableStateOf(false) }
    var groupFor by remember { mutableStateOf<Host?>(null) }
    var query by remember { mutableStateOf("") }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text != null) vm.importConfig(text) else vm.message = "File non leggibile"
        }
    }

    val q = query.trim()
    val filtered = vm.hosts.filter {
        q.isEmpty() || it.name.contains(q, true) || it.address.contains(q, true) || it.group.contains(q, true)
    }
    // Ordine dei gruppi = ordine di comparsa nell'elenco; "senza gruppo" in fondo.
    val groups = filtered.groupBy { it.group }.entries.sortedBy { it.key.isEmpty() }

    Column(modifier.padding(12.dp)) {
        Text("SSH Pilot", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showAdd = true }) { Text("Nuovo host") }
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Importa") }
            OutlinedButton(onClick = { showSync = true }) { Text("Sync") }
            OutlinedButton(onClick = { showIdentity = true }) { Text("Chiave") }
        }
        OutlinedTextField(
            query, { query = it }, label = { Text("Cerca") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            groups.forEach { (g, list) ->
                val key = g.ifEmpty { "Senza gruppo" }
                val isCollapsed = q.isEmpty() && vm.collapsed[g] == true
                item(key = "group:$g") {
                    Text(
                        "${if (isCollapsed) "▸" else "▾"} $key (${list.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth()
                            .clickable { vm.collapsed[g] = !isCollapsed }
                            .padding(vertical = 10.dp),
                    )
                }
                if (!isCollapsed) {
                    items(list, key = { it.id }) { h ->
                        val open = vm.sessions.containsKey(h.id)
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(h.name, style = MaterialTheme.typography.titleMedium)
                            Text("${h.user}@${h.address}:${h.port}", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.connect(h, unlock) }) { Text(if (open) "Apri" else "Connetti") }
                                if (open) OutlinedButton(onClick = { vm.disconnect(h) }) { Text("Chiudi") }
                                TextButton(onClick = { groupFor = h }) { Text("Gruppo") }
                                TextButton(onClick = { vm.deleteHost(h) }) { Text("Elimina") }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (showAdd) AddHostDialog(onDismiss = { showAdd = false }) { vm.addHost(it); showAdd = false }
    if (showIdentity) IdentityDialog(vm, unlock) { showIdentity = false }
    if (showSync) SyncDialog(vm) { showSync = false }
    groupFor?.let { h ->
        GroupDialog(h, vm.hosts.map { it.group }.filter { it.isNotEmpty() }.distinct(),
            onDismiss = { groupFor = null }) { vm.setGroup(h, it); groupFor = null }
    }
}

@Composable
private fun GroupDialog(h: Host, existing: List<String>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var group by remember { mutableStateOf(h.group) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gruppo di ${h.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(group, { group = it }, label = { Text("Gruppo (vuoto = nessuno)") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    existing.forEach { g -> TextButton(onClick = { group = g }) { Text(g) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(group) }) { Text("Salva") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun TerminalPane(conn: SshConnection?, modifier: Modifier) {
    if (conn == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text("Scegli un host e connettiti") }
        return
    }
    Column(modifier) {
        Terminal(
            terminalEmulator = conn.emulator,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            keyboardEnabled = true,
        )
        KeyBar(conn)
    }
}

/** Tasti che sulla tastiera di Android mancano o sono scomodi. */
@Composable
private fun KeyBar(conn: SshConnection) {
    val keys = listOf(
        "Esc" to "\u001b", "Tab" to "\t", "Ctrl+C" to "\u0003", "Ctrl+D" to "\u0004",
        "Ctrl+Z" to "\u001a", "↑" to "\u001b[A", "↓" to "\u001b[B", "→" to "\u001b[C", "←" to "\u001b[D",
        "|" to "|", "~" to "~", "/" to "/", "-" to "-",
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        keys.forEach { (label, seq) ->
            TextButton(onClick = { conn.send(seq.toByteArray()) }) { Text(label) }
        }
    }
}

@Composable
private fun AddHostDialog(onDismiss: () -> Unit, onSave: (Host) -> Unit) {
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var user by remember { mutableStateOf("root") }
    var group by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuovo host") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true)
                OutlinedTextField(address, { address = it }, label = { Text("Indirizzo") }, singleLine = true)
                OutlinedTextField(port, { port = it }, label = { Text("Porta") }, singleLine = true)
                OutlinedTextField(user, { user = it }, label = { Text("Utente") }, singleLine = true)
                OutlinedTextField(group, { group = it }, label = { Text("Gruppo (facoltativo)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && address.isNotBlank(),
                onClick = { onSave(Host(name = name.trim(), address = address.trim(), port = port.toIntOrNull() ?: 22, user = user.trim(), group = group.trim())) }
            ) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun IdentityDialog(vm: MainViewModel, unlock: suspend () -> Unit, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val line = vm.publicLine
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chiave SSH dell'app") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (line == null) {
                    Text("Nessuna chiave. Creane una: la parte privata resta nel Keystore, protetta dall'impronta.")
                } else {
                    Text("Chiave pubblica da mettere in authorized_keys:")
                    Text(line, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (line == null) TextButton(onClick = { vm.generateIdentity(unlock) }) { Text("Crea chiave") }
            else TextButton(onClick = { clipboard.setText(AnnotatedString(line)) }) { Text("Copia") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Chiudi") } },
    )
}
