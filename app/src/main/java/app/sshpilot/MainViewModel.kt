package app.sshpilot

import android.app.Application
import android.security.keystore.UserNotAuthenticatedException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Stato dell'app. Le sessioni vivono qui, quindi sopravvivono a rotazione e apertura/chiusura del Fold. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val dir: File = app.filesDir
    private val hostsFile = File(dir, "hosts.json")
    private val knownHostsFile = File(dir, "known_hosts")
    private val identity = IdentityStore(dir)

    val hosts = mutableStateListOf<Host>()
    val sessions = mutableStateMapOf<String, SshConnection>()
    var activeId by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var publicLine by mutableStateOf<String?>(null)

    init {
        hosts.addAll(Host.loadAll(hostsFile))
        if (identity.exists()) publicLine = identity.publicLine("ssh-pilot-fold")
    }

    /** Esegue block; se la finestra di autenticazione e' scaduta chiede l'impronta e riprova. */
    private suspend fun <T> secure(unlock: suspend () -> Unit, block: () -> T): T =
        try {
            block()
        } catch (e: UserNotAuthenticatedException) {
            unlock()
            block()
        }

    fun addHost(h: Host) {
        hosts.add(h)
        Host.saveAll(hostsFile, hosts)
    }

    fun deleteHost(h: Host) {
        disconnect(h)
        hosts.remove(h)
        Host.saveAll(hostsFile, hosts)
    }

    /** Aggiunge una riga known_hosts (output di `ssh-keyscan -t ed25519 <ip>`). */
    fun addHostKey(line: String) {
        if (line.isBlank()) return
        if (!knownHostsFile.exists()) knownHostsFile.createNewFile()
        knownHostsFile.appendText(line.trim() + "\n")
        message = "Host key aggiunta"
    }

    fun generateIdentity(unlock: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.Main) { secure(unlock) { identity.generate("ssh-pilot-fold") } }
                publicLine = identity.publicLine("ssh-pilot-fold")
            } catch (e: Throwable) {
                message = "Chiave non creata: ${e.message}"
            }
        }
    }

    fun connect(h: Host, unlock: suspend () -> Unit) {
        sessions[h.id]?.let { activeId = h.id; return }
        viewModelScope.launch {
            try {
                val pem = withContext(Dispatchers.Main) { secure(unlock) { identity.privateKeyPem() } }
                if (!knownHostsFile.exists()) knownHostsFile.createNewFile()
                val conn = SshConnection(h, pem, knownHostsFile, viewModelScope)
                conn.connect()
                sessions[h.id] = conn
                activeId = h.id
            } catch (e: Throwable) {
                message = "${h.name}: ${e.message}"
            }
        }
    }

    fun disconnect(h: Host) {
        val c = sessions.remove(h.id) ?: return
        if (activeId == h.id) activeId = null
        viewModelScope.launch { c.close() }
    }
}
