package com.kidguard.voice

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

data class AppPrefsData(
    var langMode: String = I18nStrings.LANG_AUTO,
    var effectiveLang: String = I18nStrings.LANG_EN,
    var selectedVoiceName: String = "",
    var speechRate: Float = 1.0f,
    var timerMinutes: Int = 30,
    var breakMinutes: Int = 10,
    var extensionMinutes: Int = 20,
    var maxExtensions: Int = 2,
    var autoRestartAfterBreak: Boolean = false,
    var demoSpeed: Int = 1,
    var simulateNoise: Boolean = false,
    var youtubeUrl: String = "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
    var usageMinutesToday: Int = 180,
    var breaksToday: Int = 2,
    var parentPitchHz: Float = 0f,
    var permissionsReviewed: Boolean = false,
    var pinHash: String? = null
)

object PinSecurity {
    private const val PREFS_NAME = "kidguard_voice_prefs"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun load(context: Context): AppPrefsData {
        val sp = prefs(context)
        return AppPrefsData(
            langMode = sp.getString("langMode", I18nStrings.LANG_AUTO) ?: I18nStrings.LANG_AUTO,
            effectiveLang = sp.getString("effectiveLang", I18nStrings.LANG_EN) ?: I18nStrings.LANG_EN,
            selectedVoiceName = sp.getString("selectedVoiceName", "") ?: "",
            speechRate = sp.getFloat("speechRate", 1.0f),
            timerMinutes = sp.getInt("timerMinutes", 30),
            breakMinutes = sp.getInt("breakMinutes", 10),
            extensionMinutes = sp.getInt("extensionMinutes", 20),
            maxExtensions = sp.getInt("maxExtensions", 2),
            autoRestartAfterBreak = sp.getBoolean("autoRestartAfterBreak", false),
            demoSpeed = sp.getInt("demoSpeed", 1),
            simulateNoise = sp.getBoolean("simulateNoise", false),
            youtubeUrl = sp.getString("youtubeUrl", "https://www.youtube.com/watch?v=aqz-KE-bpKQ")
                ?: "https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            usageMinutesToday = sp.getInt("usageMinutesToday", 180),
            breaksToday = sp.getInt("breaksToday", 2),
            parentPitchHz = sp.getFloat("parentPitchHz", 0f),
            permissionsReviewed = sp.getBoolean("permissionsReviewed", false),
            pinHash = sp.getString("pinHash", null)
        )
    }

    fun save(context: Context, data: AppPrefsData) {
        prefs(context).edit()
            .putString("langMode", data.langMode)
            .putString("effectiveLang", data.effectiveLang)
            .putString("selectedVoiceName", data.selectedVoiceName)
            .putFloat("speechRate", data.speechRate)
            .putInt("timerMinutes", data.timerMinutes)
            .putInt("breakMinutes", data.breakMinutes)
            .putInt("extensionMinutes", data.extensionMinutes)
            .putInt("maxExtensions", data.maxExtensions)
            .putBoolean("autoRestartAfterBreak", data.autoRestartAfterBreak)
            .putInt("demoSpeed", data.demoSpeed)
            .putBoolean("simulateNoise", data.simulateNoise)
            .putString("youtubeUrl", data.youtubeUrl)
            .putInt("usageMinutesToday", data.usageMinutesToday)
            .putInt("breaksToday", data.breaksToday)
            .putFloat("parentPitchHz", data.parentPitchHz)
            .putBoolean("permissionsReviewed", data.permissionsReviewed)
            .putString("pinHash", data.pinHash)
            .apply()
    }

    fun hasPin(context: Context): Boolean = !prefs(context).getString("pinHash", null).isNullOrEmpty()

    fun setPin(context: Context, rawPin: String): Boolean {
        if (!rawPin.matches(Regex("^\\d{4}$"))) return false
        val data = load(context)
        data.pinHash = sha256(rawPin)
        save(context, data)
        return true
    }

    fun verifyPin(context: Context, rawPin: String): Boolean {
        val stored = prefs(context).getString("pinHash", null) ?: return false
        return stored == sha256(rawPin)
    }

    fun resetAll(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
