// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

/** Validation shared by the device-name and MagicDNS editors. */
object HahomeDeviceNames {
  private val dnsNamePattern = Regex("^[a-z0-9][a-z0-9-]{0,31}$")

  fun normalizeDnsName(value: String): String = value.trim().lowercase()

  fun dnsNameError(normalized: String): String? =
      when {
        normalized.isEmpty() -> "设备名不能为空"
        !dnsNamePattern.matches(normalized) || normalized.endsWith('-') ->
            "设备名须为 1-32 位小写字母/数字/连字符，且不能以连字符结尾"
        else -> null
      }

  fun displayNameError(raw: String): String? {
    val normalized = raw.trim()
    val invalidControlCharacter = raw.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }
    return if (invalidControlCharacter || normalized.codePointCount(0, normalized.length) > 32) {
      "显示名最多 32 个字符，不能包含换行或控制字符"
    } else {
      null
    }
  }
}
