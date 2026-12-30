// Copyright (c) Tailscale Inc & AUTHORS
// SPDX-License-Identifier: BSD-3-Clause
// Hahome VPN client additions.

package com.tailscale.ipn.ui.hahome

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailscale.ipn.App
import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.R
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.Tailcfg
import com.tailscale.ipn.ui.theme.success
import com.tailscale.ipn.ui.theme.warning

@Composable
fun HahomeView(viewModel: HahomeViewModel) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val snackbarHostState = remember { SnackbarHostState() }

  val session by viewModel.session.collectAsState()
  val busy by viewModel.busy.collectAsState()
  val error by viewModel.error.collectAsState()
  val notice by viewModel.notice.collectAsState()
  val overview by viewModel.overview.collectAsState()
  val overviewLoading by viewModel.overviewLoading.collectAsState()
  val overviewError by viewModel.overviewError.collectAsState()
  val vpnState by viewModel.vpnState.collectAsState()
  val vpnActive by viewModel.vpnActive.collectAsState()
  val netmap by viewModel.netmap.collectAsState()

  var pendingDeleteDevice by remember { mutableStateOf<HahomeVpnDevice?>(null) }
  var pendingDisplayNameDevice by remember { mutableStateOf<HahomeVpnDevice?>(null) }
  var pendingRenameDevice by remember { mutableStateOf<HahomeVpnDevice?>(null) }
  var showRemoveSelf by remember { mutableStateOf(false) }
  var showLicense by remember { mutableStateOf(false) }
  var showDevices by remember { mutableStateOf(false) }

  // VPN permission must be granted before either the first registration or a
  // reconnect through IPNService. The upstream Go engine cannot create its
  // TUN interface without it.
  val vpnPermissionLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
        ->
        if (result.resultCode == Activity.RESULT_OK) {
          App.get().getAppScopedViewModel().setVpnPrepared(true)
          viewModel.connect()
        } else {
          viewModel.onVpnPermissionDenied()
        }
      }

  val requestConnect: () -> Unit = {
    val intent = VpnService.prepare(context)
    if (intent != null) {
      vpnPermissionLauncher.launch(intent)
    } else {
      App.get().getAppScopedViewModel().setVpnPrepared(true)
      viewModel.connect()
    }
  }

  LaunchedEffect(notice) {
    val message = notice ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(message)
    viewModel.clearNotice()
  }

  // If the session expires while a secondary surface is open, drop it so a
  // stale sheet or dialog is not left sitting over the login page.
  LaunchedEffect(session) {
    if (session == null) {
      showDevices = false
      pendingDeleteDevice = null
      pendingDisplayNameDevice = null
      pendingRenameDevice = null
      showRemoveSelf = false
    }
  }

  Scaffold(
      containerColor = MaterialTheme.colorScheme.background,
      snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    val contentModifier = Modifier.padding(innerPadding)
    if (session == null) {
      LoginContent(
          modifier = contentModifier,
          initialEmail = viewModel.rememberedEmail(),
          vpnState = vpnState,
          vpnActive = vpnActive,
          busy = busy,
          error = error,
          onLogin = viewModel::loginAccount,
          onClearError = viewModel::clearError,
          onDisconnect = viewModel::disconnect,
      )
    } else {
      HomeContent(
          modifier = contentModifier,
          email = session?.email.orEmpty(),
          vpnState = vpnState,
          vpnActive = vpnActive,
          busy = busy,
          selfNode = netmap?.SelfNode,
          overview = overview,
          overviewLoading = overviewLoading,
          overviewError = overviewError,
          requestConnect = requestConnect,
          onRefreshOverview = viewModel::refreshOverview,
          onDisconnect = viewModel::disconnect,
          onLogout = viewModel::logoutAccount,
          onRemoveThisMachine = { showRemoveSelf = true },
          onCopyAddress = { address ->
            clipboard.setText(AnnotatedString(address))
            Toast.makeText(context, "已复制 HA 地址", Toast.LENGTH_SHORT).show()
          },
          onOpenAddress = { address ->
            try {
              context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
            } catch (e: ActivityNotFoundException) {
              Toast.makeText(context, "没有可用的浏览器", Toast.LENGTH_SHORT).show()
            }
          },
          onShowLicense = { showLicense = true },
          onShowDevices = { showDevices = true },
      )
    }
  }

  if (session != null && showDevices) {
    DeviceManagementSheet(
        overview = overview,
        selfNode = netmap?.SelfNode,
        loading = overviewLoading,
        error = overviewError,
        enabled = busy == null,
        canSetDisplayName = overview?.capabilities?.deviceDisplayName == true,
        canRenameDevice = overview?.capabilities?.deviceRename == true,
        onRefresh = viewModel::refreshOverview,
        onDismiss = { showDevices = false },
        onRemoveDevice = { device ->
          // Close the sheet first so the confirmation dialog is the only
          // interruption the user sees.
          showDevices = false
          pendingDeleteDevice = device
        },
        onEditDisplayName = { pendingDisplayNameDevice = it },
        onRenameDevice = { pendingRenameDevice = it },
    )
  }

  if (session != null) {
    error?.let { message ->
      AlertDialog(
          onDismissRequest = { viewModel.clearError() },
          title = { Text("提示") },
          text = { Text(message) },
          confirmButton = { TextButton(onClick = { viewModel.clearError() }) { Text("知道了") } },
      )
    }
  }

  pendingDisplayNameDevice?.let { device ->
    DisplayNameDialog(
        device = device,
        onDismiss = { pendingDisplayNameDevice = null },
        onSave = { displayName ->
          pendingDisplayNameDevice = null
          viewModel.setDeviceDisplayName(device.id, displayName)
        },
    )
  }

  pendingRenameDevice?.let { device ->
    RenameDeviceDialog(
        device = device,
        devices = overview?.devices.orEmpty(),
        baseDomain = overview?.baseDomain.orEmpty(),
        onDismiss = { pendingRenameDevice = null },
        onSave = { name ->
          pendingRenameDevice = null
          viewModel.renameDevice(device.id, name)
        },
    )
  }

  pendingDeleteDevice?.let { device ->
    val isSelf = device.isCurrentDevice(netmap?.SelfNode)
    ConfirmDialog(
        title = "移除设备",
        message =
            if (isSelf) {
              "“${device.label}”是当前这台手机。移除后会断开连接，下次连接需重新申请接入密钥。"
            } else {
              "从账号中移除“${device.label}”？下次连接需重新申请接入密钥。"
            },
        confirmText = "移除",
        enabled = busy == null,
        onConfirm = {
          pendingDeleteDevice = null
          viewModel.removeDevice(device)
        },
        onDismiss = { pendingDeleteDevice = null },
    )
  }

  if (showRemoveSelf) {
    ConfirmDialog(
        title = "移除本机",
        message = "移除本机会注销本机接入身份并释放一个设备名额，下次连接需重新申请接入密钥。",
        confirmText = "移除本机",
        enabled = busy == null,
        onConfirm = {
          showRemoveSelf = false
          viewModel.removeThisMachine()
        },
        onDismiss = { showRemoveSelf = false },
    )
  }

  if (showLicense) {
    val licenseText = remember {
      context.resources.openRawResource(R.raw.tailscale_license).bufferedReader().use {
        it.readText()
      }
    }
    LicenseDialog(
        text = licenseText,
        version = BuildConfig.VERSION_NAME,
        onDismiss = { showLicense = false },
    )
  }
}

@Composable
private fun LoginContent(
    modifier: Modifier,
    initialEmail: String,
    vpnState: Ipn.State,
    vpnActive: Boolean,
    busy: String?,
    error: String?,
    onLogin: (String, String) -> Unit,
    onClearError: () -> Unit,
    onDisconnect: () -> Unit,
) {
  var email by rememberSaveable { mutableStateOf(HahomeEmail.localPart(initialEmail)) }
  var suffix by rememberSaveable { mutableStateOf(HahomeEmail.suffixFor(initialEmail)) }
  var password by remember { mutableStateOf("") }
  var passwordVisible by remember { mutableStateOf(false) }
  var validationError by remember { mutableStateOf<String?>(null) }
  val passwordFocusRequester = remember { FocusRequester() }
  val canSubmit = busy == null && email.isNotBlank() && password.isNotEmpty()
  val displayedError = validationError ?: friendlyLoginError(error)

  fun submit() {
    if (busy != null) return
    val fullEmail = HahomeEmail.address(email, suffix)
    when {
      email.isBlank() || password.isEmpty() -> validationError = "请输入邮箱和密码"
      !HahomeEmail.isValid(fullEmail) -> validationError = "邮箱格式不正确"
      else -> {
        validationError = null
        onClearError()
        onLogin(fullEmail, password)
      }
    }
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize().imePadding()) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.hahome_mark),
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.size(12.dp))
        Text(
            "自由物联VPN",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
      }

      Spacer(Modifier.height(32.dp))
      Text(
          "邮箱登录",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
      )
      Spacer(Modifier.height(4.dp))
      Text(
          "使用 hahome.fun 账号",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(Modifier.height(24.dp))
      EmailField(
          value = email,
          suffix = suffix,
          onValueChange = {
            email = it
            validationError = null
            onClearError()
          },
          onSuffixChange = {
            suffix = it
            validationError = null
            onClearError()
          },
          enabled = busy == null,
          onNext = { passwordFocusRequester.requestFocus() },
          modifier = Modifier.fillMaxWidth(),
      )
      Spacer(Modifier.height(12.dp))
      PasswordField(
          value = password,
          onValueChange = {
            password = it
            validationError = null
            onClearError()
          },
          visible = passwordVisible,
          onToggleVisibility = { passwordVisible = !passwordVisible },
          enabled = busy == null,
          onDone = { if (canSubmit) submit() },
          modifier = Modifier.fillMaxWidth().focusRequester(passwordFocusRequester),
      )

      if (displayedError != null) {
        Spacer(Modifier.height(12.dp))
        ErrorBanner(displayedError)
      }

      Spacer(Modifier.height(24.dp))
      Button(
          onClick = { submit() },
          modifier = Modifier.fillMaxWidth(),
          enabled = canSubmit,
      ) {
        if (busy != null) {
          CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(Modifier.size(8.dp))
          Text("登录中…")
        } else {
          Text("登录")
        }
      }

      if (vpnActive && (vpnState == Ipn.State.Running || vpnState == Ipn.State.Starting)) {
        Spacer(Modifier.height(20.dp))
        StillConnectedCard(vpnState = vpnState, busy = busy, onDisconnect = onDisconnect)
      }
    }
  }
}

@Composable
private fun EmailField(
    value: String,
    suffix: String,
    onValueChange: (String) -> Unit,
    onSuffixChange: (String) -> Unit,
    enabled: Boolean,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val focusManager = LocalFocusManager.current
  var menuExpanded by remember { mutableStateOf(false) }

  OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      modifier = modifier,
      label = { Text("邮箱") },
      singleLine = true,
      enabled = enabled,
      keyboardOptions =
          KeyboardOptions(
              keyboardType = KeyboardType.Email,
              imeAction = ImeAction.Next,
          ),
      keyboardActions = KeyboardActions(onNext = { onNext() }),
      trailingIcon = {
        if (!value.contains('@')) {
          Box {
            Row(
                modifier =
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled) {
                          focusManager.clearFocus()
                          menuExpanded = true
                        }
                        .semantics { contentDescription = "选择邮箱后缀，当前 $suffix" }
                        .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                  suffix,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
              )
              Icon(
                  imageVector = Icons.Default.ArrowDropDown,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
              )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
              HahomeEmail.COMMON_SUFFIXES.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                      menuExpanded = false
                      onSuffixChange(option)
                    },
                )
              }
            }
          }
        }
      },
  )
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    enabled: Boolean,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
  OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      modifier = modifier,
      label = { Text("密码") },
      singleLine = true,
      enabled = enabled,
      visualTransformation =
          if (visible) VisualTransformation.None else PasswordVisualTransformation(),
      keyboardOptions =
          KeyboardOptions(
              keyboardType = KeyboardType.Password,
              imeAction = ImeAction.Done,
          ),
      keyboardActions = KeyboardActions(onDone = { onDone() }),
      trailingIcon = {
        IconButton(onClick = onToggleVisibility, enabled = enabled) {
          Icon(
              painter =
                  painterResource(
                      if (visible) R.drawable.ic_hahome_visibility_off
                      else R.drawable.ic_hahome_visibility
                  ),
              contentDescription = if (visible) "隐藏密码" else "显示密码",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
  )
}

@Composable
private fun ErrorBanner(message: String) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
  ) {
    Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
          imageVector = Icons.Default.Warning,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.size(10.dp))
      Text(
          message,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
      )
    }
  }
}

@Composable
private fun StillConnectedCard(
    vpnState: Ipn.State,
    busy: String?,
    onDisconnect: () -> Unit,
) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
            if (vpnState == Ipn.State.Starting) "VPN 正在连接" else "VPN 仍在连接",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
        )
        Text(
            "退出账号不会断开连接",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(onClick = onDisconnect, enabled = busy == null) { Text("断开") }
    }
  }
}

@Composable
private fun HomeContent(
    modifier: Modifier,
    email: String,
    vpnState: Ipn.State,
    vpnActive: Boolean,
    busy: String?,
    selfNode: Tailcfg.Node?,
    overview: HahomeVpnOverview?,
    overviewLoading: Boolean,
    overviewError: String?,
    requestConnect: () -> Unit,
    onRefreshOverview: () -> Unit,
    onDisconnect: () -> Unit,
    onLogout: () -> Unit,
    onRemoveThisMachine: () -> Unit,
    onCopyAddress: (String) -> Unit,
    onOpenAddress: (String) -> Unit,
    onShowLicense: () -> Unit,
    onShowDevices: () -> Unit,
) {
  val isBusy = busy != null
  Column(
      modifier =
          modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    HomeHeader(
        email = email,
        busy = busy,
        onShowLicense = onShowLicense,
        onRemoveThisMachine = onRemoveThisMachine,
        onLogout = onLogout,
    )
    ConnectionCard(
        vpnState = vpnState,
        vpnActive = vpnActive,
        busy = busy,
        requestConnect = requestConnect,
        onDisconnect = onDisconnect,
    )
    when {
      overview != null -> {
        DevicesCard(
            overview = overview,
            selfNode = selfNode,
            onManage = onShowDevices,
            onCopyAddress = onCopyAddress,
            onOpenAddress = onOpenAddress,
        )
      }
      overviewLoading -> LoadingCard("正在读取账号…")
      overviewError != null ->
          ErrorCard(message = overviewError, onRetry = onRefreshOverview, enabled = !isBusy)
      else -> LoadingCard("正在读取账号…")
    }
  }
}

@Composable
private fun HomeHeader(
    email: String,
    busy: String?,
    onShowLicense: () -> Unit,
    onRemoveThisMachine: () -> Unit,
    onLogout: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Image(
        painter = painterResource(R.drawable.hahome_mark),
        contentDescription = null,
        modifier = Modifier.size(40.dp),
    )
    Spacer(Modifier.size(12.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
          "自由物联VPN",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
      )
      Text(
          email,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
    }
    Box {
      IconButton(onClick = { menuExpanded = true }) {
        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = "更多操作",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      DropdownMenu(
          expanded = menuExpanded,
          onDismissRequest = { menuExpanded = false },
      ) {
        DropdownMenuItem(
            text = { Text("开源许可") },
            onClick = {
              menuExpanded = false
              onShowLicense()
            },
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("移除本机") },
            onClick = {
              menuExpanded = false
              onRemoveThisMachine()
            },
            enabled = busy == null,
        )
        DropdownMenuItem(
            text = { Text("退出账号") },
            onClick = {
              menuExpanded = false
              onLogout()
            },
            enabled = busy == null,
        )
      }
    }
  }
}

@Composable
private fun ConnectionCard(
    vpnState: Ipn.State,
    vpnActive: Boolean,
    busy: String?,
    requestConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
  val isBusy = busy != null
  val isConnected = vpnState == Ipn.State.Running && vpnActive
  val transitioning = vpnState == Ipn.State.Starting || vpnState == Ipn.State.Stopping
  val statusLabel = if (vpnState == Ipn.State.Running && !vpnActive) "未连接" else stateLabel(vpnState)
  val statusColor =
      when {
        isConnected -> MaterialTheme.colorScheme.success
        vpnState == Ipn.State.Running -> MaterialTheme.colorScheme.onSurfaceVariant
        vpnState == Ipn.State.Starting || vpnState == Ipn.State.Stopping ->
            MaterialTheme.colorScheme.warning
        vpnState == Ipn.State.NeedsMachineAuth || vpnState == Ipn.State.InUseOtherUser ->
            MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
      }
  val containerColor =
      when {
        isConnected ->
            lerp(
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.success,
                0.18f,
            )
        vpnState == Ipn.State.NeedsMachineAuth || vpnState == Ipn.State.InUseOtherUser ->
            lerp(
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.error,
                0.10f,
            )
        else ->
            lerp(
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.primary,
                0.10f,
            )
      }

  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = containerColor),
  ) {
    Column(
        modifier = Modifier.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(statusColor))
        Spacer(Modifier.size(10.dp))
        Text(
            statusLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
      }

      if (busy != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(Modifier.size(8.dp))
          Text(
              busy,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      when (vpnState) {
        Ipn.State.NeedsMachineAuth ->
            Text(
                "需要管理员批准，请在 hahome 面板中确认。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        Ipn.State.InUseOtherUser ->
            Text(
                "当前 VPN 被其他应用占用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        else -> {}
      }

      if (isConnected) {
        OutlinedButton(
            onClick = onDisconnect,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isBusy,
            colors =
                ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
            border =
                BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.success.copy(alpha = 0.5f),
                ),
        ) {
          Text("断开连接")
        }
      } else {
        Button(
            onClick = requestConnect,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isBusy && !transitioning,
        ) {
          Text("一键连接")
        }
      }
    }
  }
}

@Composable
private fun DevicesCard(
    overview: HahomeVpnOverview,
    selfNode: Tailcfg.Node?,
    onManage: () -> Unit,
    onCopyAddress: (String) -> Unit,
    onOpenAddress: (String) -> Unit,
) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(modifier = Modifier.fillMaxWidth().padding(18.dp)) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            "设备 ${overview.deviceCount}/${overview.maxDevices}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onManage) { Text("管理") }
      }
      if (overview.devices.isEmpty()) {
        Text(
            "暂无设备",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        overview.devices.forEachIndexed { index, device ->
          if (index > 0) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
          }
          HomeDeviceRow(
              device = device,
              isCurrent = device.isCurrentDevice(selfNode),
              onCopyAddress = onCopyAddress,
              onOpenAddress = onOpenAddress,
          )
        }
      }
    }
  }
}

@Composable
private fun HomeDeviceRow(
    device: HahomeVpnDevice,
    isCurrent: Boolean,
    onCopyAddress: (String) -> Unit,
    onOpenAddress: (String) -> Unit,
) {
  Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
  ) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      DeviceStatusDot(device.online)
      Spacer(Modifier.size(10.dp))
      Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            device.label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (device.isHa) {
          Tag("HA")
        }
        if (isCurrent) {
          Tag("本机")
        }
      }
      Spacer(Modifier.size(8.dp))
      Text(
          if (device.online) "在线" else "离线",
          style = MaterialTheme.typography.labelSmall,
          color =
              if (device.online) MaterialTheme.colorScheme.success
              else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (device.isHa && device.fqdn.isNotBlank()) {
      val address = haAddress(device.fqdn)
      Row(
          modifier = Modifier.fillMaxWidth().padding(start = 18.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
            modifier =
                Modifier.weight(1f).heightIn(min = 40.dp).clickable(
                    onClickLabel = "打开 ${device.label}"
                ) {
                  onOpenAddress(address)
                },
            contentAlignment = Alignment.CenterStart,
        ) {
          Text(
              device.fqdn,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = { onCopyAddress(address) }) {
          Icon(
              painter = painterResource(R.drawable.ic_hahome_copy),
              contentDescription = "复制 ${device.fqdn} 的地址",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeviceManagementSheet(
    overview: HahomeVpnOverview?,
    selfNode: Tailcfg.Node?,
    loading: Boolean,
    error: String?,
    enabled: Boolean,
    canSetDisplayName: Boolean,
    canRenameDevice: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onRemoveDevice: (HahomeVpnDevice) -> Unit,
    onEditDisplayName: (HahomeVpnDevice) -> Unit,
    onRenameDevice: (HahomeVpnDevice) -> Unit,
) {
  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  ) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
              "设备管理",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.SemiBold,
          )
          Text(
              if (overview != null) {
                "${overview.deviceCount}/${overview.maxDevices} 个设备"
              } else {
                "账号设备"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (loading) {
          CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
          IconButton(onClick = onRefresh, enabled = enabled) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "刷新设备",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        IconButton(onClick = onDismiss) {
          Icon(
              imageVector = Icons.Default.Close,
              contentDescription = "关闭",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (error != null) {
        Spacer(Modifier.height(8.dp))
        ErrorBanner(error)
      }

      val devices = overview?.devices.orEmpty()
      if (devices.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        devices.forEachIndexed { index, device ->
          if (index > 0) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
          }
          DeviceRow(
              device = device,
              isCurrent = device.isCurrentDevice(selfNode),
              enabled = enabled,
              canSetDisplayName = canSetDisplayName,
              canRenameDevice = canRenameDevice,
              onEditDisplayName = { onEditDisplayName(device) },
              onRenameDevice = { onRenameDevice(device) },
              onRemove = { onRemoveDevice(device) },
          )
        }
      } else if (!loading && error == null) {
        Spacer(Modifier.height(16.dp))
        Text(
            "暂无设备",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun DeviceRow(
    device: HahomeVpnDevice,
    isCurrent: Boolean,
    enabled: Boolean,
    canSetDisplayName: Boolean,
    canRenameDevice: Boolean,
    onEditDisplayName: () -> Unit,
    onRenameDevice: () -> Unit,
    onRemove: () -> Unit,
) {
  var menuExpanded by remember { mutableStateOf(false) }
  Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        DeviceStatusDot(device.online)
        Spacer(Modifier.size(8.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
              device.label,
              style = MaterialTheme.typography.bodyLarge,
              fontWeight = FontWeight.Medium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
          )
          if (device.isHa) {
            Tag("HA")
          }
          if (isCurrent) {
            Tag("本机")
          }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            if (device.online) "在线" else "离线",
            style = MaterialTheme.typography.labelSmall,
            color =
                if (device.online) MaterialTheme.colorScheme.success
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (device.fqdn.isNotBlank()) {
        Spacer(Modifier.height(2.dp))
        Text(
            device.fqdn,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp),
        )
      }
    }
    Box {
      IconButton(onClick = { menuExpanded = true }, enabled = enabled) {
        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = "${device.label} 的更多操作",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      DropdownMenu(
          expanded = menuExpanded,
          onDismissRequest = { menuExpanded = false },
      ) {
        if (canSetDisplayName) {
          DropdownMenuItem(
              text = { Text("编辑显示名") },
              onClick = {
                menuExpanded = false
                onEditDisplayName()
              },
              enabled = enabled,
          )
        }
        if (canRenameDevice) {
          DropdownMenuItem(
              text = { Text("改地址") },
              onClick = {
                menuExpanded = false
                onRenameDevice()
              },
              enabled = enabled,
          )
        }
        if (canSetDisplayName || canRenameDevice) {
          HorizontalDivider()
        }
        DropdownMenuItem(
            text = {
              Text(
                  "移除设备",
                  color =
                      if (enabled) MaterialTheme.colorScheme.error
                      else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            },
            onClick = {
              menuExpanded = false
              onRemove()
            },
            enabled = enabled,
        )
      }
    }
  }
}

@Composable
private fun DeviceStatusDot(online: Boolean) {
  Box(
      modifier =
          Modifier.size(8.dp)
              .clip(CircleShape)
              .background(
                  if (online) MaterialTheme.colorScheme.success
                  else MaterialTheme.colorScheme.onSurfaceVariant
              )
  )
}

@Composable
private fun DisplayNameDialog(
    device: HahomeVpnDevice,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
  var value by remember(device.id) { mutableStateOf(device.displayName) }
  var error by remember(device.id) { mutableStateOf<String?>(null) }
  val trimmed = value.trim()
  val current = device.displayName.trim()

  fun save() {
    val validation = HahomeDeviceNames.displayNameError(value)
    if (validation != null) {
      error = validation
      return
    }
    if (trimmed == current) {
      onDismiss()
    } else {
      onSave(trimmed)
    }
  }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("编辑显示名") },
      text = {
        OutlinedTextField(
            value = value,
            onValueChange = {
              value = it
              error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("显示名") },
            singleLine = true,
            isError = error != null,
            supportingText = {
              Text(
                  error ?: "最多 32 个字符，留空恢复默认显示名；不改变访问地址",
                  color =
                      if (error != null) MaterialTheme.colorScheme.error
                      else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
      },
      confirmButton = { TextButton(onClick = { save() }) { Text("保存") } },
      dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@Composable
private fun RenameDeviceDialog(
    device: HahomeVpnDevice,
    devices: List<HahomeVpnDevice>,
    baseDomain: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
  var value by remember(device.id) { mutableStateOf(device.name) }
  var error by remember(device.id) { mutableStateOf<String?>(null) }
  val normalized = HahomeDeviceNames.normalizeDnsName(value)
  val current = HahomeDeviceNames.normalizeDnsName(device.name)

  fun save() {
    val validation = HahomeDeviceNames.dnsNameError(normalized)
    if (validation != null) {
      error = validation
      return
    }
    if (
        devices.any {
          it.id != device.id && HahomeDeviceNames.normalizeDnsName(it.name) == normalized
        }
    ) {
      error = "该 MagicDNS 名称已被占用，请换一个"
      return
    }
    if (normalized == current) {
      onDismiss()
    } else {
      onSave(normalized)
    }
  }

  val help = buildString {
    append("仅小写字母、数字和连字符，最多 32 位")
    if (baseDomain.isNotBlank()) {
      append("；保存后访问地址变为 $normalized.$baseDomain")
    } else {
      append("；保存会改变访问地址")
    }
  }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("改地址") },
      text = {
        OutlinedTextField(
            value = value,
            onValueChange = {
              value = it
              error = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("MagicDNS 主机名") },
            singleLine = true,
            isError = error != null,
            supportingText = {
              Text(
                  error ?: help,
                  color =
                      if (error != null) MaterialTheme.colorScheme.error
                      else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
      },
      confirmButton = { TextButton(onClick = { save() }) { Text("保存") } },
      dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@Composable
private fun Tag(text: String) {
  Box(
      modifier =
          Modifier.padding(start = 6.dp)
              .clip(RoundedCornerShape(4.dp))
              .background(MaterialTheme.colorScheme.primaryContainer)
              .padding(horizontal = 5.dp, vertical = 1.dp)
  ) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
  }
}

@Composable
private fun LoadingCard(message: String) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Row(
        modifier = Modifier.padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
      Spacer(Modifier.size(12.dp))
      Text(message, style = MaterialTheme.typography.bodySmall)
    }
  }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit, enabled: Boolean) {
  Card(
      modifier = Modifier.fillMaxWidth(),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Text(
          "读取账号信息失败",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.error,
      )
      Spacer(Modifier.height(4.dp))
      Text(message, style = MaterialTheme.typography.bodySmall)
      Spacer(Modifier.height(6.dp))
      TextButton(onClick = onRetry, enabled = enabled) { Text("重试") }
    }
  }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text(title) },
      text = { Text(message) },
      confirmButton = {
        TextButton(onClick = onConfirm, enabled = enabled) {
          Text(confirmText, color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
  )
}

@Composable
private fun LicenseDialog(
    text: String,
    version: String,
    onDismiss: () -> Unit,
) {
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("开源许可") },
      text = {
        Column(modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
          Text(
              "自由物联VPN v$version",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(Modifier.height(8.dp))
          Text(text, style = MaterialTheme.typography.bodySmall)
        }
      },
      confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
  )
}

/** Text for the backend connection state, used in status messages. */
private fun stateLabel(state: Ipn.State): String =
    when (state) {
      Ipn.State.NoState -> "准备中"
      Ipn.State.InUseOtherUser -> "被占用"
      Ipn.State.NeedsLogin -> "未连接"
      Ipn.State.NeedsMachineAuth -> "待批准"
      Ipn.State.Stopped -> "未连接"
      Ipn.State.Starting -> "正在连接"
      Ipn.State.Running -> "已连接"
      Ipn.State.Stopping -> "正在断开"
    }

private fun haAddress(host: String): String = "http://${host.trimEnd('.')}:${HahomeConfig.HA_PORT}"

private fun friendlyLoginError(message: String?): String? {
  if (message.isNullOrBlank()) return null
  val lower = message.lowercase()
  return if (
      lower.contains("密码错误") ||
          lower.contains("邮箱或密码") ||
          lower.contains("用户名或密码") ||
          lower.contains("invalid credentials")
  ) {
    "邮箱或密码错误，请检查后重试"
  } else {
    message
  }
}
