# v2.9.1 发布验证报告（2026-12-29）

主题：AI / OCR 识别链路收口 + 性能调优 + 隐私文案与实现对齐 + lint 清理。

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.9.0 → **2.9.1** |
| versionCode | 48 → **49** |
| Tag | `v2.9.1` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.9.1 （Latest） |

本轮不含新视觉系统，属 patch：修复 + 性能 + 接线 + 文案。

## 发布资产（6 个）

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.9.1.apk（universal） | 106,496,597 | `8a95eefc1f2c2098d66846d2302be7be478675f08d9a1a1968032cdc9044dd81` |
| louji-v2.9.1-arm64-v8a.apk | 53,202,225 | `1efb450d7e0a2e7ba9efd7a323a6d966fb2676a9a7e00c978047387756388f80` |
| louji-v2.9.1-armeabi-v7a.apk | 41,088,077 | `3b949ae992037fc157d6406e731edb306aed0d23f06b27f026f59f9013f21333` |

签名：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`（`apksigner verify --print-certs` 实测），与 v2.7.0–v2.9.0 一致。`aapt2 dump badging` 核对 `versionCode=49 / versionName=2.9.1`。

## 测试门禁

| 门禁 | 结果 |
|---|---|
| `:app:compileDebugKotlin` + `compileDebugAndroidTestKotlin` | BUILD SUCCESSFUL |
| `:app:testDebugUnitTest`（全量，--rerun-tasks） | **291 条 / 34 类 / 0 失败 / 0 错误** |
| `:app:connectedDebugAndroidTest`（API 35，LouJiAudit 5558） | **85 条 / 0 失败 / 0 错误**（4m10s） |
| `:app:lintDebug` | **0 error / 18 warning**（v2.9.0 基线 22 → 减少 4） |
| `:app:assembleRelease`（R8 + shrinkResources） | BUILD SUCCESSFUL，三包 |
| Mimosa deep scan | **0 findings**，seal `sha256:c14ed722288d91e75733c2a3183a150cdd4bc6c35984332e2acac90f83a1b00b` |

## 覆盖安装验证（2.9.0 → 2.9.1）

- 基线：`gh release download v2.9.0` 取 arm64-v8a 安装到 API 35 模拟器，入库 1 条白名单记录（`Qingfeng verify291`）。
- `adb install -r louji-v2.9.1-arm64-v8a.apk` → Success，`versionCode 48 → 49` / `2.9.0 → 2.9.1`（`dumpsys package` 实测）。
- force-stop 后冷启动：白名单仍 **1** 条、黑名单 **0**，卡片 `Qingfeng verify291` 完整保留；Room 仍 v8。

## 本轮改动要点

### AI / OCR 识别链路

| 项 | 说明 |
|---|---|
| `workRegionHint` 全覆盖 | MainActivity 系统分享、RecordEditViewModel 两处、SettingsViewModel 快速入库、RecordListViewModel 秒存（经 `workRegionProvider`）均传入公开市/区县，不含街道门牌房号 |
| `rawReferenceLines` 消费 | `AiOrderAnalyzer.buildReferenceBlock` 追加「未裁剪上下文参考」块（去重、最多 8 行/400 字），随 `promptBase` 走 `redactForCloud` + `containsBlockedOutboundSecret` |
| 弱网瞬态重试 | 仅 `SocketTimeoutException` / HTTP 429 / 5xx 退避 800ms 重试 1 次；4xx、SSL、`CancellationException` 不重试（取消立即上抛） |
| 接地校验 | `groundAndSanitizeExtraction` 剔除原文/地标中不存在的幻觉房号与地标，无依据 location 回退本地解析 |
| 房号推楼层 | 4 位取前 2 位（1804→18）、3 位取前 1 位（302→3）、字母前缀剥离（A502→5）、`B1-105`→`B1`、`2-301`→`3`；1–2 位返回 null |
| OCR 行重组 | 中文无缝拼接、几何重叠去重（X 重叠 >70% 且文本相同）、跨分片最近 4 行滑窗去重 |
| 布局分析 | 混排横幅行不再整行丢弃地址正文、无括号长地址折行合并、`rawReferenceLines` 公开参照 |
| 楼栋兜底 | 残缺地址且未命中楼栋时，用前 3 个小地图地标逐一匹配本机楼栋档案；命中则补全地名但保留用户原楼栋号 |

### 性能调优

| 项 | 说明 |
|---|---|
| 首页双查询消除 | `isPagedMode` + `flatMapLatest`：分页模式下完全不订阅 `rawRecords`，SQLite 只跑一条主查询 |
| 按压动画零重组 | `pressScale` 改用 `graphicsLayer { scaleX/scaleY }` lambda（渲染层读取） |
| 列表稳定性 | 首页与地图点位列表补 `key` + `contentType` |
| OkHttp 复用 | 预建 `testClient`（10s）/ `analyzeClient`（25s，四项全设），不再每次 `newBuilder().build()` 丢连接池 |
| 热路径正则 | 13 个 `Regex(...)` 提升为文件/对象/companion 级预编译常量，pattern 逐字符不变 |

### 隐私文案与实现对齐（重要）

代码中存在「视觉大模型直接看图」开关（`AiSettings` 的 `ai_supports_vision_switch`，默认**关**）：开启后会把压缩到最长边 1280px、JPEG 压缩的截图经 base64 直发用户自行配置的模型服务商，跳过离线 OCR。

原隐私文案统一写「截图仅在本机离线 OCR、不上传原图」，与实现不符。本轮改为如实披露：

- `SettingsScreen` 隐私说明：「默认截图仅在本机离线 OCR、不上传原图；只有在 AI 配置里主动打开『视觉大模型直接看图』后，才会把压缩后的截图发送给你自行配置的模型服务商。」
- `AiSettings` 四处说明文案同步改为「默认不传原图 / 开启视觉直读后才会发送给你配置的模型服务商」。

默认配置下行为不变（纯本地 OCR + 文本脱敏后外发）。

### lint 清理

- 删除 3 个零引用资源：`ic_chart.xml`、`ic_merge.xml`、`ic_mic.xml`（全仓含 androidTest/res 检索 0 引用）。
- `SemanticPill` 参数顺序修正：`modifier` 提前为第一个可选参数（15 处调用全为命名参数，无破坏）。

### 功能下线

- 首页「秒存条」及 `showQuickSaveBar` 开关彻底移除（`SettingsStore`、`SettingsViewModel`、`FeatureVisibilitySettingsTest` 同步清理），`OrderAutoSaver` 仍服务系统分享与 AI 链路。

## 零损伤核对

- 无 `testTag` 删除或改名；本轮仅新增 `ai_supports_vision_switch`。
- 业务源码无硬编码真实小区/路名/房号；测试全部使用虚构名。
- 无硬编码 API Key；`AMAP_API_KEY` 仅从 `local.properties`（gitignore）或环境变量读取。
- `network_security_config` 默认禁明文；SSRF 双闸（`AiUrlValidator` + `SafeDns`）未改动。
- Room v8 与 1→8 迁移未改动，8 份 schema 齐全。

## 说明（如实）

- 全量门禁一次通过，无熔断触发；偶发 Gradle daemon `Unexpected type tag 71` / `Connection refused` 为已知抖动，`--stop` 后复跑即绿。
- 剩余 18 条 lint warning 均为非阻断项：11 条 `UnusedAttribute`（manifest/shortcuts 面向高版本属性）、5 条依赖可升级（core-ktx / lifecycle / activity / navigation / coroutines）、1 条 `ObsoleteLintCustomCheck`（Compose 上游 lint.jar 过时）、1 条 `UseTomlInstead`（mockwebserver 版本字面量）。依赖升级留待单独一轮，避免混入本次 patch。
- `docs/TEST_REPORT.md` 为 v2.4.0 历史时点报告，未改写；本轮结论以本文件为准。
- 视觉直读开关属于**用户自行配置的第三方模型服务商**出站，不是本应用服务器；默认关闭。
