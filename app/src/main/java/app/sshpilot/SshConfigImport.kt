package app.sshpilot

/** Un host letto da un file in formato ~/.ssh/config. */
data class ImportedHost(val name: String, val address: String, val port: Int, val user: String, val group: String)

/**
 * Legge i blocchi "Host" di un ssh config. Ignora i pattern (con * ? !) e i blocchi Match.
 * Il gruppo viene da un commento "# group: Nome" sopra il blocco Host (ssh lo ignora).
 * Con piu' alias nella stessa riga Host il primo diventa il nome.
 */
object SshConfigImport {
    private val groupRe = Regex("""^#\s*group:\s*(\S+(?: \S+)*)""", RegexOption.IGNORE_CASE)

    fun parse(text: String): List<ImportedHost> {
        val out = mutableListOf<ImportedHost>()
        var pendingGroup = ""
        var name: String? = null
        var group = ""
        var hostName: String? = null
        var user = "root"
        var port = 22

        fun flush() {
            val n = name ?: return
            out.add(ImportedHost(n, hostName ?: n, port, user, group))
            name = null
        }

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                groupRe.find(line)?.let { pendingGroup = it.groupValues[1].trim() }
                continue
            }
            val parts = line.split(Regex("""\s+"""), limit = 2)
            val key = parts[0].lowercase()
            val value = parts.getOrElse(1) { "" }.trim()
            when (key) {
                "host" -> {
                    flush()
                    val first = value.split(Regex("""\s+""")).firstOrNull { it.isNotEmpty() }
                    if (first != null && first.none { it in "*?!" }) {
                        name = first; group = pendingGroup
                        hostName = null; user = "root"; port = 22
                    }
                    pendingGroup = ""
                }
                "match" -> { flush(); pendingGroup = "" }
                "hostname" -> if (name != null) hostName = value
                "user" -> if (name != null) user = value
                "port" -> if (name != null) port = value.toIntOrNull() ?: 22
            }
        }
        flush()
        return out
    }
}
