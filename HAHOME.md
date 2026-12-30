# 自由物联VPN Android 客户端（hahome fork）

本仓库是 [tailscale/tailscale-android](https://github.com/tailscale/tailscale-android) 的
hahome 定制分支。目标与 Windows 上位机
`E:\github_back\上位机\内网穿透` 对齐：用户只需要登录 hahome.fun 账号，就能一键接入
hahome 的 Headscale 网络，访问家里的 Home Assistant。

- 底层 WireGuard / Noise / DERP / MagicDNS 全部复用上游 Go 引擎，未重写网络协议。
- 新界面只保留 hahome 用户需要的部分：登录、一键连接/断开、设备列表、
  HA 地址复制/打开、设备管理（编辑显示名/改地址/移除）、移除本机。
- 登录页按邮箱账号设计：可只输入邮箱前缀并从常用域名中选择，也可直接输入完整
  邮箱；支持密码显示/隐藏，并记住上次登录邮箱（不保存密码）。
- 主页不再单独放 HA 地址卡片：地址直接显示在设备列表中每个 HA 设备行内，
  点地址可打开，右侧复制图标可复制；设备卡片最多列出 5 台设备及其在线状态。
- 设备卡片右上角的“管理”打开底部弹层，可刷新、移除设备，并修改设备显示名或
  MagicDNS 地址（以服务端返回 `capabilities` 为准）。修改 MagicDNS 会改变访问地址。
- 连接卡片按真实状态着色：已连接为浅绿色、未连接为浅蓝色；只有 Tailscale 后端
  `Running` 且 Android VPN 服务实际激活时才显示“已连接”。应用更新后若系统没有
  自动恢复 VPN 服务，会如实显示“未连接”，点“一键连接”会重新拉起服务。
- 控制面固定为 `https://headscale.hahome.fun`，账号接口固定为
  `https://hahome.fun`；可在
  [`HahomeConfig.kt`](android/src/main/java/com/tailscale/ipn/ui/hahome/HahomeConfig.kt)
  修改。
- 应用 ID：`com.hahome.vpn`；应用名：`自由物联VPN`。

## 用户流程

```
安装 APK
  └─ 登录 hahome 账号（POST /user/login）
       └─ 拉取 /vpn/status，必要时 /vpn/enable
            └─ 首次连接：POST /vpn/device-key 取一次性 key
                 └─ Tailscale 客户端 --login-server=Headscale + --authkey=key
                      └─ 启动 Android VpnService，建立 tailnet 连接
                           └─ 显示/复制每个 HA 的 http://ha-xxx.tail.hahome.fun:8123
```

- **断开 = 停止 VPN**，不会注销节点，也不会消耗新的接入密钥。
- **移除本机 = 注销本机接入身份**，释放设备名额；下次连接才重新申请 key。
- 首次注册成功后会在本地记录“已注册”。后端重启过程中短暂的
  `NeedsLogin -> Starting -> Running` 不会被误判成需要新 key；只有在
  `NeedsLogin` 持续 15 秒（与 Windows 端一致）才申请新 key。
- 设备上限由服务端控制（当前 5 台，HA 也算 1 台）。账号下最多只有 5 个设备时，
  仍然可以正常断开/重连。
- 登录 token 保存在 `EncryptedSharedPreferences`，不保存密码，也不保存一次性 key。

## 与 Windows 上位机的关系

| | Windows 端 | Android 端 |
| --- | --- | --- |
| 控制面 | Headscale `headscale.hahome.fun` | 相同 |
| 账号/设备 API | `hahome.fun` `/user/*` `/vpn/*` | 相同 |
| 引擎 | 官方 `tailscaled.exe` 1.102.3 | 上游 Android 客户端 Go 引擎 |
| 注册方式 | `tailscale up --login-server --authkey` | 同一个 API 的 auth key，经 Android 引擎注册 |
| key 纪律 | down 不 logout；移除才 logout | 相同 |

## 引擎版本与兼容性（重要）

本分支基于上游 **`release-branch/1.104`**，引擎为 **Tailscale 1.104.7**，
Go 版本见 `go.mod` / `go.toolchain.rev`。

不要直接把 Android 客户端升级到当前上游 `main`（1.107.0-pre）或
`release-branch/1.106`：hahome 线上 Headscale 是 **0.29.3**，而 Headscale
从 **0.29.8** 才开始为 Tailscale v1.106+ 做 peer capability version 兼容
（参见 Headscale CHANGELOG：“Peers now carry their own capability version…
Tailscale v1.106 and newer use it…”）。在 Headscale 仍为 0.29.3 时：

- 先用 **1.102.x/1.104.x** 的客户端引擎；
- 如果后续要升到 1.106+，先把 Headscale 升到至少 0.29.8，再切到更新的
  tailscale/tailscale-android 分支；
- Android 端 1.104.7 与 Windows 端 1.102.3 同属 1.10x 线，且低于 1.106
  的兼容性分界点，可以与 0.29.3 控制面共存。

DERP 中继仍由 Headscale 下发的 DERP map 决定。hahome 线上已配置自建 DERP，
客户端不需要也不能单独改 DERP；这是服务端配置。

## 代码结构

主要改动：

- `ui/hahome/HahomeConfig.kt`：账号 API、Headscale、HA 端口等常量。
- `ui/hahome/HahomeApi.kt`：`/user/login`、`/frp/refresh-token`、
  `/vpn/status`、`/vpn/enable`、`/vpn/device-key`、`/vpn/device/{id}`
  的 HTTP 客户端（`HttpURLConnection` + kotlinx.serialization）。
- `ui/hahome/HahomeModels.kt`：会话、VPN 总览、设备、设备 key 模型；
  对服务端字符串形态的 `id`（headscale 0.29 返回 string）做了兼容。
- `ui/hahome/HahomeRepository.kt`：会话持久化、401 后单次 refresh token 重试
  （并发刷新用 Mutex 串行化）。
- `ui/hahome/HahomeStore.kt`：加密保存 token；普通 SharedPreferences 存
  “本机是否注册过”的标记。
- `ui/hahome/HahomeViewModel.kt`：登录、连接/断开状态机、防烧 key 逻辑、
  设备增删、移除本机。它继承上游 `IpnViewModel`，通过
  `login(maskedPrefs = { ControlURL = hahome }, authKey = key)` 接入官方引擎。
- `ui/hahome/HahomeView.kt`：Compose 页面（登录、连接、HA 地址、设备列表）。
- `MainActivity.kt`：启动路由改为 `hahome`；不再自动进入 Tailscale
  欢迎页；屏蔽 Tailscale 交互式登录 URL 的浏览器跳转。
- 资源：应用名/图标/通知图标替换为 hahome 版本；内置 BSD-3-Clause 许可文本。

上游业务逻辑（Tailscale 引擎、VPNService、多设备/账号支持等）保持未删除，
只是主入口不再暴露。仍可通过上游已有的深度链接进入原始界面做诊断；
如果需要彻底移除请另行做产品裁剪。

## 构建

### 环境

- JDK 21（执行 Gradle）
- Android SDK：`platforms;android-36`、`build-tools;36.0.0`、
  `platform-tools`、`ndk;23.1.7779620`
- Go：不要自行安装，Makefile 会通过 `tool/go` 下载 Tailscale 固定的
  toolchain（本分支为 Go 1.27.4 的 Tailscale fork）
- 首次构建需要访问 GitHub、goproxy.cn、Maven 仓库；网络受限时给 Gradle 配代理

`make androidsdk` 可安装 Android SDK 组件，`ANDROID_HOME`/`ANDROID_SDK_ROOT`
指向 SDK 根目录。

### 147 构建机（本次实际使用的路径）

147 上已安装 OpenJDK 21 和 Android SDK（`/home/flyice/android-sdk`）。
由于 147 的 Gradle 需要走 clash，构建时给 Java 设置代理：

```bash
cd /home/flyice/item/hahome-vpn-android-104

export ANDROID_HOME=/home/flyice/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export GOPROXY=https://goproxy.cn,direct
export JAVA_TOOL_OPTIONS="-Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890 -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890"

make tailscale-debug
```

本机曾遇到 `services.gradle.org` 10 秒超时和 GitHub toolchain 下载卡住，
所以：

- Go toolchain 首次下载不稳定时，可从
  `https://github.com/tailscale/go/releases/download/build-<rev>/linux-amd64.tar.gz`
  经代理下载，解压到 `/root/.cache/tailscale-go`，并把 `<rev>` 写入
  `/root/.cache/tailscale-go.extracted`（本次使用 `go.toolchain.rev` 的
  `1635316a95598e9fe1bff7267604daa94aa1c8ec`）。
- Gradle wrapper 下载需要给 Java 配代理（见上）。

**版本戳陷阱（真机实锤）**：如果 `make version` 因网络失败，shell 重定向会
留下一个 0 字节的 `tailscale.version`；下次 `make` 看到文件已存在会跳过生成，
AAR 里就没有 `version.longStamp`。这种 APK 在真机上启动后会由 Go 引擎抛出
`panic: malformed version.Long value "1.104.7-ERR-BuildInfo"` 并 SIGABRT。
出现这种情况时先 `rm -f tailscale.version`，重新 `make version`，确认
`VERSION_LONG` 有值（例如 `1.104.7-tfb3b9b296-g226f029a3`）后再构建。

构建产物：

```
tailscale-debug.apk    # 仓库根目录，debug 签名，可直接 adb install
```

### 通用方式

```bash
# 在 Linux/macOS（或带 make/bash 的环境）
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
make androidsdk
make tailscale-debug
```

Windows + Android Studio 也可以打开 `android/` 构建，但本仓库的 Go 工具链由
`tool/go` 脚本驱动（官方脚本目前不直接支持 Windows 主机），因此最稳妥仍是
在 Linux 构建机产出 APK。

## 安装测试

```bash
adb install -r tailscale-debug.apk
adb shell am start -n com.hahome.vpn/com.tailscale.ipn.MainActivity
```

测试清单：

1. 打开 App，使用 hahome 账号登录；错误密码/断网应给出明确提示。
2. 首次进入首页点“一键连接”；允许 Android VPN 权限后应自动完成
   `/vpn/device-key` → 控制面注册 → 连接。
3. 覆盖安装后重新打开：若 Android VPN 服务没有恢复，卡片应显示浅蓝色
   “未连接”而不是误报“已连接”；点“一键连接”应能重新建立连接。已连接时卡片
   应为浅绿色，且系统状态栏有 VPN 图标。
4. 回到主页，确认设备列表中每个 HA 设备行内显示
   `http://<ha节点>.tail.hahome.fun:8123`，且复制/打开可用。
5. 点设备卡片右上角“管理”，确认每个设备右侧的菜单可以编辑显示名、改地址、
   移除设备；保存显示名后列表刷新且访问地址不变，改地址后 URL 同步更新。
6. 断开 VPN，再重新连接；服务端设备数不应增加。
7. “移除本机”后再次连接，应申请新的 key；设备数按服务端规则变化。
8. 杀掉 App/重启手机后再打开，应保留登录态并能恢复连接；
   检查通知栏 VPN 状态和退出账号后本机 VPN 是否仍可断开。

## 已知限制与后续

- 当前产物是 **debug APK**，使用 Android debug 签名。正式分发前需要生成
  自己的发布 keystore，并为 release 构建配置签名；不要用 debug 签名发版。
- 没有做应用内自动更新、开机自启/常驻策略；Android 可在系统设置里把本 App
  设为“始终开启的 VPN”实现系统级自动重连。
- 应用自己不会在后台强行重新开启 VPN；覆盖安装或系统回收服务后，如果 Android
  没有自动恢复 VPN 服务，需要点一次“一键连接”。界面会显示“未连接”而不是误报。
- 账号有多个 HA 节点时，每个 HA 设备行都会展示自己的地址；设备列表最多 5 台。
- 设备改名是否可用以服务端 `capabilities.device_rename` 和
  `capabilities.device_display_name` 为准；未实现多账号切换、IP 复制等更细的
  桌面面板功能。
- UI 文案为中文；未清理的上游设置/诊断页仍有英文和 Tailscale 字样，
  但它们不在主路径上。

## 许可与商标

上游 `tailscale-android` 和本次修改按 **BSD-3-Clause** 发布；`LICENSE` 与
`PATENTS` 保留在仓库中，App 内“开源许可”可查看。`Tailscale` 是 Tailscale Inc.
的商标，本分支不能代表 Tailscale 或使用其名称/标识做背书；应用名、图标、包名
已改为自由物联/hahome。
