# 第三方开源组件与许可证声明（Third-Party Notices）

本项目（**七天** / `qqmusic-car`）整体依据 **[GNU General Public License v3.0](LICENSE)** 发布。以下第三方开源组件保留各自原作者的版权声明与原始许可证，且全部与 GPLv3 兼容。

---

## 一、内置原生 C/C++ 第三方源码（`app/src/main/cpp/third_party/`）

| 组件 | 上游项目 / 作者 | 许可证 | 仓内许可证文件 | 用途说明 |
| :--- | :--- | :--- | :--- | :--- |
| **Spatial Audio Framework (SAF)**（核心模块 `saf_utilities`、`saf_vbap`） | Aalto University / Leo McCormack | **ISC** | `app/src/main/cpp/third_party/saf/LICENSE.md` | 空间音频多声道上混、VBAP 声场分配与去相关（未启用 `saf_tracker` / `saf_hades` 可选模块） |
| **afSTFT**（随 SAF 引入） | Juha Vilkamo | **MIT** | 见 `afSTFTlib.c` / `afSTFT_internal.c` 头部声明 | 48/96/192 kHz 自适应低延迟滤波器组 |
| **KissFFT**（随 SAF 引入） | Mark Borgerding | **BSD-3-Clause** | `app/src/main/cpp/third_party/saf/framework/resources/kissFFT/COPYING.txt` | 快速傅里叶变换 |
| **convhull_3d**（随 SAF 引入） | Leo McCormack（源自 George Papazafeiropoulos） | **MIT**（衍生自 BSD-2-Clause） | 见 `convhull_3d.c` 头部声明 | 3D 扬声器布局凸包三角剖分 |
| **md_malloc**（随 SAF 引入） | Leo McCormack | **MIT** | 见 `md_malloc.c` 头部声明 | 多维连续内存分配 |
| **libogg** | Xiph.Org Foundation | **BSD-3-Clause** | `app/src/main/cpp/third_party/ogg/COPYING` | Ogg 音频容器解封 |
| **libvorbis** | Xiph.Org Foundation | **BSD-3-Clause** | `app/src/main/cpp/third_party/vorbis/COPYING` | 原生 12 声道（7.1.4）Ogg Vorbis 音频解码 |
| **dr_libs (`dr_flac`)** | David Reid (`mackron`) | **Public Domain / MIT-0** | 见 `app/src/main/cpp/third_party/dr_libs/dr_flac.h` 末尾声明 | 进程内高解析 FLAC 解码 |

---

## 二、Android / Kotlin 运行时依赖（Maven / Gradle）

| 组件 | 坐标 | 许可证 |
| :--- | :--- | :--- |
| **Jetpack Compose** (`ui`, `ui-graphics`, `material3`, `material-icons-extended`) | `androidx.compose:*` (BOM `2026.03.01`) | **Apache License 2.0** |
| **AndroidX Activity / Lifecycle** | `androidx.activity:activity-compose`, `androidx.lifecycle:*` | **Apache License 2.0** |
| **AndroidX Media3** (`exoplayer`, `datasource`, `database`, `session`) | `androidx.media3:media3-*:1.8.0` | **Apache License 2.0** |
| **AndroidX Security Crypto** | `androidx.security:security-crypto` | **Apache License 2.0** |
| **Kotlinx Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-android` | **Apache License 2.0** |
| **OkHttp** | `com.squareup.okhttp3:okhttp` | **Apache License 2.0** |
| **Coil** | `io.coil-kt:coil-compose` | **Apache License 2.0** |
| **dadb** | `dev.mobile:dadb` | **Apache License 2.0** |
| **Bouncy Castle Provider** | `org.bouncycastle:bcprov-jdk18on` | **Bouncy Castle Licence (MIT 变体)** |

---

## 三、仅测试与构建期依赖（不随成品 APK 分发）

| 组件 | 坐标 / 位置 | 许可证 | 说明 |
| :--- | :--- | :--- | :--- |
| **JUnit 4** | `junit:junit:4.13.2` | **Eclipse Public License 1.0** | 仅 JVM 单元测试 (`testImplementation`) |
| **Kotlinx Coroutines Test** | `org.jetbrains.kotlinx:kotlinx-coroutines-test` | **Apache License 2.0** | 仅 JVM 单元测试 (`testImplementation`) |
| **JSON-java** | `org.json:json:20240303` | **Public Domain**（POM 声明） | 仅 JVM 单元测试替代 Android Stub (`testImplementation`) |
| **`:hidden-api-stub`** | `hidden-api-stub/` | **GPLv3**（项目内编译期空壳 Stub） | `compileOnly`，不打包进 APK，运行时由系统框架提供实现 |
| **Android NDK 系统库** | `libm`, `liblog`, `libz` (zlib) | Android 系统库例外 / zlib | 链接自目标系统运行环境 |
