/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.data

/**
 * Redacts personally identifiable and sensitive network/account data from exported logs
 * so users can safely share diagnostic captures in public Telegram/forum bug reports.
 */
object LogPrivacyScrubber {

    private val EMAIL_REGEX = Regex(
        """\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"""
    )

    private val BEARER_REGEX = Regex(
        """(?i)(Bearer|Basic)\s+[A-Za-z0-9._\-+/=]{12,}"""
    )

    private val TOKEN_KV_REGEX = Regex(
        """(?i)\b(access_token|refresh_token|id_token|auth_token|api_key|apikey|cookie|authorization|password|passwd|secret)\s*([=:])\s*([^\s,;\]"']{6,})"""
    )

    private val MAC_REGEX = Regex(
        """\b(?!00:00:00:00:00:00\b)(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\b"""
    )

    // Matches IPv4 while preserving loopback/unspecified addresses and avoiding kernel version strings
    private val IPV4_REGEX = Regex(
        """(?<![.\d/])(?!(?:127\.0\.0\.1|0\.0\.0\.0|255\.255\.255\.\d+)\b)(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)(?![.\d])"""
    )

    private val SSID_REGEX = Regex(
        """(?i)\b(SSID\s*[:=]\s*"?)([^",\n\r\]\}]+)("?)"""
    )

    private val PHONE_KV_REGEX = Regex(
        """(?i)\b(tel:|number=|phone=|msisdn=|subscriberId=)(\+?[0-9][0-9\-\s]{7,15}[0-9])"""
    )

    private val INTL_PHONE_REGEX = Regex(
        """(?<!\w)\+[1-9][0-9]{8,14}\b"""
    )

    private val DEVICE_ID_KV_REGEX = Regex(
        """(?i)\b(imei|imsi|iccid|meid|android_id|serialno|ro\.serialno|ro\.boot\.serialno)(\s*[\]:]*\s*[:=]\s*\[?)([A-Za-z0-9]{8,22})(\]?)"""
    )

    fun scrub(input: String): String {
        if (input.isEmpty()) return input
        var out = input
        out = EMAIL_REGEX.replace(out, "[REDACTED_EMAIL]")
        out = BEARER_REGEX.replace(out) { m -> "${m.groupValues[1]} [REDACTED_TOKEN]" }
        out = TOKEN_KV_REGEX.replace(out) { m -> "${m.groupValues[1]}${m.groupValues[2]}[REDACTED]" }
        out = MAC_REGEX.replace(out, "[REDACTED_MAC]")
        out = IPV4_REGEX.replace(out, "[REDACTED_IP]")
        out = SSID_REGEX.replace(out) { m -> "${m.groupValues[1]}[REDACTED_SSID]${m.groupValues[3]}" }
        out = PHONE_KV_REGEX.replace(out) { m -> "${m.groupValues[1]}[REDACTED_PHONE]" }
        out = INTL_PHONE_REGEX.replace(out, "[REDACTED_PHONE]")
        out = DEVICE_ID_KV_REGEX.replace(out) { m ->
            "${m.groupValues[1]}${m.groupValues[2]}[REDACTED_ID]${m.groupValues[4]}"
        }
        return out
    }
}
