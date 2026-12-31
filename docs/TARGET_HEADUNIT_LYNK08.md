# 目标车机硬件与系统档案（2023 款领克 08）

> 本文件记录本客户端首要目标车机 **2023 款领克 08（Flyme Auto）** 的硬件测绘规格与开发硬约束。后续功能开发、音频管线改造、UI 适配与性能优化均以此车机为主要参考基准。

## 1. 基础标识与系统环境

- **目标车型**：2023 款领克 08（内部车型代号 `DX11`）
- **SoC 平台**：芯擎 **龍鷹一号（SiEngine `SE1000`）** 7nm 车规级，双片拓扑（Master 独立负责仪表/HUD/360/车控不可共享；中控 Android 运行于 **Slave 芯片 `se1000_dx11_slave`**）
- **系统版本**：**Android 11（API `30`）** / Flyme Auto
- **Linux 内核**：`5.10.110-SE-SDK1.7`（`aarch64`）
- **ABI 与指令集**：`arm64-v8a`（优先唯一打包），支持 NEON / FP16 / dotprod (`asimddp`)

## 2. 计算、图形与存储资源

- **CPU（6 核异构，`top` 满载 `600%`）**：
  - `cpu0~cpu3`：4 × Cortex-A76（`0xd0b`），`0.90 ~ 2.10 GHz`
  - `cpu4~cpu5`：2 × Cortex-A55（`0xd05`），`0.80 ~ 1.60 GHz`
- **GPU（OpenGL ES 3.2 `v1.r28p0-01eac0`）**：
  - 主 GPU `/dev/mali0`（`e5000000.gpu`）：ARM Mali-G76 **10 核**（已激活，承担中控渲染合成）
  - 副 GPU `/dev/mali1`（`e5800000.gpu`）：ARM Mali-G76 **4 核**（休眠待命，系统保留）
- **内存与存储**：
  - RAM：`13,194,256 kB`（约 `12.6 GiB`，无 Swap），日常可用约 `4.5~5.0 GiB`
  - `/data` 分区：约 `83 GiB`

## 3. 显示屏规格与 UI 硬约束

- **内置 15.4" 主屏**：物理分辨率 **`2560 × 1600`**，刷新率 **`60 Hz`**（VSync `16.67 ms`），系统上报物理密度 **`160 dpi`（`density = 1.0`，等效 `2560 × 1600 dp`）**。
- **扩展 HDMI 口**：`local:10` / `local:11`，`1920 × 720 @ 60 Hz` / `2560 × 1620 @ 60 Hz`（`160 dpi`）。
- **必须遵守的 UI 规则**：
  1. 主画布采用 `1280 × 720`（横屏）/ `620 × 720`（分屏）等比缩放 `LocalDensity`（在 2560×1600 上等效 `2.0x`）；
  2. 所有弹窗必须使用 `CarScaledDialog` / `CarScaledAlertDialog` 透传 `LocalCarAdaptiveDensity`，防止独立 Dialog Window 重置回 `density=1.0` 缩水一半；
  3. **API 30 无硬件 `Modifier.blur()` / `RenderEffect`**（API 31+ 才支持），视觉层次必须以 GPU 渐变溶图与透明度为主，禁止 CPU 软模糊及大面积 `Offscreen` FBO。

## 4. 音频 HAL 与多声道总线铁律

- **HAL 全局固定参数**：所有 AAOS `AUDIO_DEVICE_OUT_BUS` 线程均为 **`48,000 Hz` / `HAL PCM_16_BIT` / `HAL frame count: 512`**（`AudioFlinger` 内部混音为 `PCM_FLOAT`）。
- **专属多声道物理总线**：
  - 总线地址：**`bus3_system_sound_out`**（`AudioOut_25`）
  - 声道与掩码：**10 声道 `7.1.2`**，HAL `0x000c063f` = Java **`0x3018FC`**（`FL, FR, FC, LFE, BL, BR, SL, SR, TSL, TSR`）
  - **23 款领克 08 实车 14 路 TDM 逐槽点测结论（2026-12-26）**：
    - 底层 `card2/pcm3p` 虽为 14 路 TDM（`Slot 2..15`，`mask=65532`），且外置哈曼卡顿功放需由 `EcarxAudioPolicyManager` 通过 HIDL `IEcarxAudioControl.setAudioSource(6 /* WANOS */)` 开闸（常态 `3=NORMAL` 仅听 `Slot 2/3`）；
    - 实车在 Root + `WANOS(6)` 开闸下直写 14 路 TDM 实听确认：**HAL 跳过的 `CH 6~9`（Slot 8~11）在外置功放侧确为无声，标准 `7.1.2` 10 路（`CH 0~5` + `CH 10~13`）全部独立发声**。因此即便有 Root 也无法在 23 款领克 08 上解锁独立 12 声道 `7.1.4`，**`7.1.2 (0x3018FC)` + `bus3_system_sound_out` 就是硬件满血上限**，必须映射至 `7.1.2 (0x3018FC)` 并通过自定义 `AudioTrackProvider` 绕过 Media3 API < 32 掩码截断、在建轨瞬间 `setPreferredDevice(bus3_system_sound_out)`。
- **重采样与 DSP 架构守则**：
  - 离散多声道（≥6ch）+ SAF/STFT 上混遇非 48 kHz 音源（如 192/96 kHz 母带）时，**必须走 `PreSpatial48kResamplerProcessor` 在 2 声道阶段前置 32-bit Float 23-tap 抗混叠 FIR 抽取至 48 kHz**，再进 48 kHz 133 带 SAF（省 4~5 倍算力）；
  - 2.0 立体声原声直通与原生多声道直通保持完全旁路；
  - `CarSpatialAudioProcessor` 必须通过 2 槽 LRU 缓存按 `(sampleRate, targetLayout)` 复用 SAF/STFT 引擎，禁止切歌销毁重建；
  - 本机无杜比 E-AC3-JOC 硬解，通过 `deviceSupportsDolbyEac3()` 自动回落；`Q003` 12ch Ogg Vorbis 经内置 Xiph `libvorbis` 折叠至 10ch `7.1.2` 输出。

## 5. 多用户、ADB 调试与在线更新适配

- **多用户**：存在 `User 0`（系统/司机）、`User 10`（GUEST）、**`User 11`（当前活跃车载主账号）**；ADB 安装必须动态计算 `Process.myUid() / 100000` 附带 `--user`。
- **更新通道**：车机禁用常规未知来源设置页，自更新按 `本机回环 ADB (127.0.0.1:5555, dadb) → EVCC (com.kooo.evcc) → 显式系统安装器 → Download/ 静默另存` 降级，配合 `QQPATCH1` 增量补丁（约 600~800 KB）实现秒级升级。

## 6. 实车性能基线与红线

- **车机系统常驻基线**：系统常驻进程合计日常占整机 CPU **`35% ~ 45%`**（SoC 常温约 `70~74°C`）；弹音量条或切歌刷新任务栏缩略图时 `SystemUI` / `SurfaceFlinger` 会短时将整机拉高至 `~65%~70%` 后迅速回落。
- **`qqmusic-car` 实车达标基线（`v1.1.9`，192 kHz 母带 + 强制 SAF `7.1.2`）**：
  - 稳态整机 CPU：**`2.2% ~ 3.5%`**（`ExoPlayer:Playback` 单核 `9.0%`，主线程 `1.0%`，`RenderThread` `1.0%`）
  - 切歌瞬间整进程峰值：**`4.7% ~ 8.8%`**
  - 静止听歌帧率与内存：`0 ~ 3 fps` / PSS `~126 MB` / `AudioFlinger` `ave 0.095 ms`
- **性能开发红线**：严禁常驻 `InfiniteTransition`、严禁切歌重建原生 DSP、保持平滑 `DefaultLoadControl`（`12s/22s/8MB`）、全屏遮挡态冻结底层重组与 Overdraw、列表封面精确降采样 `Hardware Bitmap`。
