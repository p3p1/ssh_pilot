package app.sshpilot

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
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
    private const val AUTH_WINDOW_S = 300
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(
                AUTH_WINDOW_S,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
            )
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    fun decrypt(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        return c.doFinal(blob, 12, blob.size - 12)
    }
}

/** Identita SSH (Ed25519) dell'app: la parte privata e' cifrata dal Keystore, quella pubblica e' in chiaro. */
class IdentityStore(private val dir: File) {
    private val keyFile get() = File(dir, "id_ed25519.enc")
    private val pubFile get() = File(dir, "id_ed25519.pub")

    fun exists() = keyFile.exists() && pubFile.exists()

    fun generate() {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        keyFile.writeBytes(SecureStore.encrypt(kp.private.encoded))
        pubFile.writeBytes(kp.public.encoded)
    }

    /** Riga da incollare in authorized_keys. */
    fun publicLine(label: String): String {
        val raw = pubFile.readBytes().takeLast(32).toByteArray() // coda dell'X.509 = chiave grezza
        val blob = sshString("ssh-ed25519".toByteArray()) + sshString(raw)
        return "ssh-ed25519 " + Base64.encodeToString(blob, Base64.NO_WRAP) + " " + label
    }

    /** Richiede l'autenticazione dell'utente (puo' lanciare UserNotAuthenticatedException). */
    fun keyPair(): KeyPair {
        val priv = KeyFactory.getInstance("Ed25519")
            .generatePrivate(PKCS8EncodedKeySpec(SecureStore.decrypt(keyFile.readBytes())))
        val pub = KeyFactory.getInstance("Ed25519")
            .generatePublic(X509EncodedKeySpec(pubFile.readBytes()))
        return KeyPair(pub, priv)
    }

    private fun sshString(b: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + b.size).putInt(b.size).put(b).array()
}
