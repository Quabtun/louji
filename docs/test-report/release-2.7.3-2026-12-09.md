# v2.7.3 发布验证报告（2026-12-09）

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.7.2 → **2.7.3** |
| versionCode | 42 → **43** |
| 提交 | `af84ded` fix: v2.7.3 深度审计纠偏（3 High + 4 Medium + 2 Low） |
| Tag | `v2.7.3` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.7.3 （标记 Latest） |

## 发布资产（6 个）

| 资产 | 字节 |
|---|---|
| louji-v2.7.3.apk | 106,363,470 |
| louji-v2.7.3.apk.sha256 | 83 |
| louji-v2.7.3-arm64-v8a.apk | 53,069,098 |
| louji-v2.7.3-arm64-v8a.apk.sha256 | 93 |
| louji-v2.7.3-armeabi-v7a.apk | 40,954,950 |
| louji-v2.7.3-armeabi-v7a.apk.sha256 | 95 |

SHA-256（universal）：`166a9672f42d720d2dc9cf6e48a6af1bd0c08c43476dcbfe51c05e42900e4102`

签名校验（apksigner）：
- DN: `CN=LouJi, OU=Personal, O=Quabtun, L=Beijing, ST=Beijing, C=CN`
- SHA-256: `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`
- SHA-1: `6c5edc27028a8e6db0fae9dfe5511c490f6f361a`
- 与 v2.7.0 / v2.7.1 / v2.7.2 完全一致（同签名本地构建）

## 测试门禁结果

| 门禁 | 结果 |
|---|---|
| `:app:testDebugUnitTest`（全量） | **239 条 / 32 类，0 失败 0 错误** |
| `:app:lintDebug` | **BUILD SUCCESSFUL**，0 error（23 warning，与基线一致） |
| `:app:connectedDebugAndroidTest`（API 35，LouJiAudit） | **82 条，0 失败**，BUILD SUCCESSFUL 1m32s |
| `:app:compileDebugKotlin :app:compileDebugAndroidTestKotlin` | **BUILD SUCCESSFUL** |
| Mimosa deep scan | **0 findings**，seal `sha256:56991d34…f5053` |

定向验收（任务规格要求的两条命令）：

```
:app:testDebugUnitTest --tests OcrLayoutAnalyzerTest --tests OrderScreenshotCleanerTest
  --tests AddressRegionCheckTest --tests MapModelsTest
  --tests ClipboardOrderParserTest --tests AiJsonParserTest
→ BUILD SUCCESSFUL，6 类共 91 条，0 失败

:app:compileDebugKotlin :app:compileDebugAndroidTestKotlin
→ BUILD SUCCESSFUL
```

## 覆盖安装验证（2.7.2 → 2.7.3）

- 安装前：`versionCode=42 / versionName=2.7.2`，白名单 2 条（`Dip X1`，11-04 18:36）
- `adb install -r louji-v2.7.3-arm64-v8a.apk` → `Success`
- 安装后：`versionCode=43 / versionName=2.7.3`
- 冷启动后列表：白名单仍 **2** 条，黑名单 **0**，两条记录的位置/名单/时间戳与升级前完全一致
- 结论：数据完整保留，未触发 Room 迁移（v8 结构零改动）

## 过程中发现并修复的回归

首次仪器化测试有 5 条 `RecordFlowTest` 用例在保存后 `waitForDetail` 超时（30s）。

定位链路：
1. 排除渲染因素 —— 模拟器原 `hw.gpu.enabled=no`（纯软件光栅，EGL 首帧曾达 27s），改用 `-gpu host` 走宿主 NVIDIA 后单帧降到 ~38ms；同时关闭系统动画。
2. 用 `uiautomator dump` 抓现场：点保存后界面仍停在编辑页，表单内容完整、**无任何校验错误** → 保存协程卡在中间。
3. 读 logcat 确认 `save()` 里的 3s `withTimeoutOrNull` 完全不生效。

根因：`AddressGeocoder` 新增的「步骤 5 系统 Geocoder 兜底」调用 `Geocoder.getFromLocationName`。
它是**阻塞且不可中断**的（内部走网络），协程超时无法放弃它；模拟器上 AMap 未授权必然走到这条兜底路径，于是保存永远不返回。

修复：改为独立的单线程守护线程池 + `Future.get(2.5s)` 硬超时，超时立即 `cancel(true)` 并返回 null。
修复后 82/82 一次通过。

另一处测试契约同步：`OrderAutoSaveTest.buildingProfileIsInheritedAndDirectElevatorMeansNoStairs`
原断言期望免爬时仍带楼栋档案门状态（INTACT/CANNOT_OPEN），与本轮「免爬统一清空门状态」契约冲突，
已改为断言 `UNKNOWN/UNKNOWN` 并补一条落库断言（非弱化，而是契约变更后的正确期望）。

## 遗留与说明

- 模拟器上 AMap 搜索服务仍报 `用户MD5安全码未通过`（v2.7.2 起已知外部阻塞：控制台服务类型未绑定该 Key），
  属高德控制台配置问题，无法在代码内修复；本轮已通过硬超时确保它不再影响保存链路。
- `Geocoder.getFromLocationName` / `getFromLocation` 的 deprecated 警告为原有 API 调用，非本轮引入。
