<div align="center">

<img src="website/public/icon.png" width="96" height="96" alt="七天应用图标" />

<h1>七天 · 7days-car</h1>

<p>
  <strong>开源 Android 车机融合桌面、无线 CarPlay 接收端与多声道空间音频客户端</strong>
</p>

<p>
  <a href="https://7days.6di.top">
    <img src="https://img.shields.io/badge/Website-7days.6di.top-2563EB?style=flat-square&logo=cloudflare&logoColor=white" alt="Website" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPLv3-0EA5E9?style=flat-square" alt="License: GPLv3" />
  </a>
  <img src="https://img.shields.io/badge/Android-10%2B%20(arm64--v8a)-10B981?style=flat-square&logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/Stack-Kotlin%20%7C%20Compose%20%7C%20C11%20NDK-334155?style=flat-square" alt="Tech Stack" />
  <img src="https://img.shields.io/badge/Version-v2.3.8-1E293B?style=flat-square" alt="Version" />
</p>

<p>
  <a href="https://7days.6di.top">官方网站与下载</a> ·
  <a href="#适用车型与重要说明">实测范围与授权说明</a> ·
  <a href="#核心功能">核心功能</a> ·
  <a href="#无线-carplay-双总线音频架构">CarPlay 音频增强</a> ·
  <a href="#构建与本地配置">构建指南</a> ·
  <a href="#开源协议与免责声明">GPLv3 协议</a>
</p>

</div>

---

## 适用车型与重要说明

> [!IMPORTANT]
> **1. 实车测试范围**：本项目**目前仅在 2023 款领克 08（不加包版本）上完成实车测试**。其他年款、加包配置或其他 Flyme Auto / 吉利系车型暂未进行实车验证，音频总线映射、硬件节点或 HUD 协议可能存在差异。
>
> **2. CarPlay 苹果硬件授权说明**：本项目的无线 CarPlay 接收端**直接使用车辆出厂自带的苹果官方 MFi 硬件认证芯片（即原车本身的苹果授权）**完成握手与鉴权，**不包含任何 MFi 破解、证书伪造或授权绕过逻辑**。若车机硬件本身未搭载原厂苹果 MFi 认证芯片，或系统未提供对应硬件访问权限，无线 CarPlay 认证将无法启用。

---

## 项目简介

基于 **Kotlin + Jetpack Compose + AndroidX Media3 + C11 NDK（SAF / libvorbis / FLAC / 64-bit EQ）** 构建的 Android 车机融合桌面与高解析影音客户端，面向横屏多声道座舱适配，同时支持车机 2/3、1/2、1/3 分屏以及平板与手机竖屏布局。

| 模块 | 技术实现 | 核心能力 |
| :--- | :--- | :--- |
| **融合车机桌面** | `TaskOrganizer` / `ActivityView` + Jetpack Compose | 方案 B1 三栏布局：最左侧 56dp（横中屏 52dp）固定应用切换栏 + 可左右一键互换的音乐舞台与原车真地图 / 无线 CarPlay 视窗，完整保留原厂仪表、AR-HUD、车规惯导与 NOA |
| **无线 CarPlay** | 原车 MFi 3.0 硬件认证 + HAP / SRTP + iAP2 | 支持 60fps 硬件连续曲率圆角投屏、主驾头枕导航独立播报（`bus1`）、CarPlay 音乐经 EQ 与 7.1.2 全景声增强（`bus3`）、曲目/封面同步与 AR-HUD 桥接 |
| **座舱全景声** | 开源 SAF NDK + 纯 Kotlin STFT | 48/96/192 kHz 自适应 `afSTFT`、`2.0 ~ 7.1.2` 声道布局、延时对齐 95Hz LFE、内置 21 款车型参考档案及俯视逐声道点测图 |
| **原生 64-bit EQ** | C11 双精度双二阶滤波引擎 | 最高 16 段 PEQ / 10 段 GEQ、20ms 无爆音交叉淡化、ISO 226 等响度、30 套预设、29 种曲风 Auto-EQ 与 REW / AutoEQ 导入导出 |
| **高解析音乐栈** | Media3 + Xiph `libvorbis` + `dr_flac` | 支持全 9 档明文音质（含 192kHz 母带与 12ch Vorbis）、QQ 音乐 App (MQTT 5.0) / 手机 QQ / 微信三通道扫码登录与加密会话 |
| **增量自更新** | Cloudflare R2 + `QQPATCH1` C 层差分 | 二进制差分补丁体积缩减 80%+，全链路 SHA-256 强校验，支持本机回环 ADB（dadb 多用户）/ EVCC / 系统安装器 / Download 四通道安装 |

---

## 核心功能

### 1. 方案 B1 三栏融合桌面 & 8 套播放页皮肤
- **三栏分屏与左右可换位**：最左侧常驻 56dp（2/3 横中屏 52dp）固定应用切换栏，集成「无线 CarPlay / 原车高德地图 / 七天音乐 / 原车桌面」应用图标、一键左右换位（`⇄`）与底部设置/账号入口；音乐舞台与地图/CarPlay 视窗支持左音乐右地图或左地图右音乐无级切换，音乐区左上角收拢为精简「≡ 菜单」胶囊。
- **8 套播放页皮肤**：内置 **4 套沉浸歌词皮肤 + 4 套横屏无歌词纯享皮肤**（暗黑黑胶、苹果磨砂、经典倾斜、CoverFlow 等）与纯色实底压屏弹窗，自动适配超宽横屏、多比例分屏与竖屏。

### 2. 无线 CarPlay 全栈接收端（基于原车苹果硬件授权）
- **原车硬件认证链路**：通过 JNI 直接调用车机板载原厂 Apple MFi 3.0 硬件认证协处理器完成签名认证，配合 HAP / SRTP 加密（X25519 / Ed25519 / ChaCha20-Poly1305）、蓝牙 iAP2 握手、5GHz 热点共享网络与昼夜外观实时同步。
- **全套皮肤融合与仪表联动**：经独立 iAP2-over-Wi-Fi 隧道实时同步 CarPlay 曲目名、高清专辑封面与播放进度至左侧全部 8 套皮肤、系统 `MediaSession` 与 USB HID 方向盘按键，并将转向与车道信息桥接至 AR-HUD。

### 3. 无线 CarPlay 双总线音频架构

原生 CarPlay 通常仅输出普通 2.0 立体声，且导航提示音会压低整车音乐。七天在接收端对两路音频流分别处理与定向路由：

```mermaid
flowchart LR
    IP["iPhone 无线 CarPlay"] -->|"AltAudio type=101 (OPUS 48k)<br/>导航 / 通话 / Siri"| D1["SRTP 解密分流"]
    D1 -->|"定向路由 · 音乐零中断"| B1["主驾头枕音响 (bus1)"]

    IP -->|"MainHighAudio type=102 (AAC 48k)<br/>CarPlay 媒体音乐"| D2["SRTP 解密"]
    D2 --> EQ["64-bit 原生 PEQ / GEQ<br/>+ ISO 226 等响度"]
    EQ --> SAF["SAF NDK / STFT 空间引擎<br/>2.0 → 7.1.2 (10 声道)"]
    SAF -->|"独占总线 · 支持本地音乐免重连热切"| B3["全车多声道物理总线 (bus3)"]
```

- **CarPlay 导航头枕独立发声（`bus1`）**：导航语音、通话与 Siri 定向送往主驾头枕音响，全车音乐保持原音量不中断，不影响副驾与后排乘员。
- **CarPlay 音乐音频增强（`bus3`）**：将 CarPlay 立体声音乐接入与本地音乐同一套 64-bit 原生 EQ 和 SAF / STFT 全景声引擎，输出至全车多声道物理总线；与车机本地 QQ 音乐共享 `bus3` 独占总线，切歌时自动通过 `changeModes` 协议无感热切，无需断开 CarPlay。

### 4. 双引擎全景声、64-bit 原生 EQ 与 Media3 播放栈
- **双空间引擎热切**：集成开源 [Spatial Audio Framework (SAF)](https://github.com/leomccormack/Spatial_Audio_Framework) 与纯 Kotlin STFT 引擎，支持 7 大音源类型智能分流及 21 款领克/吉利车型声学档案。
- **全 9 档明文音质与原生解码**：支持 `AI00`（192kHz 母带）、`RS01`（Hi-Res）、`Q003`（12ch Vorbis）、`Q001`（5.1）、`D004`（硬解探测防静默）、`Q000`、`F000`（FLAC）、`M800`、`M500`；内置 Xiph `libogg` + `libvorbis` 与 `dr_flac`。

---

## 目录结构

<details>
<summary>点击展开完整目录结构</summary>

```text
7days-car/
├── app/
│   ├── build.gradle.kts                  # Android / Compose / Media3 / NDK CMake 配置
│   └── src/main/
│       ├── cpp/
│       │   ├── CMakeLists.txt
│       │   ├── carplay_mfi_jni.c         # 原车板载 MFi 3.0 硬件认证 JNI 桥接
│       │   ├── qqcar_eq_{engine,jni}.*   # 64-bit C11 双二阶原生 EQ / 等响度引擎
│       │   ├── qqcar_saf_{engine,jni}.*  # SAF 空间音频引擎 C 封装与 JNI 桥接
│       │   ├── qqcar_vorbis_jni.c        # Xiph libvorbis 12ch JNI 解码桥接
│       │   ├── qqcar_flac_jni.c          # 原生高解析 FLAC JNI 解码桥接
│       │   ├── qqcar_patch_{core,jni}.*  # QQPATCH1 流式 APK 增量合并引擎
│       │   ├── saf_compat/               # Android arm64 线性代数兼容层
│       │   └── third_party/              # 上游开源 SAF / libogg / libvorbis / dr_libs 源码
│       └── java/com/qqmusic/car/
│           ├── carplay/                  # 无线 CarPlay 全栈（MFi/HAP/SRTP/iAP2/RTSP/视频/头枕音频/HUD）
│           ├── launcher/                 # 方案 B1 三栏融合桌面与桌面模式控制
│           ├── navi/                     # 原车真地图嵌入桥接与分屏宿主
│           ├── data/                     # 网络、三通道登录、MQTT5、协议仓库、增量更新
│           ├── player/                   # Media3 ExoPlayer 双音源引擎与 MediaSessionService
│           ├── spatial/                  # 双引擎全景声、原生 EQ、车型档案、音频总线探测与点测
│           ├── perf/                     # CPU / GPU / FPS 实时性能采样器
│           └── ui/                       # 主页、8 套播放页皮肤、EQ 调音台、全景声控制台与设置
├── cloudflare/update-worker/             # Cloudflare Workers + R2 只读/鉴权自更新服务端模板
├── design-system/qqmusic-car/MASTER.md   # 视觉与交互设计规范
├── docs/TARGET_HEADUNIT_LYNK08.md        # 2023 款领克 08 硬件与音频总线测绘参考
├── hidden-api-stub/                      # Android 11 编译期隐藏 API 空壳 Stub（compileOnly）
├── scripts/publish_release.sh            # Cloudflare R2 一键两阶段原子发版脚本
├── website/                              # 官方网站源码（Cloudflare Workers 托管）
└── tools/
    ├── qqapkdiff.c                       # 宿主机 APK 差分补丁生成工具
    └── build_patch.sh                    # 一键构建 qqapkdiff 并生成/校验 .qqpatch
```

</details>

---

## 构建与本地配置

### 环境要求

| 依赖 | 推荐版本 |
| :--- | :--- |
| **JDK** | 17 或 21（推荐 Android Studio 内置 JBR） |
| **Android SDK** | `compileSdk 35` / `targetSdk 34` / `minSdk 29` |
| **Android NDK / CMake** | NDK `28.2.13676358` / CMake `3.22.1` |
| **Gradle** | `8.11.1` |

### 快速编译

```bash
# 运行全部 JVM 单元测试
gradle :app:testDebugUnitTest

# 构建 Debug APK
gradle assembleDebug

# 构建 Release APK（开启 R8 压缩与资源裁剪，仅打包 arm64-v8a）
gradle assembleRelease
```

<details>
<summary>可选：本地签名配置（keystore.properties）、在线更新源与 CarPlay 参数注入（local.properties）</summary>

1. **Release 签名** — 在项目根目录新建 `keystore.properties`（已在 `.gitignore` 排除）：

```properties
storeFile=/path/to/your-release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

也支持环境变量：`QQCAR_KEYSTORE_PATH`、`QQCAR_KEYSTORE_PASSWORD`、`QQCAR_KEY_ALIAS`、`QQCAR_KEY_PASSWORD`。

2. **在线更新源与 CarPlay 本地参数** — 在项目根目录 `local.properties`（已在 `.gitignore` 排除）中添加：

```properties
# 自建 Cloudflare R2 在线更新源（留空则关闭应用内在线检查更新）
updater.primaryBaseUrl=https://your-cdn.example.com/qitian
updater.fallbackR2BaseUrl=https://your-r2.example.com/qitian
updater.fallbackWorkerBaseUrl=https://your-worker.example.com/qitian

# CarPlay 配件识别字段（未填写时默认使用通用占位值）
carplay.serial=00000000
carplay.ppuid=0000000000000000
carplay.model=CarHeadUnit
carplay.manufacturer=Qitian
carplay.vehicleMake=Generic
carplay.firmwareVersion=1.0.0
```

3. **生成 `QQPATCH1` 增量补丁**：

```bash
./tools/build_patch.sh old.apk new.apk out.qqpatch
```

</details>

---

## 开源协议与免责声明

本项目基于 **[GNU General Public License v3.0 (GPLv3)](LICENSE)** 开源发布：
- 你可以自由使用、学习、修改与再分发本项目；
- 任何基于本项目的修改、衍生或打包分发版本，均须同样以 **GPLv3** 协议开源并保留原始版权声明与许可证文本。

本项目使用了以下开源组件（完整清单与原始许可证路径见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：
[AndroidX Media3](https://github.com/androidx/media) & [Jetpack Compose](https://developer.android.com/compose)（Apache 2.0） · [Spatial Audio Framework (SAF)](https://github.com/leomccormack/Spatial_Audio_Framework)（ISC / MIT / BSD） · [Xiph.org libogg & libvorbis](https://xiph.org/)（BSD-3-Clause） · [dr_libs (`dr_flac`)](https://github.com/mackron/dr_libs)（Public Domain / MIT-0） · [OkHttp](https://square.github.io/okhttp/) / [Coil](https://coil-kt.github.io/coil/) / [dadb](https://github.com/mobile-dev-inc/dadb)（Apache 2.0） · [BouncyCastle](https://www.bouncycastle.org/)（MIT 变体）。

> [!NOTE]
> **免责声明**
> - 本项目仅供个人技术学习、车机座舱音频研究与自用体验，**与腾讯 / QQ 音乐、领克、吉利、Apple 等官方无任何关联**；涉及的品牌、产品名称及商标均归各自权利人所有。
> - 客户端不内置任何音乐资源或版权内容，仅使用用户自身合法账号消费服务端授权的标准明文音频流，**不包含任何音频加密破解、VIP 绕过、DRM 解密或 Apple MFi 授权绕过逻辑**。
> - 请遵守所在地区法律法规及各平台服务条款；驾驶过程中请始终优先保障行车安全。
