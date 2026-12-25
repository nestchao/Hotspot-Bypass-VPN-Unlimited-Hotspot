package com.example.hotspot_bypass_vpn

import android.content.Context
import android.content.Intent
import java.security.SecureRandom
import java.util.Locale

/**
 * Name and password of the Wi-Fi Direct network this phone hosts.
 *
 * They have their own preferences file that only the main process writes. The services run in
 * other processes, SharedPreferences does not sync between processes, and the services write flags
 * to the shared "bypass_vpn_prefs" file, so a stale copy there could undo a password change. The
 * main process therefore also passes the current values to HostService in its start intent.
 */
internal data class WifiCredentials(val ssid: String, val password: String) {

    fun putInto(intent: Intent) {
        intent.putExtra(EXTRA_SSID, ssid)
        intent.putExtra(EXTRA_PASSWORD, password)
    }

    // The generated toString() would print the password if this object were ever logged.
    override fun toString(): String = "WifiCredentials(ssid=$ssid)"

    companion object {
        const val DEFAULT_SSID = "DIRECT-HotspotBypass"

        /** Every install up to v6.1.3 used this password, and the README printed it. */
        private const val OLD_SHARED_PASSWORD = "87654321"

        private const val PREFS = "wifi_credentials"
        private const val OLD_PREFS = "bypass_vpn_prefs"
        private const val KEY_SSID = "wifi_ssid"
        private const val KEY_PASSWORD = "wifi_password"
        private const val EXTRA_SSID = "WIFI_SSID"
        private const val EXTRA_PASSWORD = "WIFI_PASSWORD"

        // Typed by hand on other devices, so no characters that look alike (0/o, 1/l/i).
        private const val PASSWORD_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
        private const val GENERATED_LENGTH = 12

        private val OBVIOUS = setOf(
            "password", "password1", "password123", "1234567890", "0123456789", "12341234", "11223344", "12121212",
            "123123123", "qwertyui", "qwertyuiop", "qwerty123", "1q2w3e4r", "iloveyou", "88888888a", "a1234567", "a12345678"
        )

        /**
         * Returns the saved credentials, creating them on first use. An install that still has the
         * old shared password gets a new random one; a custom password is kept.
         * Call this only in the main process.
         */
        fun loadOrCreate(context: Context): WifiCredentials {
            read(context)?.let { return it }

            // The name stays when only the password is not good enough any more.
            val savedSsid = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SSID, null)
            val oldPrefs = context.getSharedPreferences(OLD_PREFS, Context.MODE_PRIVATE)
            val credentials = migrate(
                oldSsid = savedSsid ?: oldPrefs.getString(KEY_SSID, null),
                oldPassword = oldPrefs.getString(KEY_PASSWORD, null)
            )
            save(context, credentials)
            oldPrefs.edit().remove(KEY_SSID).remove(KEY_PASSWORD).apply()
            return credentials
        }

        /** Returns the saved credentials, or null when there are none yet. Safe in any process. */
        fun read(context: Context): WifiCredentials? {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val password = prefs.getString(KEY_PASSWORD, null) ?: return null
            if (passwordProblem(password) != null) return null
            return WifiCredentials(prefs.getString(KEY_SSID, null) ?: DEFAULT_SSID, password)
        }

        /** Writes to disk before returning, so a service process started next reads the new values. */
        fun save(context: Context, credentials: WifiCredentials) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SSID, credentials.ssid)
                .putString(KEY_PASSWORD, credentials.password)
                .commit()
        }

        fun from(intent: Intent?): WifiCredentials? {
            val ssid = intent?.getStringExtra(EXTRA_SSID) ?: return null
            val password = intent.getStringExtra(EXTRA_PASSWORD) ?: return null
            return WifiCredentials(ssid, password)
        }

        /** Returns why [password] cannot be used, or null when it is fine. */
        fun passwordProblem(password: String): String? = when {
            password == OLD_SHARED_PASSWORD -> "This is the old default password, which is public. Choose another one."
            password.length !in 8..63 -> "Use 8 to 63 characters."
            isObvious(password) -> "This password is too easy to guess. Choose another one."
            password.any { it !in ' '..'~' } -> "Use only English letters, numbers and symbols."
            else -> null
        }

        /** The same character again and again, a row such as 12345678, or one that everybody tries first. */
        private fun isObvious(password: String) =
            password.zipWithNext { a, b -> b - a }.distinct().let { it.size == 1 && it[0] in -1..1 } ||
                password.lowercase(Locale.ROOT) in OBVIOUS

        internal fun migrate(oldSsid: String?, oldPassword: String?) = WifiCredentials(
            ssid = oldSsid ?: DEFAULT_SSID,
            password = oldPassword?.takeIf { passwordProblem(it) == null } ?: generatePassword()
        )

        internal fun generatePassword(random: SecureRandom = SecureRandom()): String =
            String(CharArray(GENERATED_LENGTH) { PASSWORD_ALPHABET[random.nextInt(PASSWORD_ALPHABET.length)] })
    }
}
