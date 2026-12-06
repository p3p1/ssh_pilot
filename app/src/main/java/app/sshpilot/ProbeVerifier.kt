package app.sshpilot

import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey

// Prova temporanea: ogni riga che non compila ci dice che quel membro non esiste.
class ProbeVerifier : HostKeyVerifier {
    override suspend fun verify(key: PublicKey): Boolean {
        val p1 = key.encoded
        val p2 = key.algorithm
        val p3 = key.fingerprint
        val p4 = key.toBlob()
        val p5 = key.blob
        val p6 = key.keyType
        val p7 = key.type
        val p8 = key.publicKeyBlob
        val p9 = key.toOpenSshString()
        val q: Int = key
        return true
    }
}
