// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

/**
 * Endpoints used by the hahome VPN client.
 *
 * The Windows client (E:\github_back\上位机\内网穿透) uses the same three constants: JWT_SERVER,
 * HEADSCALE_SERVER and BASE_DOMAIN.
 */
object HahomeConfig {
  const val API_BASE = "https://hahome.fun"
  const val CONTROL_URL = "https://headscale.hahome.fun"
  const val BASE_DOMAIN = "tail.hahome.fun"
  const val HA_PORT = 8123
  const val USER_AGENT = "hahome-vpn-android/1.0"
}
