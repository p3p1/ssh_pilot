package app.sshpilot

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Chiave AES nel Keystore di Android, utilizzabile solo dopo che l'utente si e' autenticato
 * (impronta o blocco schermo) negli ultimi AUTH_WINDOW_S secondi.
 * Se la finestra e' scaduta, init() lancia UserNotAuthenticatedException e la UI chiede l'impronta.
 */
object SecureStore {
    private const val ALIAS = "ssh_pilot_master"
    private const val ALIAS_BG = "ssh_pilot_sync_master"
    private const val AUTH_WINDOW_S = 300
    private const val TRANSFORM = "AES/GCM/NoPadding"

    /**
     * auth=true: serve l'impronta (chiavi per il terminale).
     * auth=false: chiave del Keystore senza richiesta di impronta, per la sincronizzazione in background
     * (resta legata al dispositivo e all'app, non esce dal Keystore).
     */
    private fun key(auth: Boolean): SecretKey {
        val alias = if (auth) ALIAS else ALIAS_BG
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val b = KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (auth) {
            b.setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(
                    AUTH_WINDOW_S,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                )
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(b.build()) }
            .generateKey()
    }

    fun encrypt(plain: ByteArray, auth: Boolean = true): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key(auth))
        return c.iv + c.doFinal(plain)
    }

    fun decrypt(blob: ByteArray, auth: Boolean = true): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(auth), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

/**
 * Identita SSH (Ed25519) dell'app. La chiave privata e' salvata in formato OpenSSH
 * (quello che sshlib legge) e cifrata dal Keystore; quella pubblica (32 byte) e' in chiaro.
 */
class IdentityStore(
    private val dir: File,
    private val base: String = "id_ed25519",
    private val auth: Boolean = true,
) {
    private val keyFile get() = File(dir, "$base.enc")
    private val pubFile get() = File(dir, "$base.pub")

    fun exists() = keyFile.exists() && pubFile.exists()

    fun generate(comment: String = "ssh-pilot") {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val seed = kp.private.encoded.takeLast(32).toByteArray() // PKCS#8 Ed25519: il seme e' in coda
        val pub = kp.public.encoded.takeLast(32).toByteArray()   // X.509: la chiave grezza e' in coda
        val pem = openSshPrivateKey(seed, pub, comment)
        keyFile.writeBytes(SecureStore.encrypt(pem.toByteArray(), auth))
        pubFile.writeBytes(pub)
    }

    /** Riga da incollare in authorized_keys. */
    fun publicLine(label: String): String {
        val blob = sshString("ssh-ed25519".toByteArray()) + sshString(pubFile.readBytes())
        return "ssh-ed25519 " + Base64.encodeToString(blob, Base64.NO_WRAP) + " " + label
    }

    /** Chiave privata in formato OpenSSH. Richiede l'autenticazione (puo' lanciare UserNotAuthenticatedException). */
    fun privateKeyPem(): String = String(SecureStore.decrypt(keyFile.readBytes(), auth))

    private fun sshString(b: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + b.size).putInt(b.size).put(b).array()

    /** Formato "openssh-key-v1", senza passphrase (la protezione e' il Keystore). */
    private fun openSshPrivateKey(seed: ByteArray, pub: ByteArray, comment: String): String {
        val keyType = "ssh-ed25519".toByteArray()
        val pubBlob = sshString(keyType) + sshString(pub)
        val check = SecureRandom().nextInt()
        var priv = ByteBuffer.allocate(8).putInt(check).putInt(check).array() +
            sshString(keyType) + sshString(pub) + sshString(seed + pub) + sshString(comment.toByteArray())
        var pad = 1
        while (priv.size % 8 != 0) {
            priv += pad.toByte()
            pad++
        }
        val out = "openssh-key-v1\u0000".toByteArray() +
            sshString("none".toByteArray()) + sshString("none".toByteArray()) + sshString(ByteArray(0)) +
            ByteBuffer.allocate(4).putInt(1).array() +
            sshString(pubBlob) + sshString(priv)
        val b64 = Base64.encodeToString(out, Base64.NO_WRAP).chunked(70).joinToString("\n")
        return "-----BEGIN OPENSSH PRIVATE KEY-----\n$b64\n-----END OPENSSH PRIVATE KEY-----\n"
    }
}
