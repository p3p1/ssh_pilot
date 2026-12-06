package app.sshpilot

import kage.crypto.x25519.X25519
import kage.crypto.x25519.X25519Identity
import kage.crypto.x25519.X25519Recipient
import java.io.File
import java.security.SecureRandom

/**
 * Chiavi dedicate alla sincronizzazione (separate da quella del terminale, che chiede l'impronta):
 *  - una chiave SSH Ed25519 per git@server (limitata a git-shell lato server),
 *  - una chiave age X25519 per cifrare/decifrare i file.
 * Entrambe sono protette dal Keystore senza richiesta di impronta, cosi' la sync puo' girare in background.
 */
class SyncKeys(private val dir: File) {
    val ssh = IdentityStore(dir, "sync_ed25519", auth = false)
    private val ageFile get() = File(dir, "sync_age.enc")
    private val agePubFile get() = File(dir, "sync_age.pub")

    fun exists() = ssh.exists() && ageFile.exists() && agePubFile.exists()

    fun generate(label: String = "ssh-pilot-fold-sync") {
        if (!ssh.exists()) ssh.generate(label)
        if (!ageFile.exists() || !agePubFile.exists()) {
            val sk = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val pk = X25519.scalarMultBase(sk)
            val id = X25519Identity(sk, pk)
            val rec = X25519Recipient(pk)
            // Prova di coerenza: cio' che cifro per il destinatario lo devo poter decifrare con l'identita'.
            val probe = "ssh-pilot".toByteArray()
            check(String(AgeCodec.decrypt(id, AgeCodec.encrypt(listOf(rec), probe))) == "ssh-pilot") {
                "generazione chiave age incoerente"
            }
            ageFile.writeBytes(SecureStore.encrypt(id.encodeToString().toByteArray(), auth = false))
            agePubFile.writeText(rec.encodeToString())
        }
    }

    fun sshPublicLine(label: String = "ssh-pilot-fold-sync") = ssh.publicLine(label)
    fun agePublic(): String = agePubFile.readText().trim()
    fun sshPrivatePem(): String = ssh.privateKeyPem()
    fun ageIdentity(): X25519Identity =
        X25519Identity.decode(String(SecureStore.decrypt(ageFile.readBytes(), auth = false)).trim())
}
