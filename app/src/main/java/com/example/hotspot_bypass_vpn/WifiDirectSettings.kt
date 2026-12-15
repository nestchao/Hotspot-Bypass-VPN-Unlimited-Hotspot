package com.example.hotspot_bypass_vpn

/** Rules Android applies to a Wi-Fi Direct group name and passphrase (WifiP2pConfig.Builder). */
object WifiDirectSettings {
    const val DEFAULT_SSID = "DIRECT-HotspotBypass"

    private val ssidPattern = Regex("^DIRECT-[a-zA-Z0-9]{2}.*")

    /** Null when valid, otherwise the reason in English. */
    fun ssidError(ssid: String): String? = when {
        !ssidPattern.matches(ssid) -> "Must start with DIRECT- and two letters or digits, e.g. DIRECT-HotspotBypass"
        ssid.toByteArray(Charsets.UTF_8).size > 32 -> "At most 32 bytes"
        else -> null
    }

    fun passwordError(password: String): String? = when {
        password.length !in 8..63 -> "8 to 63 characters"
        password.any { it.code !in 0x20..0x7E } -> "Use only English letters, digits and symbols"
        else -> null
    }
}
