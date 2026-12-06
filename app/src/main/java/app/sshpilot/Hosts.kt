package app.sshpilot

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Un host SSH. Nessun segreto: la chiave e' unica per l'app e sta nel Keystore. */
data class Host(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val address: String,
    val port: Int = 22,
    val user: String = "root",
    val group: String = "",
) {
    fun toJson() = JSONObject()
        .put("id", id).put("name", name).put("address", address)
        .put("port", port).put("user", user).put("group", group)

    companion object {
        fun fromJson(o: JSONObject) = Host(
            id = o.getString("id"), name = o.getString("name"),
            address = o.getString("address"), port = o.optInt("port", 22),
            user = o.optString("user", "root"),
            group = o.optString("group", ""),
        )

        fun loadAll(file: File): List<Host> {
            if (!file.exists()) return emptyList()
            val arr = JSONArray(file.readText())
            return (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }

        fun saveAll(file: File, hosts: List<Host>) {
            val arr = JSONArray()
            hosts.forEach { arr.put(it.toJson()) }
            file.writeText(arr.toString(2))
        }
    }
}
