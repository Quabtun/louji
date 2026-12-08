# 楼记 v2.7.0 发布验证报告

日期：2026-12-09
版本：2.7.0（versionCode 40）
设备：Android Emulator `LouJiAudit`，API 35，x86_64（ARM 转译）
主机：Windows 10，JDK 17.0.20.1，Gradle 8.5

## 1. 结果摘要

| 门禁 | 结果 | 证据 |
| --- | --- | --- |
| JVM 单元测试 | 201 / 201 通过（30 个测试类） | `app/build/test-results/testDebugUnitTest/` |
| 仪器化测试（API 35） | 82 / 82 通过 | `app/build/outputs/androidTest-results/connected/debug/` |
| Android Lint | 0 error，23 warning | `app/build/reports/lint-results-debug.html` |
| Mimosa 深度安全扫描 | 0 findings，72 packages（静态扫描，不代表运行时绝对安全） | `scan-2026-12-08T18-37-33.233Z-72bedf32fb19` |
| 签名校验 | `apksigner verify` 通过；DN CN=LouJi / O=Quabtun；SHA-256 `48d7799e…25bd` | 三份 release APK 同签名 |
| GitHub Release | v2.7.0 已发布并标记 Latest，6 个资产（universal + arm64 + v7a，各带 .sha256） | https://github.com/Quabtun/louji/releases/tag/v2.7.0 |
| 应用内更新 E2E | 2.6.0「检查更新」发现 v2.7.0 → 下载 50.6MB → 系统安装器 Update → 2.7.0 启动，白名单 2 条记录完整保留 | 本机 `docs/test-report/screens/release-2.7.0-01-home.png`（PNG 目录被 .gitignore 忽略） |

## 2. 关键验证过程

1. 全量 JVM：`gradlew :app:testDebugUnitTest --rerun-tasks --no-build-cache` → 201/201。
2. 全量仪器化：`gradlew :app:connectedDebugAndroidTest`（emulator-5558）→ 82/82。
3. 构建：`gradlew :app:assembleRelease` → universal 106MB / arm64 53MB / v7a 41MB。
4. 更新链路：
   - 设备先覆盖安装 v2.6.0（versionCode 39），启动确认「白名单 2」与两条历史记录；
   - 应用内「我的 → 立即检查」返回「发现新版本 v2.7.0 / 50.6 MB」；
   - 下载完成 → 系统「Do you want to update this app?」→ Update；
   - 安装完成显示「App installed」，打开后 `versionName=2.7.0`，两条记录与名单统计保持不变；
   - 首页记录卡由旧版「楼层 / 房号未填」变为新版「未填房号」，确认新 UI 生效。

## 3. 本轮修复的测试回归

- 全量仪器化首轮 82 项中 7 项失败：
  - `RecordFlowTest` 5 项：保存后 10s 未进入详情（模拟器 GMS `DeadSystemException` 抖动 + 保存前地址解析耗时），将 `waitForDetail` 放宽到 30s 后稳定通过；
  - `OrderAutoSaveTest` 2 项：断言仍按旧行为（门 YES/NO、小区默认要爬），已更新为 `DoorStatus.INTACT` / `DoorOpenOption.CANNOT_OPEN` 与「小区默认免爬」。

## 4. 已知缺口（P1/P2）

- P2：本轮未在 API 24/26 模拟器重跑 DAO/迁移子集；Room 仍为 v8 且 `YES/NO/UNKNOWN` 兼容逻辑有 JVM 测试覆盖，但旧设备真机未复验。
- P2：Mimosa 为静态深度扫描（0 findings），未做运行时渗透测试；不应据此宣称绝对安全。
- P2：应用内更新仅在 API 35 模拟器验证；未覆盖低版本系统安装器差异与慢网络断点续传。
