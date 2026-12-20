package com.privatescreenfixer.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.privatescreenfixer.app.model.AppRule
import com.privatescreenfixer.app.model.FullConfiguration
import com.privatescreenfixer.app.model.GlobalSettings
import com.privatescreenfixer.app.model.SpotGeometry
import com.privatescreenfixer.app.model.SpotProfile
import com.privatescreenfixer.app.model.SpotStyle
import com.privatescreenfixer.app.overlay.DisplayCoordinates
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Thread-safe repository managing all spot geometry, optical profiles, and per-app rules.
 */
class ConfigRepository private constructor(context: Context) {

    interface Listener {
        fun onConfigurationChanged(config: FullConfiguration)
    }

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    private var cachedConfig: FullConfiguration = loadFromDisk()

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun getConfig(): FullConfiguration = cachedConfig

    fun ensureResolutionAligned(portraitWidth: Int, portraitHeight: Int): FullConfiguration {
        val current = cachedConfig
        if (portraitWidth <= 0 || portraitHeight <= 0) return current
        val g = current.geometry
        if (g.refPortraitWidth != portraitWidth || g.refPortraitHeight != portraitHeight) {
            val scaled = g.scaledToResolution(portraitWidth, portraitHeight)
            updateGeometry(scaled)
        }
        return cachedConfig
    }

    fun updateGeometry(geometry: SpotGeometry) {
        saveAndNotify(cachedConfig.copy(geometry = geometry))
    }

    fun nudgePosition(dxPx: Int, dyPx: Int, maxWidth: Int, maxHeight: Int) {
        val g = cachedConfig.geometry
        val updated = g.copy(
            centerX = (g.centerX + dxPx).coerceIn(0, maxWidth.coerceAtLeast(1)),
            centerY = (g.centerY + dyPx).coerceIn(0, maxHeight.coerceAtLeast(1))
        )
        updateGeometry(updated)
    }

    fun updateActiveStyle(style: SpotStyle, syncActiveProfile: Boolean = true) {
        val current = cachedConfig
        val updatedProfiles = if (syncActiveProfile) {
            current.profiles.map { profile ->
                if (profile.id == current.settings.activeProfileId) {
                    profile.copy(style = style)
                } else {
                    profile
                }
            }
        } else {
            current.profiles
        }
        saveAndNotify(current.copy(activeStyle = style, profiles = updatedProfiles))
    }

    fun updateSettings(settings: GlobalSettings) {
        saveAndNotify(cachedConfig.copy(settings = settings))
    }

    fun selectProfile(profileId: String) {
        val current = cachedConfig
        val target = current.profiles.firstOrNull { it.id == profileId } ?: return
        saveAndNotify(
            current.copy(
                activeStyle = target.style,
                settings = current.settings.copy(activeProfileId = target.id)
            )
        )
    }

    fun cycleNextProfile(): SpotProfile? {
        val current = cachedConfig
        if (current.profiles.isEmpty()) return null
        val idx = current.profiles.indexOfFirst { it.id == current.settings.activeProfileId }
        val next = current.profiles[(idx + 1) % current.profiles.size]
        selectProfile(next.id)
        return next
    }

    fun saveNewProfile(name: String, style: SpotStyle = cachedConfig.activeStyle): SpotProfile {
        val cleanName = name.trim().ifEmpty { "Perfil Personalizado" }
        val newProfile = SpotProfile(
            id = "profile_${System.currentTimeMillis()}",
            name = cleanName,
            style = style
        )
        val current = cachedConfig
        saveAndNotify(
            current.copy(
                profiles = current.profiles + newProfile,
                activeStyle = style,
                settings = current.settings.copy(activeProfileId = newProfile.id)
            )
        )
        return newProfile
    }

    fun deleteProfile(profileId: String) {
        val current = cachedConfig
        if (current.profiles.size <= 1) return
        val remaining = current.profiles.filterNot { it.id == profileId }
        val nextActive = if (current.settings.activeProfileId == profileId) {
            remaining.first()
        } else {
            remaining.firstOrNull { it.id == current.settings.activeProfileId } ?: remaining.first()
        }
        saveAndNotify(
            current.copy(
                profiles = remaining,
                activeStyle = nextActive.style,
                settings = current.settings.copy(activeProfileId = nextActive.id)
            )
        )
    }

    fun upsertAppRule(rule: AppRule) {
        val current = cachedConfig
        val filtered = current.appRules.filterNot { it.packageName == rule.packageName }
        saveAndNotify(current.copy(appRules = filtered + rule))
    }

    fun removeAppRule(packageName: String) {
        val current = cachedConfig
        saveAndNotify(current.copy(appRules = current.appRules.filterNot { it.packageName == packageName }))
    }

    fun importJson(jsonText: String): Boolean {
        return runCatching {
            val root = JSONObject(jsonText)
            val portrait = DisplayCoordinates.getPortraitScreenSize(appContext)
            val geometry = SpotGeometry.fromJson(
                root.optJSONObject("geometry") ?: JSONObject(),
                portrait.first,
                portrait.second
            ).scaledToResolution(portrait.first, portrait.second)

            val style = SpotStyle.fromJson(root.optJSONObject("activeStyle") ?: JSONObject())
            val profilesJson = root.optJSONArray("profiles")
            val profiles = buildList {
                if (profilesJson != null) {
                    for (i in 0 until profilesJson.length()) {
                        profilesJson.optJSONObject(i)?.let { add(SpotProfile.fromJson(it)) }
                    }
                }
            }.ifEmpty { SpotProfile.defaultProfiles() }

            val rulesJson = root.optJSONArray("appRules")
            val rules = buildList {
                if (rulesJson != null) {
                    for (i in 0 until rulesJson.length()) {
                        rulesJson.optJSONObject(i)?.let { add(AppRule.fromJson(it)) }
                    }
                }
            }

            val settings = GlobalSettings.fromJson(root.optJSONObject("settings") ?: JSONObject())
            saveAndNotify(FullConfiguration(geometry, style, profiles, rules, settings))
            true
        }.getOrDefault(false)
    }

    private fun saveAndNotify(newConfig: FullConfiguration) {
        cachedConfig = newConfig
        prefs.edit()
            .putString(KEY_CONFIG_JSON, newConfig.toJsonString())
            .apply()
        listeners.forEach { it.onConfigurationChanged(newConfig) }
    }

    private fun loadFromDisk(): FullConfiguration {
        val portrait = DisplayCoordinates.getPortraitScreenSize(appContext)
        val raw = prefs.getString(KEY_CONFIG_JSON, null)
        if (raw.isNullOrBlank()) {
            val profiles = SpotProfile.defaultProfiles()
            return FullConfiguration(
                geometry = SpotGeometry.defaultForDisplay(portrait.first, portrait.second),
                activeStyle = profiles.first().style,
                profiles = profiles,
                appRules = emptyList(),
                settings = GlobalSettings()
            )
        }
        return runCatching {
            val root = JSONObject(raw)
            val geometry = SpotGeometry.fromJson(
                root.optJSONObject("geometry") ?: JSONObject(),
                portrait.first,
                portrait.second
            ).scaledToResolution(portrait.first, portrait.second)

            val profilesJson: JSONArray? = root.optJSONArray("profiles")
            val profiles = buildList {
                if (profilesJson != null) {
                    for (i in 0 until profilesJson.length()) {
                        profilesJson.optJSONObject(i)?.let { add(SpotProfile.fromJson(it)) }
                    }
                }
            }.ifEmpty { SpotProfile.defaultProfiles() }

            val rulesJson: JSONArray? = root.optJSONArray("appRules")
            val rules = buildList {
                if (rulesJson != null) {
                    for (i in 0 until rulesJson.length()) {
                        rulesJson.optJSONObject(i)?.let { add(AppRule.fromJson(it)) }
                    }
                }
            }

            val settings = GlobalSettings.fromJson(root.optJSONObject("settings") ?: JSONObject())
            val style = SpotStyle.fromJson(root.optJSONObject("activeStyle") ?: JSONObject())
            FullConfiguration(geometry, style, profiles, rules, settings)
        }.getOrElse {
            val profiles = SpotProfile.defaultProfiles()
            FullConfiguration(
                geometry = SpotGeometry.defaultForDisplay(portrait.first, portrait.second),
                activeStyle = profiles.first().style,
                profiles = profiles,
                appRules = emptyList(),
                settings = GlobalSettings()
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "private_screen_fixer_prefs"
        private const val KEY_CONFIG_JSON = "full_config_v1"

        @Volatile
        private var INSTANCE: ConfigRepository? = null

        fun getInstance(context: Context): ConfigRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ConfigRepository(context).also { INSTANCE = it }
            }
        }
    }
}
