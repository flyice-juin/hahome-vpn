// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HahomeApiTest {
  private fun parse(vpnJson: String): HahomeVpnOverview {
    val vpn = Json.parseToJsonElement(vpnJson).jsonObject
    return HahomeApi().parseVpn(vpn)
  }

  @Test
  fun stringNodeIdsAndDisplayNamesArePreserved() {
    val overview =
        parse(
            """
            {
              "enabled": true,
              "base_domain": "tail.hahome.fun",
              "max_devices": 5,
              "devices": [
                {
                  "id": "14",
                  "name": "ha-c3641316",
                  "hostname": "ha-c3641316",
                  "dns_name": "ha-c3641316.tail.hahome.fun",
                  "ip": "100.64.0.1",
                  "online": true,
                  "display_name": "客厅 Home Assistant"
                },
                {
                  "id": "16",
                  "name": "pixel-9",
                  "hostname": "pixel-9",
                  "dns_name": "pixel-9.tail.hahome.fun",
                  "ip": "100.64.0.2",
                  "online": false,
                  "display_name": ""
                }
              ]
            }
            """
                .trimIndent()
        )

    assertTrue(overview.enabled)
    assertEquals("tail.hahome.fun", overview.baseDomain)
    assertEquals(5, overview.maxDevices)
    assertEquals(2, overview.deviceCount)
    assertEquals("14", overview.devices[0].id)
    assertEquals("客厅 Home Assistant", overview.devices[0].label)
    assertTrue(overview.devices[0].isHa)
    assertTrue(overview.devices[0].online)
    assertFalse(overview.devices[1].isHa)
    assertEquals("ha-c3641316.tail.hahome.fun", overview.devices[0].dnsName)
    assertFalse(overview.capabilities.deviceRename)
    assertFalse(overview.capabilities.deviceDisplayName)
  }

  @Test
  fun renamedHaNodeIsStillFoundByOriginHostname() {
    val overview =
        parse(
            """
            {
              "enabled": true,
              "base_domain": "tail.hahome.fun",
              "devices": [
                {
                  "id": "14",
                  "name": "living-room",
                  "hostname": "ha-c3641316",
                  "dns_name": "living-room.tail.hahome.fun",
                  "ip": "100.64.0.1",
                  "online": true
                }
              ]
            }
            """
                .trimIndent()
        )

    assertTrue(overview.devices[0].isHa)
    assertEquals("living-room.tail.hahome.fun", overview.devices[0].dnsName)
  }

  @Test
  fun emptyDeviceListIsParsed() {
    val overview =
        parse(
            """
            {
              "enabled": true,
              "base_domain": "tail.hahome.fun",
              "max_devices": 5,
              "devices": []
            }
            """
                .trimIndent()
        )

    assertEquals(0, overview.deviceCount)
    assertTrue(overview.devices.isEmpty())
  }

  @Test
  fun everyHaNodeIsExposed() {
    val overview =
        parse(
            """
            {
              "enabled": true,
              "base_domain": "tail.hahome.fun",
              "devices": [
                {
                  "id": "14",
                  "name": "ha-c3641316",
                  "hostname": "ha-c3641316",
                  "dns_name": "ha-c3641316.tail.hahome.fun",
                  "ip": "100.64.0.4",
                  "online": true
                },
                {
                  "id": "18",
                  "name": "ha-c3641316-1",
                  "hostname": "ha-c3641316",
                  "dns_name": "ha-c3641316-1.tail.hahome.fun",
                  "ip": "100.64.0.8",
                  "online": false
                }
              ]
            }
            """
                .trimIndent()
        )

    assertEquals(2, overview.devices.count { it.isHa })
    assertEquals("ha-c3641316.tail.hahome.fun", overview.devices[0].dnsName)
    assertEquals("ha-c3641316-1.tail.hahome.fun", overview.devices[1].dnsName)
  }

  @Test
  fun deviceManagementCapabilitiesAreParsed() {
    val overview =
        parse(
            """
            {
              "enabled": true,
              "base_domain": "tail.hahome.fun",
              "capabilities": {
                "device_rename": true,
                "device_display_name": true
              },
              "devices": []
            }
            """
                .trimIndent()
        )

    assertTrue(overview.capabilities.deviceRename)
    assertTrue(overview.capabilities.deviceDisplayName)
  }
}
