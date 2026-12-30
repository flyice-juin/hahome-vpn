// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import android.content.Context
import androidx.core.content.edit
import com.tailscale.ipn.App

/**
 * Persistent state for the hahome account. Tokens live in the same EncryptedSharedPreferences store
 * used by the rest of the app; the "registered" marker is not sensitive and lives in a plain
 * preference file.
 */
class HahomeStore(context: Context) {
  private val marker = context.getSharedPreferences("hahome_vpn", Context.MODE_PRIVATE)
  private val secure = App.get().getEncryptedPrefs()

  fun loadSession(): HahomeSession? {
    val access = secure.getString(KEY_ACCESS_TOKEN, null)
    val refresh = secure.getString(KEY_REFRESH_TOKEN, null)
    if (access.isNullOrBlank() || refresh.isNullOrBlank()) return null
    return HahomeSession(
        email = secure.getString(KEY_EMAIL, null).orEmpty(),
        accessToken = access,
        refreshToken = refresh,
        userName = secure.getString(KEY_USER_NAME, null),
    )
  }

  fun saveSession(session: HahomeSession) {
    secure.edit {
      putString(KEY_ACCESS_TOKEN, session.accessToken)
      putString(KEY_REFRESH_TOKEN, session.refreshToken)
      putString(KEY_EMAIL, session.email)
      if (session.userName.isNullOrEmpty()) {
        remove(KEY_USER_NAME)
      } else {
        putString(KEY_USER_NAME, session.userName)
      }
    }
    rememberEmail(session.email)
  }

  fun clearSession() {
    secure.getString(KEY_EMAIL, null)?.let(::rememberEmail)
    secure.edit {
      remove(KEY_ACCESS_TOKEN)
      remove(KEY_REFRESH_TOKEN)
      remove(KEY_EMAIL)
      remove(KEY_USER_NAME)
    }
  }

  /**
   * Remembers that this installation successfully consumed a hahome device key. We must not request
   * a second device key just because the backend is still converging or because the VPN was
   * disconnected with WantRunning=false.
   */
  fun isRegisteredLocally(): Boolean = marker.getBoolean(KEY_REGISTERED, false)

  fun setRegisteredLocally(value: Boolean) {
    marker.edit { putBoolean(KEY_REGISTERED, value) }
  }

  /** Last account that successfully logged in; used to prefill the login form. */
  fun rememberedEmail(): String = marker.getString(KEY_LAST_EMAIL, "").orEmpty()

  fun rememberEmail(email: String) {
    val clean = email.trim()
    if (clean.isNotEmpty()) {
      marker.edit { putString(KEY_LAST_EMAIL, clean) }
    }
  }

  private companion object {
    const val KEY_ACCESS_TOKEN = "hahome_access_token"
    const val KEY_REFRESH_TOKEN = "hahome_refresh_token"
    const val KEY_EMAIL = "hahome_email"
    const val KEY_USER_NAME = "hahome_user_name"
    const val KEY_REGISTERED = "hahome_registered"
    const val KEY_LAST_EMAIL = "hahome_last_email"
  }
}
