// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HahomeEmailTest {
  @Test
  fun localPartAndSuffixFormACompleteAddress() {
    assertEquals("alice@qq.com", HahomeEmail.address("alice", "@qq.com"))
    assertEquals("alice@gmail.com", HahomeEmail.address(" alice ", "gmail.com"))
    assertEquals("alice@qq.com", HahomeEmail.address("alice", ""))
  }

  @Test
  fun typingOrPastingAFullAddressIsPreserved() {
    assertEquals("alice@gmail.com", HahomeEmail.address("alice@gmail.com", "@qq.com"))
    assertEquals("a.b+tag@company.example", HahomeEmail.address("a.b+tag@company.example"))
  }

  @Test
  fun validationMatchesTheServerRule() {
    assertTrue(HahomeEmail.isValid("alice@qq.com"))
    assertTrue(HahomeEmail.isValid("a.b+tag@company.example"))
    assertFalse(HahomeEmail.isValid("alice"))
    assertFalse(HahomeEmail.isValid("alice@"))
    assertFalse(HahomeEmail.isValid("alice@qq"))
  }

  @Test
  fun rememberedAddressSplitsBackIntoFieldAndSuffix() {
    assertEquals("alice", HahomeEmail.localPart("alice@163.com"))
    assertEquals("@163.com", HahomeEmail.suffixFor("alice@163.com"))
    assertEquals(HahomeEmail.DEFAULT_SUFFIX, HahomeEmail.suffixFor(""))
  }
}
