package app.sshpilot

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshSession
import org.eclipse.jgit.errors.TransportException
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteSession
import org.eclipse.jgit.transport.SshSessionFactory
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.util.FS
import java.io.InputStream
import java.io.OutputStream

/**
 * Fa passare JGit (git) dalla connessione SSH di sshlib: stesso client, stessa verifica dell'host (TOFU)
 * e stessa chiave dell'app. Tutto il codice che unisce le due librerie sta qui.
 */
class SshlibSessionFactory(
    private val privateKeyPem: String,
    private val verifierFor: (hostId: String) -> HostKeyVerifier,
) : SshSessionFactory() {

    override fun getType(): String = "sshlib"

    override fun getSession(
        uri: URIish,
        credentialsProvider: CredentialsProvider?,
        fs: FS?,
        tms: Int,
    ): RemoteSession {
        val port = if (uri.port > 0) uri.port else 22
        val user = uri.user ?: "git"
        try {
            val client = SshClient(uri.host, port = port, hostKeyVerifier = verifierFor("${uri.host}:$port"))
            runBlocking {
                val res = client.connect()
                check(res is ConnectResult.Success) { "connessione fallita: $res" }
                val auth = client.authenticatePublicKey(user, privateKeyPem)
                check(auth is AuthResult.Success) { "chiave di sync rifiutata dal server: $auth" }
            }
            return SshlibRemoteSession(client)
        } catch (e: Throwable) {
            throw TransportException(uri, e.message ?: e.toString(), e)
        }
    }
}

private class SshlibRemoteSession(private val client: SshClient) : RemoteSession {
    override fun exec(commandName: String, timeout: Int): Process = runBlocking {
        val session = checkNotNull(client.openSession()) { "sessione non aperta" }
        check(session.requestExec(commandName)) { "comando rifiutato dal server: $commandName" }
        SshlibProcess(session, client)
    }

    override fun disconnect() {
        runCatching { runBlocking { client.disconnect() } }
    }
}

/** Un comando remoto visto da JGit come un normale Process (stdin/stdout/stderr bloccanti). */
private class SshlibProcess(private val session: SshSession, private val client: SshClient) : Process() {
    private val stdin = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > 0) runBlocking { session.write(b.copyOfRange(off, off + len)) }
        }
        override fun close() { runCatching { runBlocking { session.sendEof() } } }
    }
    private val stdout = ChannelInput(session.stdout)
    private val stderr = ChannelInput(session.stderr)

    override fun getOutputStream(): OutputStream = stdin
    override fun getInputStream(): InputStream = stdout
    override fun getErrorStream(): InputStream = stderr

    override fun waitFor(): Int = code(runBlocking { session.exitInfo.await() })

    override fun exitValue(): Int {
        if (!session.exitInfo.isCompleted) throw IllegalThreadStateException("ancora in esecuzione")
        return code(runBlocking { session.exitInfo.await() })
    }

    override fun destroy() {
        runCatching { session.close() }
        runCatching { runBlocking { client.disconnect() } }
    }

    private fun code(e: SessionExit?): Int = when (e) {
        is SessionExit.Status -> e.code.toInt()
        else -> 255
    }
}

private class ChannelInput(private val ch: ReceiveChannel<ByteArray>) : InputStream() {
    private var buf = ByteArray(0)
    private var pos = 0
    private var eof = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= buf.size) {
            if (eof) return -1
            val next = runBlocking { ch.receiveCatching().getOrNull() }
            if (next == null) { eof = true; return -1 }
            buf = next
            pos = 0
        }
        val n = minOf(len, buf.size - pos)
        System.arraycopy(buf, pos, b, off, n)
        pos += n
        return n
    }

    override fun available(): Int = buf.size - pos
}
