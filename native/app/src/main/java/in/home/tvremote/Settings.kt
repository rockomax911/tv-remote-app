package `in`.home.tvremote

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.core.content.edit
import java.util.Locale

/** What the phone remembers between uses, apart from the TV's pairing, which GoogleRemote keeps. */
interface Settings {
    var language: String
    var swiping: Boolean
    /** The hardware address that wakes this TV, if known. */
    fun wakes(tv: String): String?
    fun setWakes(tv: String, address: String?)
    /** Whether this TV gives out that address itself, or null if it was never asked. */
    fun shares(tv: String): Boolean?
    fun setShares(tv: String, shares: Boolean)
}

class SavedSettings(private val saved: SharedPreferences, tv: String) : Settings {
    init {
        // Earlier versions kept one address, for whichever TV was connected.
        saved.getString("hardwareAddress", null)?.let { old -> saved.edit { remove("hardwareAddress"); if (tv.isNotEmpty()) putString("hardwareAddress:$tv", old) } }
    }
    override var language: String
        get() = saved.getString("language", "").orEmpty()
        set(value) = saved.edit { putString("language", value) }
    override var swiping: Boolean
        get() = saved.getBoolean("swiping", false)
        set(value) = saved.edit { putBoolean("swiping", value) }
    override fun wakes(tv: String): String? = saved.getString("hardwareAddress:$tv", null)
    override fun setWakes(tv: String, address: String?) = saved.edit { putString("hardwareAddress:$tv", address) }
    override fun shares(tv: String) = if (saved.contains("shares:$tv")) saved.getBoolean("shares:$tv", false) else null
    override fun setShares(tv: String, shares: Boolean) = saved.edit { putBoolean("shares:$tv", shares) }
}

/** The app's words in the chosen language, or the phone's own if none was chosen. */
fun Context.inLanguage(language: String): Context =
    if (language.isEmpty()) this else createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) })
