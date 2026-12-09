# 楼记 v2.7.1 发布验证报告

日期：2026-12-09
版本：2.7.1（versionCode 41）
设备：Android Emulator `LouJiAudit`，API 35，x86_64（ARM 转译）
主机：Windows 10，JDK 17.0.20.1，Gradle 8.5

## 1. 结果摘要

| 门禁 | 结果 | 证据 |
| --- | --- | --- |
| JVM 单元测试 | 211 / 211 通过（31 个测试类，含新增 `AddressRegionCheckTest` 4 项） | `app/build/test-results/testDebugUnitTest/` |
| 仪器化测试（API 35） | 82 / 82 通过 | `app/build/outputs/androidTest-results/connected/debug/` |
| Android Lint | 0 error，23 warning | `app/build/reports/lint-results-debug.html` |
| Mimosa 深度安全扫描 | 0 findings，72 packages（静态扫描，不代表运行时绝对安全） | `scan-2026-12-09T00-52-55.560Z-b660af6d9722` |
| 签名校验 | `apksigner verify` 通过；DN CN=LouJi / O=Quabtun；SHA-256 `48d7799e…25bd` | 三份 release APK 同签名 |
| GitHub Release | v2.7.1 已发布并标记 Latest，6 个资产（universal + arm64 + v7a，各带 .sha256） | https://github.com/Quabtun/louji/releases/tag/v2.7.1 |
| 应用内更新 E2E | 2.7.0「检查更新」发现 v2.7.1 → 下载 50.6MB → 系统安装器 Update → 2.7.1 启动，白名单 2 条记录完整保留 | 本机 `docs/test-report/screens/release-2.7.1-01-home.png`（PNG 目录被 .gitignore 忽略） |

## 2. 关键验证过程

1. `gradlew :app:testDebugUnitTest --rerun-tasks --no-build-cache` → 211/211（0 失败，31 类）。
2. `gradlew :app:connectedDebugAndroidTest`（emulator-5558）→ 首轮 82 项中 1 项失败：
   `OrderAutoSaveTest.buildingProfileIsInheritedAndDirectElevatorMeansNoStairs` 断言门状态继承 INTACT，但 v2.7.1 起现代小区不再继承旧楼栋门状态（这是 Medium #6 的预期行为）。夹具地址从「江景苑 2 栋」改为「某巷 3栋」后 82/82 通过。
3. `gradlew :app:assembleRelease` → universal 106MB / arm64 53MB / v7a 41MB，`apksigner verify` 与历史版本同证书。
4. 更新链路：
   - 设备先安装 v2.7.0（versionCode 40），启动确认「白名单 2」与两条历史记录；
   - 应用内「我的 → 立即检查」返回「发现新版本 v2.7.1 / 50.6 MB」；
   - 下载完成 → 系统「Do you want to update this app?」→ Update；
   - 安装完成显示「App installed」，打开后 `versionName=2.7.1`，两条记录与名单统计保持不变。

## 3. 本轮回归修复

- 仪器化 1 项：`OrderAutoSaveTest` 门状态继承夹具改为老楼地址（现代小区→UNKNOWN 是新规则，不能再用小区验证继承）。
- JVM 1 项：`yearIsNeverMistakenForRoom` 断言从「location 必须剔除年份」放宽为「年份不得成为房号」（年份留在 location 无害，符合规格只要求不进房号）。

## 4. 已知缺口（P2）

- 未在 API 24/26 模拟器重跑 DAO/迁移子集；Room 仍为 v8，门状态 `YES/NO/UNKNOWN` 兼容由 JVM 测试覆盖，旧设备真机未复验。
- Mimosa 为静态深度扫描（0 findings），提交钩子提示调用图结论不完整；不宣称绝对安全。
- 应用内更新仅在 API 35 模拟器验证；未覆盖低版本系统安装器差异与慢网络断点续传。
