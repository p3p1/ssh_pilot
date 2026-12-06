package app.sshpilot

import kage.Age
import kage.Identity
import kage.Recipient
import kage.crypto.x25519.X25519Recipient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Cifratura/decifratura age (formato binario, come `age -o` del laptop). Tutto il codice kage sta qui. */
object AgeCodec {
    fun parseRecipients(text: String): List<Recipient> =
        text.lineSequence().map { it.trim() }
            .filter { it.startsWith("age1") }
            .map { X25519Recipient.decode(it) }
            .toList()

    fun encrypt(recipients: List<Recipient>, plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        Age.encryptStream(recipients, ByteArrayInputStream(plain), out, false)
        return out.toByteArray()
    }

    fun decrypt(identity: Identity, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        Age.decryptStream(listOf(identity), ByteArrayInputStream(data), out)
        return out.toByteArray()
    }
}
