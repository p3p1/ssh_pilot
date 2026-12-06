package app.sshpilot

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.KnownHostsVerifier
import org.connectbot.sshlib.SshClient
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import java.io.File
import java.security.KeyPair

/**
 * Una sessione SSH con il suo terminale.
 * Tutto il codice che tocca le API di sshlib (ConnectBot) sta qui, cosi' e' facile correggerlo.
 */
class SshConnection(
    private val host: Host,
    private val keyPair: KeyPair,
    private val knownHosts: File,
    private val scope: CoroutineScope,
) {
    private var sender: (suspend (ByteArray) -> Unit)? = null
    private var closer: (suspend () -> Unit)? = null
    private var reader: Job? = null

    /** Terminale: lo scrive la rete (stdout) e legge dalla tastiera (onKeyboardInput). */
    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        onKeyboardInput = { data -> send(data) }
    )

    fun send(data: ByteArray) {
        val s = sender ?: return
        scope.launch(Dispatchers.IO) { s(data) }
    }

    suspend fun connect() = withContext(Dispatchers.IO) {
        val verifier = KnownHostsVerifier(knownHosts, host.address)
        val client = SshClient(host.address, port = host.port, hostKeyVerifier = verifier)
        check(client.connect() is ConnectResult.Success) {
            "connessione fallita (rete, porta o host key non presente in known_hosts)"
        }
        // TODO(API): nome esatto del metodo di autenticazione a chiave in sshlib 0.5.0
        check(client.authenticatePublicKey(host.user, keyPair) is AuthResult.Success) {
            "autenticazione rifiutata (la chiave dell'app e' in authorized_keys?)"
        }
        val session = checkNotNull(client.openSession()) { "sessione non aperta" }
        check(session.requestPty()) { "PTY rifiutata dal server" }
        check(session.requestShell()) { "shell rifiutata dal server" }

        sender = { bytes -> session.write(bytes) }
        closer = {
            session.close()
            client.disconnect()
        }
        reader = scope.launch(Dispatchers.IO) {
            for (chunk in session.stdout) emulator.writeInput(chunk, 0, chunk.size)
        }
    }

    suspend fun close() {
        reader?.cancel()
        runCatching { closer?.invoke() }
        emulator.close()
    }
}
