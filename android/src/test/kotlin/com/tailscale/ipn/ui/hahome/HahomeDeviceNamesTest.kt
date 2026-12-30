// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HahomeDeviceNamesTest {
  @Test
  fun dnsNameIsLowercasedAndTrimmed() {
    assertEquals("living-room", HahomeDeviceNames.normalizeDnsName("  Living-Room  "))
  }

  @Test
  fun validDnsNamesPass() {
    assertNull(HahomeDeviceNames.dnsNameError("ha-c3641316"))
    assertNull(HahomeDeviceNames.dnsNameError("living-room"))
    assertNull(HahomeDeviceNames.dnsNameError("room-1"))
    assertNull(HahomeDeviceNames.dnsNameError("a".repeat(32)))
  }

  @Test
  fun invalidDnsNamesAreRejected() {
    assertNotNull(HahomeDeviceNames.dnsNameError(""))
    assertNotNull(HahomeDeviceNames.dnsNameError("客厅"))
    assertNotNull(HahomeDeviceNames.dnsNameError("living_room"))
    assertNotNull(HahomeDeviceNames.dnsNameError("bad-"))
    assertNotNull(HahomeDeviceNames.dnsNameError("a".repeat(33)))
  }

  @Test
  fun displayNameAllowsUnicodeAndClearing() {
    assertNull(HahomeDeviceNames.displayNameError(""))
    assertNull(HahomeDeviceNames.displayNameError("客厅 Home Assistant"))
    assertNull(HahomeDeviceNames.displayNameError("a".repeat(32)))
  }

  @Test
  fun displayNameRejectsLongOrControlText() {
    assertNotNull(HahomeDeviceNames.displayNameError("a".repeat(33)))
    assertNotNull(HahomeDeviceNames.displayNameError("客厅\nHA"))
    assertNotNull(HahomeDeviceNames.displayNameError("客厅\u0007HA"))
  }

  @Test
  fun emojiCountsAsOneCodePoint() {
    assertNull(HahomeDeviceNames.displayNameError("🏠".repeat(32)))
    assertNotNull(HahomeDeviceNames.displayNameError("🏠".repeat(33)))
  }
}
