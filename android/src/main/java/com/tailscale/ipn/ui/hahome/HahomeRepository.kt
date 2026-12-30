// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the hahome session and adds the same one-retry token refresh discipline as the desktop
 * client. Concurrent 401s share one refresh.
 */
class HahomeRepository(
    private val store: HahomeStore,
    private val api: HahomeApi = HahomeApi(),
) {
  private val refreshMutex = Mutex()
  private val _session = MutableStateFlow(store.loadSession())
  val session: StateFlow<HahomeSession?> = _session.asStateFlow()

  suspend fun login(email: String, password: String): HahomeSession {
    val session = withContext(Dispatchers.IO) { api.login(email, password) }
    _session.value = session
    store.saveSession(session)
    return session
  }

  fun logoutLocally() {
    _session.value = null
    store.clearSession()
  }

  suspend fun vpnStatus(): HahomeVpnOverview = withAuth { api.vpnStatus(it) }

  suspend fun vpnEnable() = withAuth { api.vpnEnable(it) }

  suspend fun vpnDeviceKey(): HahomeDeviceKey = withAuth { api.vpnDeviceKey(it) }

  suspend fun vpnRemoveDevice(nodeId: String) = withAuth { api.vpnRemoveDevice(it, nodeId) }

  suspend fun vpnSetDeviceDisplayName(nodeId: String, displayName: String) = withAuth {
    api.vpnSetDeviceDisplayName(it, nodeId, displayName)
  }

  suspend fun vpnRenameDevice(nodeId: String, name: String) = withAuth {
    api.vpnRenameDevice(it, nodeId, name)
  }

  private suspend fun <T> withAuth(block: (String) -> T): T {
    val current = _session.value ?: throw HahomeApiException("请先登录 hahome 账号")
    return try {
      withContext(Dispatchers.IO) { block(current.accessToken) }
    } catch (e: HahomeApiException) {
      if (!e.unauthorized) throw e
      val renewed = refreshSession(current)
      try {
        withContext(Dispatchers.IO) { block(renewed.accessToken) }
      } catch (retry: HahomeApiException) {
        if (retry.unauthorized) {
          clearSession()
          throw HahomeApiException("登录已过期，请重新登录", unauthorized = true)
        }
        throw retry
      }
    }
  }

  private suspend fun refreshSession(expired: HahomeSession): HahomeSession =
      refreshMutex.withLock {
        val current = _session.value
        // Another request already refreshed while we were waiting for the lock.
        if (current != null && current.accessToken != expired.accessToken) {
          return@withLock current
        }
        if (current == null) {
          throw HahomeApiException("登录已过期，请重新登录", unauthorized = true)
        }
        try {
          val newToken =
              withContext(Dispatchers.IO) { api.refreshAccessToken(current.refreshToken) }
          val renewed = current.copy(accessToken = newToken)
          _session.value = renewed
          store.saveSession(renewed)
          renewed
        } catch (e: HahomeApiException) {
          if (e.unauthorized) {
            clearSession()
            throw HahomeApiException("登录已过期，请重新登录", unauthorized = true)
          }
          throw e
        }
      }

  private fun clearSession() {
    _session.value = null
    store.clearSession()
  }
}
