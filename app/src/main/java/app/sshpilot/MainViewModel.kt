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
    private val trustFile = File(dir, "known_hosts_tofu")
    private val identity = IdentityStore(dir)

    val syncKeys = SyncKeys(dir)
    var syncPublic by mutableStateOf<Pair<String, String>?>(null)   // (riga SSH, destinatario age)
    var syncBusy by mutableStateOf(false)
    var syncStatus by mutableStateOf("")

    val hosts = mutableStateListOf<Host>()
    val sessions = mutableStateMapOf<String, SshConnection>()
    var activeId by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var pendingTrust by mutableStateOf<TrustRequest?>(null)
    var publicLine by mutableStateOf<String?>(null)

    init {
        hosts.addAll(Host.loadAll(hostsFile))
        if (identity.exists()) publicLine = identity.publicLine("ssh-pilot-fold")
        if (syncKeys.exists()) syncPublic = syncKeys.sshPublicLine() to syncKeys.agePublic()
    }

    fun generateSyncKeys() {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { syncKeys.generate() }
                syncPublic = syncKeys.sshPublicLine() to syncKeys.agePublic()
            } catch (e: Throwable) {
                syncStatus = "Chiavi di sync non create: ${e.message}"
            }
        }
    }

    /** Sincronizza ora. Se l'host del server non e' ancora noto chiede conferma (TOFU), poi ricorda l'impronta. */
    fun syncNow() {
        if (syncBusy || !syncKeys.exists()) return
        syncBusy = true
        syncStatus = "Sincronizzazione in corso..."
        viewModelScope.launch {
            try {
                val engine = SyncEngine(dir, syncKeys)
                val res = withContext(Dispatchers.IO) {
                    engine.run { hostId ->
                        TofuVerifier(trustFile, hostId) { req ->
                            pendingTrust = req
                            try { req.answer.await() } finally { pendingTrust = null }
                        }
                    }
                }
                syncStatus = res.summary()
                autoImport(engine)
            } catch (e: Throwable) {
                syncStatus = "Sync fallita: ${e.message ?: e}"
            } finally {
                syncBusy = false
            }
        }
    }

    /** Se tra i file sincronizzati c'e' ssh/homelab.conf, lo importa (aggiunge host nuovi e aggiorna i gruppi). */
    private fun autoImport(engine: SyncEngine) {
        val f = File(engine.plainDir, "ssh/homelab.conf")
        if (f.exists()) importConfig(f.readText(), silentIfNoChange = true)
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

    val collapsed = mutableStateMapOf<String, Boolean>()

    fun setGroup(h: Host, group: String) {
        val i = hosts.indexOfFirst { it.id == h.id }
        if (i < 0) return
        hosts[i] = h.copy(group = group.trim())
        Host.saveAll(hostsFile, hosts)
    }

    /** Importa da un ssh config: gli host gia' presenti (stesso indirizzo, porta e utente) aggiornano solo il gruppo. */
    fun importConfig(text: String, silentIfNoChange: Boolean = false) {
        val found = SshConfigImport.parse(text)
        var added = 0
        var updated = 0
        for (f in found) {
            val i = hosts.indexOfFirst { it.address == f.address && it.port == f.port && it.user == f.user }
            if (i >= 0) {
                if (f.group.isNotEmpty() && hosts[i].group != f.group) {
                    hosts[i] = hosts[i].copy(group = f.group); updated++
                }
            } else {
                hosts.add(Host(name = f.name, address = f.address, port = f.port, user = f.user, group = f.group)); added++
            }
        }
        Host.saveAll(hostsFile, hosts)
        if (silentIfNoChange && added == 0 && updated == 0) return
        message = if (found.isEmpty()) "Nessun host trovato nel file"
        else "Importati $added nuovi, $updated aggiornati (${found.size} host nel file)"
    }

    fun deleteHost(h: Host) {
        disconnect(h)
        TofuVerifier.forget(trustFile, "${h.address}:${h.port}")
        hosts.remove(h)
        Host.saveAll(hostsFile, hosts)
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
        message = null
        viewModelScope.launch {
            try {
                val pem = withContext(Dispatchers.Main) { secure(unlock) { identity.privateKeyPem() } }
                val verifier = TofuVerifier(trustFile, "${h.address}:${h.port}") { req ->
                    pendingTrust = req
                    try { req.answer.await() } finally { pendingTrust = null }
                }
                val conn = SshConnection(h, pem, verifier, viewModelScope)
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
