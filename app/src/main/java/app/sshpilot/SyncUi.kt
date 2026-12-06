package app.sshpilot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier

@Composable
fun SyncDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val keys = vm.syncPublic
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sincronizzazione cifrata") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (keys == null) {
                    Text("Server: ${SyncEngine.HOST}. Servono due chiavi dedicate (SSH per il server git, age per cifrare); restano nel Keystore e non chiedono l'impronta, cosi' la sync potra' girare in background.")
                } else {
                    Text("1) Chiave SSH, da aggiungere a sync_device_keys in Ansible:", style = MaterialTheme.typography.labelLarge)
                    Text(keys.first, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(keys.first)) }) { Text("Copia chiave SSH") }
                    Text("2) Destinatario age, da aggiungere a recipients.txt:", style = MaterialTheme.typography.labelLarge)
                    Text(keys.second, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(keys.second)) }) { Text("Copia chiave age") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !vm.syncBusy, onClick = { vm.syncNow() }) { Text("Sincronizza ora") }
                    }
                }
                if (vm.syncStatus.isNotEmpty()) Text(vm.syncStatus, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            if (keys == null) TextButton(onClick = { vm.generateSyncKeys() }) { Text("Crea chiavi") }
            else TextButton(onClick = onDismiss) { Text("Chiudi") }
        },
        dismissButton = { if (keys == null) TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
