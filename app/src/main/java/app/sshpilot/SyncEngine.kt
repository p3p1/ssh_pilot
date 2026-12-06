package app.sshpilot

import org.connectbot.sshlib.HostKeyVerifier
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.SshTransport
import java.io.File
import java.security.MessageDigest

data class SyncResult(
    val fromServer: Int,       // file nuovi/aggiornati arrivati dal server
    val toServer: Int,         // file cifrati e inviati
    val conflicts: Int,        // copie .conflitto create
    val unreadable: Int,       // file non cifrati per questa chiave age
    val notes: List<String>,
) {
    fun summary(): String {
        val parts = mutableListOf("ricevuti $fromServer", "inviati $toServer")
        if (conflicts > 0) parts += "$conflicts conflitti"
        if (unreadable > 0) parts += "$unreadable non leggibili"
        return "Sync ok: " + parts.joinToString(", ") + notes.joinToString("") { "\n$it" }
    }
}

/**
 * Stessa logica di sync.sh del laptop: repo git di file .age -> cartella in chiaro e viceversa,
 * con hash per file (stato) per capire chi ha cambiato cosa. Le cancellazioni non si propagano,
 * e in caso di conflitto vince il locale (la copia remota resta come "<file>.conflitto-<data>").
 */
class SyncEngine(private val dir: File, private val keys: SyncKeys) {
    companion object {
        const val HOST = "192.168.10.11"
        const val URL = "ssh://git@$HOST/srv/sync.git"
    }

    val plainDir = File(dir, "sync/plain")
    private val repoDir = File(dir, "sync/repo")
    private val stateDir = File(dir, "sync/state")

    private fun sha(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun stateFile(rel: String) = File(stateDir, sha(rel.toByteArray()))

    fun run(verifierFor: (String) -> HostKeyVerifier): SyncResult {
        System.setProperty("user.home", dir.absolutePath)
        plainDir.mkdirs(); stateDir.mkdirs()
        val factory = SshlibSessionFactory(keys.sshPrivatePem(), verifierFor)
        val notes = mutableListOf<String>()

        val git = openOrClone(factory)
        git.use {
            git.pull().setRebase(true)
                .setTransportConfigCallback { t -> (t as? SshTransport)?.setSshSessionFactory(factory) }
                .call().also { if (!it.isSuccessful) notes += "pull non riuscito: ${it}" }

            val identity = keys.ageIdentity()
            val own = keys.agePublic()
            val recText = File(repoDir, "recipients.txt").takeIf { it.exists() }?.readText().orEmpty()
            if (!recText.lineSequence().any { it.trim() == own }) {
                notes += "La chiave age di questo dispositivo non e' in recipients.txt: i file nuovi del laptop non sono leggibili qui."
            }
            // Cifro sempre anche per me stesso, cosi' quel che invio lo posso rileggere.
            val recipients = AgeCodec.parseRecipients(recText + "\n" + own)

            var fromServer = 0; var conflicts = 0; var unreadable = 0
            // 1) repo -> plain
            repoDir.walkTopDown()
                .onEnter { it.name != ".git" }
                .filter { it.isFile && it.name.endsWith(".age") }
                .forEach { f ->
                    val rel = f.relativeTo(repoDir).path.removeSuffix(".age")
                    val dst = File(plainDir, rel)
                    val st = stateFile(rel)
                    val data = try { AgeCodec.decrypt(identity, f.readBytes()) } catch (e: Exception) { unreadable++; return@forEach }
                    val rh = sha(data)
                    if (!dst.exists()) {
                        dst.parentFile?.mkdirs(); dst.writeBytes(data); st.writeText(rh); fromServer++
                    } else {
                        val lh = sha(dst.readBytes())
                        val sh = st.takeIf { it.exists() }?.readText()?.trim()
                        when {
                            lh == rh -> st.writeText(rh)
                            lh == sh -> { dst.writeBytes(data); st.writeText(rh); fromServer++ }
                            rh == sh -> Unit   // cambiato solo in locale: lo inviero' sotto
                            else -> {
                                File(dst.parentFile, dst.name + ".conflitto-" + System.currentTimeMillis()).writeBytes(data)
                                conflicts++
                            }
                        }
                    }
                }
            // 2) plain -> repo
            var toServer = 0
            plainDir.walkTopDown().filter { it.isFile && !it.name.contains(".conflitto-") }.forEach { f ->
                val rel = f.relativeTo(plainDir).path
                val st = stateFile(rel)
                val bytes = f.readBytes()
                val lh = sha(bytes)
                if (lh == st.takeIf { it.exists() }?.readText()?.trim()) return@forEach
                val out = File(repoDir, "$rel.age")
                out.parentFile?.mkdirs()
                out.writeBytes(AgeCodec.encrypt(recipients, bytes))
                st.writeText(lh); toServer++
            }
            // 3) commit e push
            git.add().addFilepattern(".").call()
            if (git.status().call().hasUncommittedChanges()) {
                git.commit().setAuthor("ssh-pilot", "ssh-pilot@fold").setCommitter("ssh-pilot", "ssh-pilot@fold")
                    .setMessage("sync fold ${java.time.OffsetDateTime.now()}").call()
            }
            git.push().setRemote("origin")
                .setTransportConfigCallback { t -> (t as? SshTransport)?.setSshSessionFactory(factory) }
                .call()
            return SyncResult(fromServer, toServer, conflicts, unreadable, notes)
        }
    }

    private fun openOrClone(factory: SshlibSessionFactory): Git {
        if (File(repoDir, ".git").exists()) return Git.open(repoDir)
        repoDir.deleteRecursively(); repoDir.mkdirs()
        return Git.cloneRepository().setURI(URL).setDirectory(repoDir)
            .setTransportConfigCallback { t -> (t as? SshTransport)?.setSshSessionFactory(factory) }
            .call()
    }
}
