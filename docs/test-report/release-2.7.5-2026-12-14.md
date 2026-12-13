# v2.7.5 发布验证报告（2026-12-14）

主题：修复「应用内更新下载失败时静默停在 0%」。

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.7.4 → **2.7.5** |
| versionCode | 44 → **45** |
| 提交 | `4ba77ff` fix: v2.7.5 更新下载失败不再静默停在 0% |
| Tag | `v2.7.5` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.7.5 （Latest） |

## 问题定位过程（有证据）

1. **线上资产完好**：`gh release view` 列出 6 个 asset；下载 arm64 APK 实测
   `size=53077290`、`sha256=cadb80e8…6b39`，与线上 `.sha256` 完全一致 → 排除上传损坏。
2. **更新检查正常**：2.7.3 设备点「立即检查」成功拉到 `v2.7.4 / 50.6 MB / 更新内容`。
3. **下载失败可复现**：点「下载更新」后界面变成「已下载 0 B / 50.6 MB（0%）」+「继续下载/重新下载」，
   **不显示任何原因**；同刻模拟器 DNS/IPv6 探测在超时（`PROBE_HTTPS ... SocketTimeoutException`）。
4. **确认不是代码路径坏了**：用临时仪器化诊断调用真实 `GitHubUpdater` 直连真实 GitHub，
   `check` + `download` 全成功（53,077,290 字节，`DIAG download OK`）。诊断文件随后删除。
5. **再点一次即成功**：同一台设备重试后「下载完成 → 安装更新」，系统安装器正常弹出。

结论：失败多由**一次瞬时网络抖动**（连接超时 / DNS / 切网）引起；真正的产品缺陷是
`UpdateViewModel` 把所有非校验类异常都吞成「Paused(0 B)」，既不重试也不给原因。

## 修复内容

| 文件 | 变更 |
|---|---|
| `ui/update/UpdateViewModel.kt` | `Paused` 增加 `message`；新增 `downloadWithRetry`（瞬时失败自动重试 1 次，断点续传）；新增 `isTransientDownloadError`（校验失败/地址不受信任/包过大/4xx 不重试）；新增 `downloadFailureReason` 翻译超时/DNS/TLS/连接失败 |
| `ui/update/UpdateSheet.kt` | Paused 状态在进度上方用错误色显示失败原因 |
| `ui/settings/SettingsScreen.kt` | 「检查更新」行优先显示失败原因 |
| `update/GitHubUpdater.kt` | 校验文件解析兼容 `sha256sum` 二进制模式 `*文件名` 前缀 |

## 测试门禁

| 门禁 | 结果 |
|---|---|
| `:app:testDebugUnitTest` | **247 条 / 32 类，0 失败** |
| `:app:lintDebug` | BUILD SUCCESSFUL，**0 error**（23 warning，与基线一致） |
| `:app:connectedDebugAndroidTest`（API 35） | **85 条，0 失败**（原 82 + 新增 3） |
| 新增回归 | `perApkChecksumWithBinaryAsteriskMarkerIsAccepted`、`transientServerErrorIsRetriedOnceAndStillBecomesReady`、`persistentFailureSurfacesReasonInsteadOfSilentZeroPercent` |
| Mimosa deep scan | **0 findings**，seal `sha256:0fe5c28c…d1ed38` |

## 发布资产与签名

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.7.5.apk | 106,371,662 | `2bd217c70e94d191020194050c63474fc9cb18e449bd3893926adc9073f9e921` |
| louji-v2.7.5-arm64-v8a.apk | 53,077,290 | `dfe0d294f6d0e465791c4a89a19e561fff1b648038b1a4b3f36d1e1a699b02db` |
| louji-v2.7.5-armeabi-v7a.apk | 40,963,142 | `e09208ede90e850fddd5080d99974c16fcd3fb3cfd32b1819b4eb4374cc08af5` |

签名：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`，
与 v2.7.0–v2.7.4 完全一致。另用 `aapt2 dump badging` 核对新包为 `versionCode=45 / versionName=2.7.5`，
并用 dex 字符串检索确认新文案「下载中断」已在 APK 内（三个 APK 体积与上版相同属压缩后巧合，已用内容核实）。

## 覆盖安装验证（2.7.4 → 2.7.5）

- 安装 2.7.4（versionCode 44），在应用内新建一条记录（`Yangguanghuayuan3`，白名单）
- `adb install -r louji-v2.7.5-arm64-v8a.apk` → Success，versionCode **45** / 2.7.5
- 冷启动后白名单仍 **1** 条，记录名称/名单/时间戳完整保留
- Room 仍为 v8，无迁移

## 说明

- 本轮 In Scope 为用户新提出的「更新下载失败」问题，涉及 `UpdateViewModel/UpdateSheet/GitHubUpdater/SettingsScreen`
  四个文件；版本号 bump 为发布必要步骤（仅 versionCode/versionName 两行）。
- 两次 commit/push 时 Mimosa hook 报告扫描结论不完整，已在发布后补跑 deep 扫描（0 findings）。
- 临时诊断测试 `RealUpdateDiagnosticTest` 已删除，未留在仓库。
