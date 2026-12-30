// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import com.tailscale.ipn.ui.model.Tailcfg

data class HahomeSession(
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val userName: String? = null,
)

data class HahomeVpnDevice(
    val id: String,
    val name: String,
    val hostname: String,
    val dnsName: String,
    val displayName: String,
    val ip: String,
    val online: Boolean,
    val isHa: Boolean,
) {
  /** Name shown in the device list: user supplied display name, then MagicDNS label. */
  val label: String
    get() = displayName.ifBlank { name.ifBlank { hostname } }

  /** FQDN used for links. */
  val fqdn: String
    get() = dnsName.ifBlank { name.ifBlank { hostname } }.trimEnd('.')
}

data class HahomeVpnCapabilities(
    val deviceRename: Boolean = false,
    val deviceDisplayName: Boolean = false,
)

data class HahomeVpnOverview(
    val enabled: Boolean,
    val baseDomain: String,
    val maxDevices: Int,
    val devices: List<HahomeVpnDevice>,
    val capabilities: HahomeVpnCapabilities = HahomeVpnCapabilities(),
) {
  val deviceCount: Int
    get() = devices.size
}

data class HahomeDeviceKey(
    val deviceKey: String,
    val expiresAt: String?,
    val deviceCount: Int?,
    val maxDevices: Int?,
)

/** True when [this] is the node currently running on this phone. */
fun HahomeVpnDevice.isCurrentDevice(self: Tailcfg.Node?): Boolean {
  if (self == null) return false
  if (self.ID != 0L && id.isNotBlank() && id == self.ID.toString()) return true
  val selfIp = self.Addresses?.firstOrNull { it.contains('.') }
  if (!selfIp.isNullOrBlank() && ip.isNotBlank() && ip == selfIp) return true
  val selfName = self.Name.trimEnd('.')
  if (selfName.isNotEmpty()) {
    val selfLabel = selfName.substringBefore('.')
    if (dnsName.trimEnd('.') == selfName || name == selfLabel) return true
  }
  return false
}
