package app.sshpilot

import androidx.activity.compose.BackHandler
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
    var showHostKey by remember { mutableStateOf(false) }

    Column(modifier.padding(12.dp)) {
        Text("SSH Pilot", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { showAdd = true }) { Text("Nuovo host") }
            OutlinedButton(onClick = { showHostKey = true }) { Text("Host key") }
            OutlinedButton(onClick = { showIdentity = true }) { Text("Chiave") }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.hosts, key = { it.id }) { h ->
                val open = vm.sessions.containsKey(h.id)
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(h.name, style = MaterialTheme.typography.titleMedium)
                    Text("${h.user}@${h.address}:${h.port}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.connect(h, unlock) }) { Text(if (open) "Apri" else "Connetti") }
                        if (open) OutlinedButton(onClick = { vm.disconnect(h) }) { Text("Chiudi") }
                        TextButton(onClick = { vm.deleteHost(h) }) { Text("Elimina") }
                    }
                }
                HorizontalDivider()
            }
        }
    }

    if (showAdd) AddHostDialog(onDismiss = { showAdd = false }) { vm.addHost(it); showAdd = false }
    if (showHostKey) HostKeyDialog(onDismiss = { showHostKey = false }) { vm.addHostKey(it); showHostKey = false }
    if (showIdentity) IdentityDialog(vm, unlock) { showIdentity = false }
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuovo host") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true)
                OutlinedTextField(address, { address = it }, label = { Text("Indirizzo") }, singleLine = true)
                OutlinedTextField(port, { port = it }, label = { Text("Porta") }, singleLine = true)
                OutlinedTextField(user, { user = it }, label = { Text("Utente") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && address.isNotBlank(),
                onClick = { onSave(Host(name = name.trim(), address = address.trim(), port = port.toIntOrNull() ?: 22, user = user.trim())) }
            ) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun HostKeyDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var line by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Host key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Incolla la riga di known_hosts, ottenuta dal portatile con:\nssh-keyscan -t ed25519 <indirizzo>")
                OutlinedTextField(line, { line = it }, label = { Text("<indirizzo> ssh-ed25519 AAAA...") })
            }
        },
        confirmButton = { TextButton(enabled = line.isNotBlank(), onClick = { onSave(line) }) { Text("Aggiungi") } },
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
