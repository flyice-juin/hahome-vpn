// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

/**
 * The login form enters the email local part and offers common domains as a suffix, like the hahome
 * web login. Users can still type a complete address.
 */
object HahomeEmail {
  const val DEFAULT_SUFFIX = "@qq.com"

  val COMMON_SUFFIXES =
      listOf(
          "@qq.com",
          "@163.com",
          "@126.com",
          "@gmail.com",
          "@outlook.com",
          "@hotmail.com",
          "@foxmail.com",
      )

  private val EMAIL_PATTERN = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

  /**
   * Joins a locally-typed name with the selected suffix. A value that already contains '@' is
   * treated as a complete address, which preserves typing or pasting a full address.
   */
  fun address(input: String, suffix: String = DEFAULT_SUFFIX): String {
    val trimmed = input.trim()
    if (trimmed.isEmpty() || trimmed.contains('@')) return trimmed
    val cleanSuffix =
        suffix.trim().let {
          when {
            it.isEmpty() -> DEFAULT_SUFFIX
            it.startsWith("@") -> it
            else -> "@$it"
          }
        }
    return trimmed + cleanSuffix
  }

  fun isValid(email: String): Boolean = EMAIL_PATTERN.matches(email.trim())

  /** Local part used as the login field value when a full email is remembered. */
  fun localPart(email: String): String = email.trim().substringBefore('@')

  fun suffixFor(email: String): String {
    val trimmed = email.trim()
    val at = trimmed.lastIndexOf('@')
    if (at <= 0 || at == trimmed.lastIndex) return DEFAULT_SUFFIX
    return trimmed.substring(at)
  }
}
