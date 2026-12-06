package app.sshpilot

import kage.Age
import kage.Identity
import kage.Recipient
import kage.crypto.x25519.X25519Recipient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Cifratura/decifratura age (formato binario, come `age -o` del laptop). Tutto il codice kage sta qui. */
object AgeCodec {
    // Il decoder di kage per i destinatari non e' pubblico: leggo io il bech32 ("age1...") e passo i 32 byte al costruttore.
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val GEN = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    private fun polymod(values: List<Int>): Int {
        var chk = 1
        for (v in values) {
            val b = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0..4) if (((b ushr i) and 1) == 1) chk = chk xor GEN[i]
        }
        return chk
    }

    fun decodeRecipient(text: String): X25519Recipient {
        val s = text.trim().lowercase()
        val sep = s.lastIndexOf('1')
        require(sep > 0 && s.substring(0, sep) == "age") { "destinatario age non valido: $text" }
        val hrp = s.substring(0, sep)
        val data = s.substring(sep + 1).map { c -> CHARSET.indexOf(c).also { require(it >= 0) { "carattere non valido in $text" } } }
        val expand = hrp.map { it.code shr 5 } + 0 + hrp.map { it.code and 31 }
        require(polymod(expand + data) == 1) { "checksum errato: $text" }
        // da gruppi di 5 bit a byte
        var acc = 0; var bits = 0
        val out = ArrayList<Byte>()
        for (v in data.dropLast(6)) {
            acc = (acc shl 5) or v; bits += 5
            if (bits >= 8) { bits -= 8; out.add(((acc shr bits) and 0xff).toByte()) }
        }
        require(out.size == 32) { "lunghezza chiave inattesa (${out.size}): $text" }
        return X25519Recipient(out.toByteArray())
    }

    fun parseRecipients(text: String): List<Recipient> =
        text.lineSequence().map { it.trim() }
            .filter { it.startsWith("age1") }
            .map { decodeRecipient(it) }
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
