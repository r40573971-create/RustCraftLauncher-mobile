
package dev.rustcraft.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class LauncherProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val minecraftVersion: String,
    val loader: String = "Vanilla",
    val loaderVersion: String = "",
    val ramMb: Int = 0,
    val jvmArguments: String = "",
    val gameDirectoryName: String = id
)

class LauncherProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "vortex_launcher_profiles",
        Context.MODE_PRIVATE
    )

    fun getAll(): List<LauncherProfile> {
        val raw = prefs.getString("profiles_json", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                val id = item.optString("id").ifBlank {
                    UUID.randomUUID().toString()
                }
                LauncherProfile(
                    id = id,
                    name = item.optString("name", "Новый профиль"),
                    minecraftVersion = item.optString("minecraftVersion", "1.21.8"),
                    loader = item.optString("loader", "Vanilla"),
                    loaderVersion = item.optString("loaderVersion", ""),
                    ramMb = item.optInt("ramMb", 0),
                    jvmArguments = item.optString("jvmArguments", ""),
                    gameDirectoryName = item.optString("gameDirectoryName", id)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(profile: LauncherProfile) {
        val profiles = getAll().toMutableList()
        val index = profiles.indexOfFirst { it.id == profile.id }
        if (index >= 0) profiles[index] = profile
        else profiles.add(profile)
        persist(profiles)
    }

    fun delete(profileId: String) {
        persist(getAll().filterNot { it.id == profileId })
    }

    fun duplicate(profileId: String): LauncherProfile? {
        val source = getAll().firstOrNull { it.id == profileId }
            ?: return null

        val copy = source.copy(
            id = UUID.randomUUID().toString(),
            name = "${source.name} (копия)",
            gameDirectoryName = UUID.randomUUID().toString()
        )
        save(copy)
        return copy
    }

    private fun persist(profiles: List<LauncherProfile>) {
        val array = JSONArray()
        profiles.forEach { p ->
            array.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("minecraftVersion", p.minecraftVersion)
                put("loader", p.loader)
                put("loaderVersion", p.loaderVersion)
                put("ramMb", p.ramMb)
                put("jvmArguments", p.jvmArguments)
                put("gameDirectoryName", p.gameDirectoryName)
            })
        }
        prefs.edit().putString("profiles_json", array.toString()).apply()
    }
}
