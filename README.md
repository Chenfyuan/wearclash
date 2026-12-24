<div align="center">

<img src="screenshots/app-icon.png" width="120" alt="WearClash icon">

# WearClash

**Wear OS 手表上的 mihomo 代理客户端**

[![Build](https://github.com/Chenfyuan/wearclash/actions/workflows/build.yml/badge.svg)](https://github.com/Chenfyuan/wearclash/actions/workflows/build.yml)
![Wear OS 3+](https://img.shields.io/badge/Wear%20OS-3%2B-4285F4)
![ABI](https://img.shields.io/badge/ABI-armeabi--v7a%20%7C%20arm64--v8a-555)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

</div>

WearClash 是专门给 Wear OS 手表做的代理客户端。内核用 [mihomo](https://github.com/MetaCubeX/mihomo)（Clash Meta），
界面按圆形小屏重新设计，只保留手表上真正用得到的几样：开关、选节点、测延迟、导入订阅。

> 本项目与 FlClash、mihomo 官方没有关系，名称和图标是原创的。

![界面一览](screenshots/00-全部界面一览.png)

<sub>上图是用 Paparazzi 在电脑上渲染的界面（假数据），不是真机截图。</sub>

## 功能

- **一键开关**：应用首页的开关，加上表盘磁贴上的按钮。
- **选节点**：列出配置里的代理组；手动选择组可以点选节点，自动测速 / 故障转移组显示当前节点。选择会记住，下次启动还是它。
- **测延迟**：在组里点一下才测，同时最多 4 个、单个 5 秒超时，不在后台定时测速。
- **导入订阅**
  - 扫码：手表连 Wi‑Fi 时显示二维码，手机（同一 Wi‑Fi）扫码打开网页，粘贴订阅链接或 YAML 提交，手表自己下载并校验。地址里带随机口令，离开导入页就关闭。
  - 手表输入：直接在手表上用键盘或语音输入订阅链接。
  - 有订阅链接时首页可以一键更新。
- **省电**：启动时强制关掉本地监听端口、外部控制接口（external-controller）、进程查找和 IPv6，日志降到 warning；界面只在亮屏且停在首页时每 3 秒读一次流量；磁贴只在状态变化时刷新。

## 安装

1. 到 [Releases](https://github.com/Chenfyuan/wearclash/releases) 下载 APK（每次推到 main 的构建在 [Actions](https://github.com/Chenfyuan/wearclash/actions/workflows/build.yml) 的 Artifacts 里）。有三个包，**不确定就下 `universal`**：

   | 文件 | 适用 | 大小 |
   |---|---|---|
   | `wearclash-*-universal.apk` | 所有手表（两种内核都带） | 约 50 MB |
   | `wearclash-*-armeabi-v7a.apk` | 跑 32 位系统的手表（很多 Wear OS 表虽然是 64 位芯片，系统却是 32 位） | 约 27 MB |
   | `wearclash-*-arm64-v8a.apk` | 跑 64 位系统的手表 | 约 27 MB |

   查手表是哪种：连上 adb 后运行 `adb shell getprop ro.product.cpu.abilist`，结果里有 `arm64-v8a` 就能用 64 位包，只有 `armeabi-v7a,armeabi` 就用 32 位包。
2. 手表打开开发者选项：**设置 → 系统 → 关于 → 版本信息**，连点「版本号」7 次；然后在 **开发者选项** 里打开「ADB 调试」和「无线调试」。
3. 电脑上（需要 [platform-tools](https://developer.android.com/tools/releases/platform-tools)）：

   ```bash
   adb pair 手表IP:配对端口          # 输入手表「使用配对码配对设备」里显示的配对码
   adb connect 手表IP:无线调试端口     # 「无线调试」主页面上的端口，和配对端口不同
   adb install -r wearclash-0.1.1-universal.apk      # 换成你下载的文件名
   ```

   老一些的 Wear OS 3 手表没有配对码，直接 `adb connect 手表IP:5555`，手表上点允许。

4. 在手表应用列表里打开 **WearClash**，导入订阅，第一次开代理时允许 VPN 授权。
   想加磁贴：长按表盘或在磁贴页最右边点「+」，添加「WearClash 开关」。

## 工作原理

| 部分 | 做法 |
|---|---|
| 内核 | mihomo（Go），`core/` 是一层薄封装，用 gomobile 编成 AAR（armeabi-v7a 和 arm64-v8a 两种） |
| 接管流量 | Android `VpnService` 建 tun（198.18.0.1/30），把 fd 交给 mihomo 的 gvisor 协议栈 |
| DNS | 系统 DNS 指向 198.18.0.2，被 mihomo 劫持成 fake-ip，规则里能按域名分流 |
| 防回环 | 应用自己被排除在 VPN 外（`addDisallowedApplication`），内核连代理服务器、下载订阅都直接走手表网络 |
| 界面 | Compose for Wear OS、Tiles（ProtoLayout） |

## 从源码编译

需要 JDK 17、Android SDK 35、NDK 27、Go（版本见 `core/go.mod`）。

```bash
export ANDROID_HOME=~/Android/Sdk
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
./scripts/build-core.sh            # 编出 app/libs/core.aar
./gradlew :app:assembleDebug       # 调试包
./gradlew :app:assembleRelease     # 正式包（见下面「签名」）
```

### 测试

```bash
cd core
go test -tags with_gvisor ./...                      # 解析、选节点、测速
sudo go test -tags "with_gvisor tuntest" -v .        # Linux 上开真 tun，模拟 Android 交 fd
```

`tuntest` 会验证：TCP 经 tun 进 mihomo 再转给代理；发到 198.18.0.2 的 DNS 被劫持成 fake-ip；
用 fake-ip 访问时代理收到原域名；反复开关时 fd 被正确关闭；fd 无效时错误能报给界面。

### 界面截图（不用模拟器）

```bash
./gradlew :app:recordPaparazziDebug -Pscreenshots
python3 scripts/export-screenshots.py app/src/test/snapshots screenshots   # 需要 Pillow
```

## 签名与自动打包

`.github/workflows/build.yml` 在每次推送到 `main`、提 PR 和手动触发时：跑 Go 测试 → 编 mihomo 内核 → 打 R8 压缩过的正式包，
APK 和 `SHA256SUMS.txt` 作为运行的 Artifacts 保留 30 天。推送 `v*` 标签时还会自动建同名 Release 并挂上 APK。

正式包的签名密钥只放在仓库的 Actions Secrets 里，不进代码库。没配 Secrets 时会打出 `-unsigned.apk`（不能直接安装）。

### 配置签名（只需一次）

最省事的办法：在自己电脑上（装好 [GitHub CLI](https://cli.github.com) 并 `gh auth login`，有 JDK 的 `keytool`）运行

```bash
git clone https://github.com/Chenfyuan/wearclash && cd wearclash
./scripts/setup-signing.sh
```

脚本会让你在终端里设一个密码，生成 `~/wearclash-release.jks`，把四个 Secrets 写进仓库，最后可以顺手触发一次打包。
密码不保存、不打印，签名私钥只以加密 Secret 的形式上传。**请备份好 keystore 和密码**，丢了以后就没法给已安装的版本升级。

也可以手动配置：

1. 生成 keystore：

   ```bash
   keytool -genkeypair -v -keystore wearclash-release.jks -storetype PKCS12 -alias wearclash \
     -keyalg RSA -keysize 4096 -validity 10000
   ```

2. 转成 base64：`base64 < wearclash-release.jks | tr -d '\n' > keystore.b64`

3. 打开仓库 **Settings → Secrets and variables → Actions → New repository secret**，添加四个：

   | 名称 | 内容 |
   |---|---|
   | `WEARCLASH_KEYSTORE_BASE64` | `keystore.b64` 文件的全部内容 |
   | `WEARCLASH_KEYSTORE_PASSWORD` | keystore 密码 |
   | `WEARCLASH_KEY_ALIAS` | `wearclash` |
   | `WEARCLASH_KEY_PASSWORD` | 和 keystore 密码相同（PKCS12 格式） |

4. 到 Actions 里手动运行一次 Build，产物就是签好名的 `wearclash-*-{universal,armeabi-v7a,arm64-v8a}.apk`。

本地打签名包：设置环境变量 `WEARCLASH_KEYSTORE_FILE`（keystore 路径）和上面三个密码变量后运行 `./gradlew :app:assembleRelease`。

## 现在的限制

- 还没在真手表上长时间跑过，欢迎提 Issue 反馈机型和问题。
- 只支持 ARM 手表（armeabi-v7a / arm64-v8a），不支持 x86 模拟器。
- 订阅必须是 Clash / mihomo 的 YAML 格式；`vmess://`、`ss://` 链接或 base64 列表还不支持。下载时 User-Agent 带 `clash.meta`，多数机场会因此返回 Clash 格式。
- 配置里有 `GEOIP` 规则时，第一次导入会从 GitHub 下载 GeoIP 数据库，手表连不上 GitHub 会导入失败。
- 扫码导入要求手机和手表在同一个 Wi‑Fi；手表走手机蓝牙上网时请用「在手表上输入链接」。
- 只支持一份配置，只走 IPv4；没有规则、日志、连接列表页面。
- 多数时候手表通过手机蓝牙上网，那种情况在手机上开代理就够了。WearClash 主要对带 LTE、或常连 Wi‑Fi 的手表有用。

## 计划

- 手机伴侣 App：在手机上导入订阅，通过 Wear Data Layer 推到手表。
- 支持更多订阅格式。
- 表盘复杂功能（complication）显示连接状态。

## 目录

```
core/                     Go：mihomo 封装（core.go）和测试
app/src/main/kotlin/io/github/wearclash/
  vpn/                    ClashVpnService（建 tun、交 fd）、CoreState
  profile/                ProfileStore（下载 / 校验 / 保存配置）、ImportServer（局域网导入网页）
  tile/                   表盘磁贴
  ui/                     Screens.kt（只画界面）、WearClashUi.kt（接状态）、ToggleActivity
app/src/test/             Paparazzi 截图测试
scripts/build-core.sh     用 gomobile 编内核
scripts/setup-signing.sh  一次性配置正式包签名
scripts/export-screenshots.py   整理截图
.github/workflows/        自动测试和打包
```

## 许可证

[GPL-3.0](LICENSE)。

- 内核 mihomo 以 GPL-3.0 发布，本应用把它编进了 APK，所以整个应用同样以 GPL-3.0 提供源码。分发 APK 时请同时提供源码。
- FlClash 也是 GPL-3.0；本项目参考了「mihomo + Android VpnService」的思路，没有使用它的代码。
- 其他依赖：AndroidX / Wear Compose / Tiles（Apache-2.0）、ZXing core（Apache-2.0）、gomobile（BSD-3-Clause）。
