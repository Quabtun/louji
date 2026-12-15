# v2.9.0 发布验证报告（2026-12-15）

主题：macOS 磨砂玻璃化世界替换（阶段 1+2+3）——新增 `Glass.kt` 玻璃设计基座、地图页布局重叠根治与悬浮玻璃胶囊 Dock、编辑/详情/校位/设置/列表全站玻璃统一，外加动效/开关/阴影/分割线等专项缺陷收口。

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.8.0 → **2.9.0** |
| versionCode | 47 → **48** |
| 提交 | 见本文件同批「feat: v2.9.0 macOS 磨砂玻璃化世界替换」 |
| Tag | `v2.9.0` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.9.0 （Latest） |

基线说明：业务逻辑（ViewModel / Room / OrderTextRecognizer / AI 出站脱敏 / AddressGeocoder / LocationHelper / Motion.kt）全部冻结未改；本轮为纯视觉与布局层。

## 发布资产（6 个）

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.9.0.apk（universal） | 106,490,225 | `1e47ed530636e2342a223fb1a9dfacf89bb9bb16d62aae071872d06992ab3328` |
| louji-v2.9.0-arm64-v8a.apk | 53,195,853 | `5c02130adfe382714842ac4c7d09f58312611894d36a1a173f60434bd755b3a0` |
| louji-v2.9.0-armeabi-v7a.apk | 41,081,705 | `b1b3017829546f5ecfc477db13b2f316f27f8b76c5f4e6201bd4b506a2387aa1` |

签名：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`（`apksigner verify --print-certs` 实测），与 v2.7.0–v2.8.0 一致。`aapt2 dump badging` 核对 `versionCode=48 / versionName=2.9.0`。

## 测试门禁

| 门禁 | 结果 |
|---|---|
| `:app:testDebugUnitTest`（全量，--rerun-tasks） | **273 条 / 33 类，0 失败** |
| `:app:lintDebug` | **0 error**（22 warning；其中 1 条 `ModifierParameter` 在冻结的 `Common.kt:617`，非本轮范围） |
| `:app:connectedDebugAndroidTest`（API 35，LouJiAudit 5558） | **85 条，0 失败** |
| Mimosa deep scan | **0 findings**，seal `sha256:6e2f4e80c9472d88eac3896f8d4ec25d1c20b35c52824a681f270715846ba9d5` |

## 改动范围（8 文件）

| 文件 | 改动要点 |
|---|---|
| `ui/theme/Glass.kt`（新增） | `LouJiGlassColors` 16 token 双主题 + 6 玻璃原语（Backdrop/Card/Pill/Hairline/SquircleIconBadge/louJiSwitchColors）；暗色开关 token、`Modifier.shadow(ambientColor/spotColor)` 软阴影 |
| `ui/map/MapScreen.kt` | 右侧 8 键→3 组玻璃胶囊 Dock；`topControlsBottomPx` 几何避让零重叠；首帧 alpha 防闪跳；搜索/提示条玻璃化；底部 6 浮卡玻璃化；AutoMirrored 图标 |
| `ui/edit/LocationVerifyMapDialog.kt` | 玻璃悬浮窗 `LouJiGlassCard(22dp)` + 迷你胶囊 `LouJiGlassCard(14dp)`；`locateJob` 用 `runCatchingNonCancellable`+`ensureActive()` |
| `ui/edit/RecordEditScreen.kt` | 玻璃画布/顶栏/FormCard/ToolTile/保存栏（仅顶部 1dp 高光分界）；ToolTile 禁用态 alpha |
| `ui/settings/SettingsScreen.kt` | 4 组重组 + 合并组 3 孤立卡 + 分割线 56/16 缩进统一 + `SettingsRow` 参数顺序 |
| `ui/settings/AiSettings.kt` | `AiSettingsSection` 仅输出行，由外层统一包卡 |
| `ui/list/RecordListScreen.kt` | 玻璃画布/顶栏/搜索槽/卡片留白合并 + `CollapsedTrustHeader`/`RadarCard` 玻璃化 |
| `ui/detail/RecordDetailScreen.kt` | 玻璃画布/顶栏/HeroCard/`LouJiGlassHairline` |
| `ui/theme/Color.kt` / `Theme.kt` | `LightBackground` 调通 + 注入 `LocalLouJiGlassColors` |
| `DESIGN.md` | 世界替换说明（玻璃拟态取代旧扁平台账线体系） |

## 覆盖安装验证（2.8.0 → 2.9.0）

- 基线：下载 v2.8.0（versionCode 47）arm64-v8a 安装到 API 35 模拟器（LouJiAudit 5558），入库 1 条白名单记录（`Qingfeng upgrade`）。
- `adb install -r louji-v2.9.0-arm64-v8a.apk` → Success，versionCode **47 → 48** / `2.8.0 → 2.9.0`（`dumpsys package` 实测）。
- 冷启动（force-stop 后重开）后白名单仍 **1** 条、黑名单 **0**，记录完整保留；Room 仍为 v8。

## 零损伤核对
- 既有 `testTag(...)`：8 个页面文件与 HEAD 逐一 `diff` **无改动**。
- 业务页面文件（除 `Glass.kt`）**未新增**任何 `Color.White` / `Color.Black` / `Color(0x...)`。
- 冻结项（ViewModel / Room / OrderTextRecognizer / AI 出站脱敏 / AddressGeocoder / LocationHelper / Motion.kt / Common.kt / MainActivity.kt）**未改**。
- `Modifier.blur` 仅出现在 `LouJiGlassBackdrop` 底层非交互光斑且带 Android 12+ 守卫；地图 `MapView`/`TextureMapView` 零 blur。

## 说明（如实）

- 全量 JVM 单测/lint/Mimosa/仪器化 4 道门禁一次通过，无熔断触发；期间出现已知的 Gradle daemon `Unexpected type tag 71` 噪声，`--rerun-tasks` 或复跑即绿，测试本身全过。
- 真机渲染验证（API 35）：暗色开关滑块清晰可见、编辑页底栏无三边白框、地图右侧 Dock 与顶部提示条零重叠（`map_permission_hint` 底边 618 vs `map_compass` 顶边 635）。
- commit/push 由 Mimosa hook 扫描，发布资产与源码同源。
