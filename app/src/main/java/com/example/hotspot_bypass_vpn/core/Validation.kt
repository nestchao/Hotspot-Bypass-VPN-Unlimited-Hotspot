package com.example.hotspot_bypass_vpn.core

/** Input checks shared by the Connect and Settings screens. Pure functions, covered by unit tests. */
object Validation {

    enum class SsidProblem { EMPTY, MISSING_PREFIX, TOO_LONG }
    enum class PasswordProblem { TOO_SHORT, TOO_LONG, NOT_ASCII }

    /** Android's Wi-Fi Direct API only accepts group names that start with this. */
    const val SSID_PREFIX = "DIRECT-"
    private const val MAX_SSID_BYTES = 32

    /** Four numbers 0-255 separated by dots, same rule as v6. */
    fun isValidIpv4(text: String): Boolean {
        val octets = text.trim().split('.')
        return octets.size == 4 && octets.all { octet ->
            octet.isNotEmpty() && octet.length <= 3 && octet.all(Char::isDigit) &&
                (octet.toIntOrNull()?.let { it in 0..255 } == true)
        }
    }

    fun parsePort(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..65535 }

    fun ssidProblem(ssid: String): SsidProblem? = when {
        ssid.isBlank() -> SsidProblem.EMPTY
        !ssid.startsWith(SSID_PREFIX) -> SsidProblem.MISSING_PREFIX
        ssid.toByteArray(Charsets.UTF_8).size > MAX_SSID_BYTES -> SsidProblem.TOO_LONG
        else -> null
    }

    fun passwordProblem(password: String): PasswordProblem? = when {
        password.any { it.code !in 32..126 } -> PasswordProblem.NOT_ASCII
        password.length < 8 -> PasswordProblem.TOO_SHORT
        password.length > 63 -> PasswordProblem.TOO_LONG
        else -> null
    }
}
