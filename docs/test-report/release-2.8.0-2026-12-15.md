# v2.8.0 发布验证报告（2026-12-15）

主题：基于 GitHub 开源动效库（Lottie + compose-shimmer）的克制专业动效系统 + 动效与 UI 回归收口。

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.7.6 → **2.8.0** |
| versionCode | 46 → **47** |
| 提交 | `ada7608` feat: v2.8.0 克制专业动效系统（Lottie + Shimmer）+ 动效回归收口 |
| Tag | `v2.8.0` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.8.0 （Latest） |

基线说明：v2.7.7（`69821ce`）业务逻辑未改动回滚。

## 发布资产（6 个）

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.8.0.apk | 106,482,033 | `da103ea332da9af9749407c7870264e425bbed97168a795d91521f49e5479a12` |
| louji-v2.8.0-arm64-v8a.apk | 53,187,661 | `9a629820002a4af72801ef69c1e2b2cd13098a62ecc9f9aefd812c96940f5326` |
| louji-v2.8.0-armeabi-v7a.apk | 41,073,513 | `d6c2102c794e122af492ee7c19d0e5611858437f56fa490a885360c56f17b570` |

签名：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`，
与 v2.7.0–v2.7.6 一致。`aapt2 dump badging` 核对 `versionCode=47 / versionName=2.8.0`。

## 测试门禁

| 门禁 | 结果 |
|---|---|
| `:app:testDebugUnitTest`（全量） | **273 条 / 33 类，0 失败**（+MotionAssetsTest 10 条） |
| `:app:lintDebug` | **0 error**（23 warning，与 v2.7.7 基线一致） |
| `:app:connectedDebugAndroidTest`（API 35） | **85 条，0 失败**（1m40s） |
| Mimosa deep scan | **0 findings**，seal `sha256:66fdbd45…a098` |

## 覆盖安装验证（2.7.6 → 2.8.0）

- 基线：2.7.6（versionCode 46），白名单 1 条（`Yangguanghuayuan3`，12-13 17:28）
- `adb install -r louji-v2.8.0-arm64-v8a.apk` → Success，versionCode **47** / 2.8.0
- 冷启动后白名单仍 **1** 条、黑名单 **0**，记录完整保留；Room 仍为 v8

## 依赖引入

`gradle/libs.versions.toml`：`lottieCompose = "6.4.1"`、`composeShimmer = "1.3.0"`；
`app/build.gradle.kts` 新增 `implementation(libs.lottie.compose)` / `implementation(libs.compose.shimmer)`。
实测 `releaseRuntimeClasspath` 解析到 `lottie-compose:6.4.1`（→`lottie:6.4.1`）与 `compose-shimmer:1.3.0`（→`compose-shimmer-android:1.3.0`）。

## 真实截图内部识别审计（附加，非门禁）

将用户提供的 6 张真实骑手订单截图推入模拟器，用**真实本地 ML Kit OCR + 空间布局分析 + 本地解析**跑通全链路（临时仪器化测试，已删除、未入库，全程本机不外发）。审计发现 5 类真实缺陷（另行为"重构级"回归，属既有解析链不足，**未在本轮修改**，记录如下供后续专项）：

| # | 现象（真实截图实测） | 定位 |
|---|---|---|
| A | 「订单已送达」整页：顾客主地址行被裁掉，coreText 只剩 `201 (绿色铁门))` + 尾号 | `resolveOrderTop` 命中 `订单已送达` 头锚但缺少下界约束，`orderTop` 落在地址下方 |
| B | `488m` 左栏距离与 `4` 号楼层残留进 location（`488糖厂三巷 43号一单元 4`） | 左栏框剔除依赖"窄框+间距"，真实截图该列框位不满足 |
| C | 商家行有 OCR 乱码残留（`艾妹人生把糕点店、 女味 人生物哲料上正`） | OCR 噪声与商家行拼接，未逐段校验 |
| D | 折行地址括号合并不完整（`2.7聚贤雅居(聚贤雅居3栋2单元 km 502)`、`石门东村-3号楼(石门东村3号1 602)`） | `km`/`1` 干扰项未剥离即合并 |
| E | 小地图地标含 OCR 乱码前缀（`t体检中心`、`"平沙三路`、`文平沙第二中学`、`中镇居家`） | 地标清洗未剥离行首单字符噪声 |

**这些缺陷不影响本轮动效交付**，但确属识别质量问题。已如实记录，不改动 v2.7.7 已验收的业务解析逻辑（本轮范围冻结）。

## 说明（如实）

- 临时审计测试文件 `app/src/androidTest/.../audit/RealScreenshotAudit*.kt` 与推入模拟器的截图已清理/不入库；审计结论未写入仓库代码与测试。
- 全量 JVM 单测/仪器化/Lint 均一次通过，过程无熔断触发。
- commit/push 时 Mimosa hook 报告扫描结论不完整（hook 已知行为），已发布后补跑 deep 扫描（0 findings）。
- 审计脚本用 `python -I` 执行且文件随即删除，工作区无残留脚本。
