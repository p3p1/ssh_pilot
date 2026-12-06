package app.sshpilot

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import java.io.File
import java.security.MessageDigest

/** Richiesta di fiducia mostrata all'utente al primo collegamento a un host. */
class TrustRequest(
    val host: String,
    val fingerprint: String,
    val answer: CompletableDeferred<Boolean> = CompletableDeferred(),
)

/**
 * Trust-on-first-use: la prima volta chiede conferma e ricorda l'impronta della chiave dell'host;
 * dopo, accetta solo la stessa chiave (se cambia, rifiuta).
 */
class TofuVerifier(
    private val store: File,
    private val hostId: String,
    private val ask: suspend (TrustRequest) -> Boolean,
) : HostKeyVerifier {

    override suspend fun verify(key: PublicKey): Boolean {
        val blob: ByteArray = key.encoded
        val fp = "SHA256:" + Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(blob),
            Base64.NO_WRAP or Base64.NO_PADDING
        )
        val known = readAll(store)[hostId]
        if (known != null) return known == fp
        val ok = ask(TrustRequest(hostId, fp))
        if (ok) store.appendText("$hostId $fp\n")
        return ok
    }

    companion object {
        private fun readAll(store: File): Map<String, String> =
            if (!store.exists()) emptyMap()
            else store.readLines().mapNotNull { l ->
                val i = l.lastIndexOf(' ')
                if (i <= 0) null else l.substring(0, i) to l.substring(i + 1)
            }.toMap()

        /** Dimentica la chiave di un host (per quando cambia legittimamente). */
        fun forget(store: File, hostId: String) {
            if (!store.exists()) return
            store.writeText(store.readLines().filterNot { it.startsWith("$hostId ") }.joinToString("\n", postfix = "\n"))
        }
    }
}
