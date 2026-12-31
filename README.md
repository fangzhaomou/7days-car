# 七天（Android 车机融合桌面 / 影音客户端）

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

基于 **Kotlin + Jetpack Compose + AndroidX Media3 + C11 NDK (SAF / libvorbis / FLAC / 64-bit EQ)** 自研的 Android 车机融合桌面与高解析影音客户端，面向 **领克 08 / Flyme Auto** 等横屏多声道座舱深度定制，同时完整适配车机 2/3 分屏、1/2 分屏、1/3 窄分屏、平板与手机竖屏。

> **官方网站**：[https://7days.6di.top](https://7days.6di.top) · **当前版本**：`v2.3.2`（`versionCode 103`，`arm64-v8a`，`minSdk 29` / `targetSdk 34`） · **开源协议**：[GNU GPL v3.0](LICENSE)

---

## 核心特性

### 1. 车机融合桌面（HOME Launcher · 方案 B1）
- **原车真地图 + 左侧羽化融合音乐区**：支持 `ActivityView` / 虚拟屏无缝嵌入原车 `com.flyme.auto.map`（完整保留仪表投屏、AR-HUD、车规惯导与 NOA），左侧 1/3 采用无界羽化融雾 / 轻烟薄玻璃音乐舞台，底部透明融底原厂 Dock。
- **三栏分屏桌面 & 地图 / CarPlay 左侧栏一键切换**：大屏与横中屏采用一体化左右三栏布局，最左侧常驻导航栏集成原车地图与自研无线 CarPlay 一键切换及设备管理入口，右侧画面零遮挡；极窄竖屏自动降级为紧凑音频浮层兜底。
- **全形态屏幕自适应 & 8 套播放页皮肤**：支持超宽横屏（`2560×1600`）、多比例分屏及平板/手机竖屏；内置 **4 套沉浸歌词 + 4 套横屏无歌词纯享**（经典倾斜、苹果磨砂、海平沉浸、黑胶、CoverFlow 等）与 iOS 风格多层叠加压屏窗。

### 2. 自研无线 CarPlay 全栈接收端
- **原生硬件认证与无线链路**：直调领克板载 MFi 3.0 硬件芯片，内置 HAP/SRTP 加密（X25519 / Ed25519 / ChaCha20-Poly1305）、蓝牙 iAP2 握手、5GHz 热点共享网络、HWUI 硬件圆角裁切与领克原厂昼夜/UI/地图外观全协议实时同步。
- **头枕导航分流 & 双音源独占总线闭环**：支持 CarPlay 导航/通话/Siri 经主驾头枕（`bus1`）独立播报不打断音乐，支持 CarPlay 媒体音频与车机 QQ 音乐在 `bus3` 独占总线间的免重连热切与自动归还。
- **全套皮肤融合与仪表/方向盘接管**：独立 iAP2-over-Wi-Fi 隧道实时同步 CarPlay 曲目信息与高清专辑封面至左侧全部 8 套皮肤、桌面小卡片、系统 `MediaSession`（仪表/HUD）与 USB HID 方向盘按键。

### 3. 双引擎座舱全景声 & 专业原生 EQ 调音台
- **双空间音频引擎 + 21 款车型声学适配**：
  - **开源 SAF NDK 引擎（`libqqcar_saf.so`）**：集成 [Spatial Audio Framework (SAF)](https://github.com/leomccormack/Spatial_Audio_Framework)，支持 48/96/192 kHz 采样率自适应 `afSTFT`、`2.0 ~ 7.1.4` 布局、瞬态抑制与延时对齐 LFE；支持纯 Kotlin STFT 引擎热切与 7 大音源精准智能分流。
  - **实车多声道物理总线绑定**：内置 **21 款领克 / 吉利车型**声学档案（覆盖领克 08/07/10/900/Z20、银河 E5 等），定向绑定 `bus3_system_sound_out` / `BUS21_DOLBY` 并附带俯视座舱逐声道点测图。
- **64-bit 原生 EQ 调音台 & 智能曲风 Auto-EQ**：
  - 支持最高 16 段参量 PEQ / 10 段图形 GEQ、20ms 无爆音交叉淡化、防削顶前级补偿与独立 ISO 226 等响度，内置 30 套声学预设并支持 REW/AutoEQ 导入导出，同步服务本地音乐与无线 CarPlay 媒体流。
  - 零网络开销解析单曲数字流派编码（29 项官方流派及自定义扩展），支持曲风自动匹配预设并在播放页音质微标旁实时直显。

### 4. QQ 音乐全 9 档明文音质 & 车机 Media3 播放栈
- **三档自定义音质顺位 & 原生多声道解码**：支持 `AI00`（192kHz 臻品母带）、`RS01`（Hi-Res）、`Q003`（臻品全景声 12ch Vorbis）、`Q001`（5.1）、`D004`（杜比全景声硬件探测防无声）、`Q000`、`F000`（FLAC）、`M800`、`M500`；内置官方 Xiph `libogg` + `libvorbis`（12ch）与原生 FLAC 解码器。
- **三通道扫码登录与车机集成**：支持 QQ 音乐 App（MQTT 5.0 实时推送）/ 手机 QQ / 微信三通道扫码与 `EncryptedSharedPreferences` 加密会话；提供每日 30 首、猜你喜欢无限电台、歌单管理、「我喜欢」双向同步、实时性能悬浮看板，以及内置 `QQPATCH1` C 层流式 APK 增量合并自更新（补丁体积缩小 80%+）。

---

## 目录结构

```text
7days-car/
├── app/
│   ├── build.gradle.kts                  # Android / Compose / Media3 / NDK CMake 配置
│   └── src/main/
│       ├── cpp/
│       │   ├── CMakeLists.txt
│       │   ├── carplay_mfi_jni.c         # 领克板载 MFi 3.0 硬件认证 JNI 桥接
│       │   ├── qqcar_eq_{engine,jni}.*   # 64-bit C11 双二阶原生 EQ / 等响度引擎
│       │   ├── qqcar_saf_{engine,jni}.*  # SAF 空间音频引擎 C 封装与 JNI 桥接
│       │   ├── qqcar_vorbis_jni.c        # Xiph libvorbis 12ch JNI 解码桥接
│       │   ├── qqcar_flac_jni.c          # 原生高解析 FLAC JNI 解码桥接
│       │   ├── qqcar_patch_{core,jni}.*  # QQPATCH1 流式 APK 增量合并引擎
│       │   ├── saf_compat/               # Android arm64 线性代数兼容层
│       │   └── third_party/              # 上游开源 SAF / libogg / libvorbis / dr_libs 源码
│       └── java/com/qqmusic/car/
│           ├── carplay/                  # 无线 CarPlay 全栈（MFi/HAP/SRTP/iAP2/RTSP/视频/头枕音频）
│           ├── launcher/                 # 方案 B1 融合车机桌面、悬浮音频卡片与桌面模式控制
│           ├── navi/                     # 原车真地图嵌入桥接与分屏宿主
│           ├── data/                     # 网络、三通道登录、MQTT5、协议仓库、增量更新
│           ├── player/                   # Media3 ExoPlayer 双音源引擎与 MediaSessionService
│           ├── spatial/                  # 双引擎全景声、原生 EQ、车型档案、音频总线探测与点测
│           ├── perf/                     # CPU / GPU / FPS 实时性能采样器
│           └── ui/                       # 主页、8 套播放页皮肤、EQ 调音台、全景声控制台与设置
├── cloudflare/update-worker/             # Cloudflare Workers + R2 只读/鉴权自更新服务端模板
├── design-system/qqmusic-car/MASTER.md   # 视觉与交互设计规范
├── docs/TARGET_HEADUNIT_LYNK08.md        # 2023 款领克 08 实车硬件与音频总线测绘档案
├── scripts/publish_release.sh            # Cloudflare R2 一键两阶段原子发版脚本
├── website/                              # 七天官方网站源码（Cloudflare Workers 托管）
└── tools/
    ├── qqapkdiff.c                       # 宿主机 APK 差分补丁生成工具
    └── build_patch.sh                    # 一键构建 qqapkdiff 并生成/校验 .qqpatch
```

---

## 环境要求与构建

### 1. 环境依赖
- **JDK**：17 或 21（推荐 Android Studio 内置 JBR）
- **Android SDK**：`compileSdk 35`、`targetSdk 34`、`minSdk 29`
- **Android NDK**：`28.2.13676358`
- **CMake**：`3.22.1`
- **Gradle**：`8.11.1`

### 2. 配置 Release 签名（可选）
在项目根目录新建 `keystore.properties`（已在 `.gitignore` 中排除，切勿提交到仓库）：

```properties
storeFile=/path/to/your-release.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

也支持通过环境变量传入：`QQCAR_KEYSTORE_PATH`、`QQCAR_KEYSTORE_PASSWORD`、`QQCAR_KEY_ALIAS`、`QQCAR_KEY_PASSWORD`。未配置时会自动构建未签名的 Release 包或直接构建 Debug 包。

### 3. 本地可选配置（在线更新源与 CarPlay 参数）
如需启用自建 Cloudflare R2 在线更新或覆盖默认 CarPlay 设备识别参数，可在项目根目录 `local.properties`（已在 `.gitignore` 中排除）中添加：

```properties
# 在线更新源（留空则关闭在线更新检查）
updater.primaryBaseUrl=https://your-cdn.example.com/qitian
updater.fallbackR2BaseUrl=https://your-r2.example.com/qitian
updater.fallbackWorkerBaseUrl=https://your-worker.example.com/qitian

# CarPlay 配件识别字段（默认使用通用占位值）
carplay.serial=00000000
carplay.ppuid=0000000000000000
carplay.model=CarHeadUnit
carplay.manufacturer=Qitian
carplay.vehicleMake=Generic
carplay.firmwareVersion=1.0.0
```

### 4. 编译 APK

```bash
# Debug 包
gradle assembleDebug

# Release 包（开启 R8 压缩与资源裁剪，仅打包 arm64-v8a）
gradle assembleRelease
```

产物位于 `app/build/outputs/apk/release/`。

### 5. 生成增量补丁（可选）

```bash
./tools/build_patch.sh old.apk new.apk out.qqpatch
```

脚本会自动使用 `clang` 编译宿主机工具 `tools/qqapkdiff`，生成 `.qqpatch` 并逐字节还原校验 SHA-256。

---

## 开源协议与第三方致谢

本项目基于 **[GNU General Public License v3.0 (GPLv3)](LICENSE)** 开源发布：
- 你可以自由使用、学习、修改与再分发本项目；
- 任何基于本项目的修改、衍生或打包分发版本，均须同样以 **GPLv3** 协议开源并保留原始版权声明与许可证文本。

本项目使用了以下优秀开源组件（完整清单与原始许可证路径见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：
- [AndroidX Media3](https://github.com/androidx/media) & [Jetpack Compose](https://developer.android.com/compose)（Apache 2.0）
- [Spatial Audio Framework (SAF)](https://github.com/leomccormack/Spatial_Audio_Framework)（ISC / MIT / BSD）
- [Xiph.org libogg & libvorbis](https://xiph.org/)（BSD-3-Clause）
- [dr_libs (`dr_flac`)](https://github.com/mackron/dr_libs)（Public Domain / MIT-0）
- [OkHttp](https://square.github.io/okhttp/)、[Coil](https://coil-kt.github.io/coil/)、[dadb](https://github.com/mobile-dev-inc/dadb)（Apache 2.0）、[BouncyCastle](https://www.bouncycastle.org/)（MIT 变体）

---

## 免责声明

- 本项目采用 GPLv3 开源，仅供个人技术学习、车机座舱音频研究与自用体验，**与腾讯 / QQ 音乐、领克、吉利、Apple 等官方无任何关联**；文中涉及的品牌、产品名称及商标均归各自权利人所有。
- 本客户端不内置任何音乐资源或版权内容，仅使用用户自身合法账号登录并消费服务端授权的标准明文音频流，**不包含任何音频加密破解、VIP 绕过或 DRM 解密逻辑**。
- 请遵守所在地区法律法规及各平台服务条款，勿将本项目用于任何侵权用途；驾驶过程中请始终优先保障行车安全。
