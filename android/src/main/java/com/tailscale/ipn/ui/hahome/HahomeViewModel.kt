// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import android.net.VpnService
import androidx.lifecycle.viewModelScope
import com.tailscale.ipn.App
import com.tailscale.ipn.ui.localapi.Client
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.notifier.Notifier
import com.tailscale.ipn.ui.viewModel.IpnViewModel
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Business logic for the hahome client. The VPN data plane stays in the upstream Tailscale engine;
 * this class only adds the hahome account flow and the one-time device-key registration rule.
 */
class HahomeViewModel : IpnViewModel() {
  private val app = App.get()
  private val store = HahomeStore(app)
  private val repository = HahomeRepository(store)

  val session: StateFlow<HahomeSession?> = repository.session
  val vpnState: StateFlow<Ipn.State> = Notifier.state
  val vpnActive: StateFlow<Boolean> = app.getAppScopedViewModel().vpnActive

  private val _registeredLocally = MutableStateFlow(store.isRegisteredLocally())
  val registeredLocally: StateFlow<Boolean> = _registeredLocally.asStateFlow()

  private val _overview = MutableStateFlow<HahomeVpnOverview?>(null)
  val overview: StateFlow<HahomeVpnOverview?> = _overview.asStateFlow()

  private val _overviewLoading = MutableStateFlow(false)
  val overviewLoading: StateFlow<Boolean> = _overviewLoading.asStateFlow()

  private val _overviewError = MutableStateFlow<String?>(null)
  val overviewError: StateFlow<String?> = _overviewError.asStateFlow()

  /** Current blocking operation shown as a progress message. */
  private val _busy = MutableStateFlow<String?>(null)
  val busy: StateFlow<String?> = _busy.asStateFlow()

  private val _error = MutableStateFlow<String?>(null)
  val error: StateFlow<String?> = _error.asStateFlow()

  private val _notice = MutableStateFlow<String?>(null)
  val notice: StateFlow<String?> = _notice.asStateFlow()

  init {
    viewModelScope.launch {
      repository.session.collect { session ->
        if (session == null) {
          _overview.value = null
          _overviewError.value = null
        }
      }
    }
    if (repository.session.value != null) {
      refreshOverview()
    }
  }

  fun loginAccount(email: String, password: String) {
    if (_busy.value != null) return
    val cleanEmail = email.trim()
    if (cleanEmail.isEmpty() || password.isEmpty()) {
      _error.value = "请输入邮箱和密码"
      return
    }
    if (!HahomeEmail.isValid(cleanEmail)) {
      _error.value = "邮箱格式不正确"
      return
    }
    _error.value = null
    _notice.value = null
    viewModelScope.launch {
      _busy.value = "正在登录…"
      try {
        repository.login(cleanEmail, password)
        loadOverview()
      } catch (e: Exception) {
        _error.value = e.message ?: "登录失败"
      } finally {
        _busy.value = null
      }
    }
  }

  fun logoutAccount() {
    if (_busy.value != null) return
    repository.logoutLocally()
    _overview.value = null
    _overviewError.value = null
    _error.value = null
    _notice.value = null
  }

  fun refreshOverview() {
    if (repository.session.value == null) return
    if (_busy.value != null || _overviewLoading.value) return
    viewModelScope.launch { loadOverview() }
  }

  private suspend fun loadOverview() {
    if (repository.session.value == null) return
    _overviewLoading.value = true
    try {
      _overview.value = repository.vpnStatus()
      _overviewError.value = null
    } catch (e: Exception) {
      _overviewError.value = e.message ?: "加载设备信息失败"
      if (repository.session.value == null) {
        _overview.value = null
        _error.value = e.message ?: "登录已过期，请重新登录"
      }
    } finally {
      _overviewLoading.value = false
    }
  }

  fun clearError() {
    _error.value = null
  }

  fun rememberedEmail(): String = store.rememberedEmail()

  fun clearNotice() {
    _notice.value = null
  }

  fun onVpnPermissionDenied() {
    _error.value = "未授予 VPN 权限，无法连接"
  }

  /** UI must have obtained VPN permission before calling this. */
  fun connect() {
    if (_busy.value != null) return
    if (repository.session.value == null) {
      _error.value = "请先登录 hahome 账号"
      return
    }
    if (VpnService.prepare(app) != null) {
      _error.value = "未授予 VPN 权限，无法连接"
      return
    }
    if (vpnState.value == Ipn.State.Running && vpnActive.value) {
      _notice.value = "当前已经连接"
      return
    }

    _error.value = null
    _notice.value = null
    viewModelScope.launch {
      _busy.value = "正在准备连接…"
      try {
        var vpnOverview = repository.vpnStatus()
        _overview.value = vpnOverview
        _overviewError.value = null

        if (!vpnOverview.enabled) {
          _busy.value = "正在开通 VPN 服务…"
          repository.vpnEnable()
          vpnOverview = repository.vpnStatus()
          _overview.value = vpnOverview
        }

        // After a cold app start the backend can take a moment to publish its
        // prefs. Prefer waiting so we do not mistake "not loaded yet" for
        // "never registered" and consume a device key.
        withTimeoutOrNull(4_000) { Notifier.prefs.first { it != null } }

        val hadLocalRegistration = hasLocalRegistration()
        if (hadLocalRegistration) {
          _registeredLocally.value = true
          store.setRegisteredLocally(true)
          _busy.value = "正在连接…"
          if (!vpnActive.value) {
            app.startVPN()
          }
          val outcome = waitForExistingRegistration()
          if (outcome == ExistingRegistrationOutcome.NeedsKey) {
            registerNewDevice()
          }
        } else {
          registerNewDevice()
        }

        _busy.value = "等待连接就绪…"
        if (!waitForActualConnection(30_000)) {
          val detail =
              if (vpnState.value == Ipn.State.Running) "系统 VPN 服务未启动"
              else stateLabel(vpnState.value)
          throw HahomeApiException("连接未就绪（$detail）")
        }

        _busy.value = "正在刷新设备信息…"
        loadOverview()
        _notice.value = "已连接到自由物联"
      } catch (e: Exception) {
        _error.value = e.message ?: "连接失败"
      } finally {
        _busy.value = null
      }
    }
  }

  /**
   * Connect using the already registered node. Returns NeedsKey only after a sustained NeedsLogin
   * state, so the normal NeedsLogin -> Starting -> Running transition after a restart never burns a
   * new device key.
   */
  private suspend fun waitForExistingRegistration(): ExistingRegistrationOutcome {
    val deadline = System.currentTimeMillis() + 30_000
    var needsLoginSince: Long? = null
    while (System.currentTimeMillis() < deadline) {
      when (vpnState.value) {
        Ipn.State.Running -> return ExistingRegistrationOutcome.Connected
        Ipn.State.NeedsLogin -> {
          val now = System.currentTimeMillis()
          if (needsLoginSince == null) {
            needsLoginSince = now
          } else if (now - needsLoginSince >= 15_000) {
            return ExistingRegistrationOutcome.NeedsKey
          }
        }
        Ipn.State.Starting,
        Ipn.State.NoState,
        Ipn.State.Stopped,
        Ipn.State.Stopping -> needsLoginSince = null
        Ipn.State.NeedsMachineAuth -> throw HahomeApiException("本机需要管理员批准后才能接入")
        Ipn.State.InUseOtherUser -> throw HahomeApiException("VPN 正被其他用户占用")
      }
      delay(250)
    }
    throw HahomeApiException("连接超时（${stateLabel(vpnState.value)}）")
  }

  /**
   * A backend "Running" state alone is not enough: after an app update the Android VpnService can
   * be gone while the backend still reports Running. Only both together mean traffic is actually
   * going through the VPN.
   */
  private suspend fun waitForActualConnection(timeoutMs: Long): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      when {
        vpnState.value == Ipn.State.Running && vpnActive.value -> return true
        vpnState.value == Ipn.State.NeedsMachineAuth -> throw HahomeApiException("本机需要管理员批准后才能接入")
        vpnState.value == Ipn.State.InUseOtherUser -> throw HahomeApiException("VPN 正被其他用户占用")
      }
      delay(250)
    }
    return false
  }

  private suspend fun registerNewDevice() {
    _busy.value = "正在申请一次性接入密钥…"
    val key = repository.vpnDeviceKey().deviceKey
    if (key.isBlank()) {
      throw HahomeApiException("服务端未返回有效的接入密钥")
    }
    _busy.value = "正在向控制面注册本机…"
    loginWithKey(key)
    // The key is single-use. Mark immediately once the local API accepted the
    // registration, so a later timeout/retry can never fetch a second key for
    // this same attempt.
    _registeredLocally.value = true
    store.setRegisteredLocally(true)
    _busy.value = "正在启动 VPN…"
    app.startVPN()
  }

  private suspend fun loginWithKey(authKey: String) {
    suspendCancellableCoroutine<Unit> { cont ->
      login(
          maskedPrefs = Ipn.MaskedPrefs().apply { ControlURL = HahomeConfig.CONTROL_URL },
          authKey = authKey,
      ) { result ->
        if (cont.isActive) {
          if (result.isSuccess) {
            cont.resume(Unit)
          } else {
            cont.resumeWithException(result.exceptionOrNull() ?: Exception("注册本机失败"))
          }
        }
      }
    }
  }

  private fun hasLocalRegistration(): Boolean {
    val currentPrefs = prefs.value
    if (currentPrefs == null) return _registeredLocally.value
    // A prefs file that points at our Headscale and is not logged out is a
    // stronger signal than a transient NeedsLogin/NoState while the backend
    // starts up. Try to reconnect first; waitForExistingRegistration only falls
    // back to a new key after a sustained NeedsLogin.
    return currentPrefs.controlUrlMatchesHahome() && !currentPrefs.LoggedOut
  }

  private fun Ipn.Prefs.controlUrlMatchesHahome(): Boolean =
      ControlURL.trim().trimEnd('/') == HahomeConfig.CONTROL_URL

  fun disconnect() {
    if (_busy.value != null) return
    if (vpnState.value != Ipn.State.Running && vpnState.value != Ipn.State.Starting) {
      _notice.value = "当前未连接"
      return
    }
    viewModelScope.launch {
      _busy.value = "正在断开…"
      try {
        app.stopVPN()
        withTimeoutOrNull(8_000) {
          vpnState.first {
            it == Ipn.State.Stopped || it == Ipn.State.NeedsLogin || it == Ipn.State.NoState
          }
        }
        _notice.value = "已断开（不会消耗接入密钥）"
      } catch (e: Exception) {
        _error.value = e.message ?: "断开失败"
      } finally {
        _busy.value = null
      }
    }
  }

  fun removeThisMachine() {
    if (_busy.value != null) return
    viewModelScope.launch {
      _busy.value = "正在移除本机…"
      try {
        localLogout()
        _registeredLocally.value = false
        store.setRegisteredLocally(false)
        app.stopVPN()
        withTimeoutOrNull(8_000) {
          vpnState.first {
            it == Ipn.State.Stopped || it == Ipn.State.NeedsLogin || it == Ipn.State.NoState
          }
        }
        loadOverview()
        _notice.value = "本机已移除，下次连接会申请新的接入密钥"
      } catch (e: Exception) {
        _error.value = e.message ?: "移除本机失败"
      } finally {
        _busy.value = null
      }
    }
  }

  fun removeDevice(device: HahomeVpnDevice) {
    if (_busy.value != null) return
    viewModelScope.launch {
      _busy.value = "正在移除设备…"
      try {
        val self = netmap.value?.SelfNode
        val removingSelf = device.isCurrentDevice(self)
        repository.vpnRemoveDevice(device.id)
        if (removingSelf) {
          _registeredLocally.value = false
          store.setRegisteredLocally(false)
          runCatching { localLogout() }
          app.stopVPN()
          withTimeoutOrNull(8_000) {
            vpnState.first {
              it == Ipn.State.Stopped || it == Ipn.State.NeedsLogin || it == Ipn.State.NoState
            }
          }
        }
        loadOverview()
        _notice.value = if (removingSelf) "本机已移除，下次连接会申请新的接入密钥" else "已移除设备 ${device.label}"
      } catch (e: Exception) {
        _error.value = e.message ?: "移除设备失败"
      } finally {
        _busy.value = null
      }
    }
  }

  fun setDeviceDisplayName(deviceId: String, displayName: String) {
    if (_busy.value != null) return
    _error.value = null
    _notice.value = null
    viewModelScope.launch {
      _busy.value = "正在保存显示名…"
      try {
        repository.vpnSetDeviceDisplayName(deviceId, displayName)
        loadOverview()
        _notice.value = if (displayName.isBlank()) "已恢复默认显示名" else "显示名已更新"
      } catch (e: Exception) {
        _error.value = e.message ?: "修改显示名失败"
      } finally {
        _busy.value = null
      }
    }
  }

  fun renameDevice(deviceId: String, name: String) {
    if (_busy.value != null) return
    _error.value = null
    _notice.value = null
    viewModelScope.launch {
      _busy.value = "正在修改设备地址…"
      try {
        repository.vpnRenameDevice(deviceId, name)
        loadOverview()
        _notice.value = "设备地址已更新"
      } catch (e: Exception) {
        _error.value = e.message ?: "修改设备地址失败"
      } finally {
        _busy.value = null
      }
    }
  }

  private suspend fun localLogout() {
    suspendCancellableCoroutine<Unit> { cont ->
      Client(viewModelScope).logout { result ->
        if (cont.isActive) {
          if (result.isSuccess) {
            cont.resume(Unit)
          } else {
            cont.resumeWithException(result.exceptionOrNull() ?: Exception("移除本机失败"))
          }
        }
      }
    }
  }

  private fun stateLabel(state: Ipn.State): String =
      when (state) {
        Ipn.State.NoState -> "初始化中"
        Ipn.State.InUseOtherUser -> "被其他用户占用"
        Ipn.State.NeedsLogin -> "未注册"
        Ipn.State.NeedsMachineAuth -> "等待管理员批准"
        Ipn.State.Stopped -> "未连接"
        Ipn.State.Starting -> "正在连接"
        Ipn.State.Running -> "已连接"
        Ipn.State.Stopping -> "正在断开"
      }

  private enum class ExistingRegistrationOutcome {
    Connected,
    NeedsKey,
  }
}
