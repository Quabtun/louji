# 「敏感信息不出本地」出站脱敏与隐私加固 · 调试报告（2026-12-02）

## 范围

为所有可能出站/落盘/外跳的环节建立统一本地拦截与脱敏管线：

1. 新建纯 Kotlin 引擎 `LocalPrivacyRedactor`（凭据、PII、路径/内网地址、占位符清洗、出站熔断、地图搜索门禁、日志脱敏、外部导航清洗）。
2. AI 分析强制「截图永不上传」：一律本地 OCR，出站文本先脱敏，发送前二次熔断，返回后清洗占位符并用本地 4 位尾号回填。
3. AI 配置 UI 关闭 Vision 开关，改为只读「敏感信息不出本地（强制保护）」说明卡片；相关副标题同步更新。
4. 高德 `Inputtips` 搜索增加隐私门禁：手机号/尾号/房号/证件/凭据/台账关键词不再外发，本地记录筛选不受影响。
5. 诊断日志与异常栈、相机日志全部脱敏/收敛。
6. 外部导航 URI 目的地清洗；楼栋分享图不再绘制门禁密码；设置页隐私说明与备份提示更新。

未修改 Room Schema、主页左滑、回收站、GitHub 更新逻辑。

## 新增与修改文件

新增：

- `app/src/main/java/com/quabtun/louji/data/ai/LocalPrivacyRedactor.kt`
- `app/src/test/java/com/quabtun/louji/data/ai/LocalPrivacyRedactorTest.kt`

修改：

- `app/src/main/java/com/quabtun/louji/data/ai/AiOrderAnalyzer.kt`
- `app/src/main/java/com/quabtun/louji/data/ai/AiModels.kt`
- `app/src/main/java/com/quabtun/louji/ui/settings/AiSettings.kt`
- `app/src/main/java/com/quabtun/louji/ui/map/MapViewModel.kt`
- `app/src/main/java/com/quabtun/louji/data/DiagnosticLog.kt`
- `app/src/main/java/com/quabtun/louji/ui/camera/CameraCaptureScreen.kt`
- `app/src/main/java/com/quabtun/louji/util/ExternalMapNavigator.kt`
- `app/src/main/java/com/quabtun/louji/ui/building/BuildingShareCard.kt`
- `app/src/main/java/com/quabtun/louji/ui/settings/SettingsScreen.kt`

## 实现

### LocalPrivacyRedactor（纯 Kotlin）

- `redactForCloud`：先经 `ClipboardOrderParser` / 手机号正则本地提取 4 位 `localPhoneTail`（仅存方法栈内存），再按顺序执行：
  - 凭据：私钥块 → `[REDACTED_PRIVATE_KEY]`；`Bearer` → `Bearer [REDACTED_TOKEN]`；`sk-/ghp_/AIza/AKIA/xox` → `[REDACTED_KEY]`；`jdbc/mongodb/postgres/mysql/redis` 连接串 → `[REDACTED_URI]`；`api_key/secret/token/password/passwd/access_key` 键值 → `[REDACTED_SECRET]`（不吞已脱敏的 `[...]` 占位）；`/data/|/storage/|/sdcard/|/Users/|/home/` 与 `X:\` 路径 → `[LOCAL_PATH]`；10/127/192.168/172.16-31/169.254 → `[LOCAL_IP]`。
  - PII：18 位身份证 → `[ID_CARD]`；16–19 位银行卡 → `[BANK_CARD]`；邮箱 → `[EMAIL]`；手机号（无分隔/空格/短横线/`+86`）→ `[PHONE]`；脱敏隐私号 `138****5678`、`400-xxx-xxxx`、固话 → `[PHONE]`；`尾号1234` → `尾号[TAIL]`；快递单号前缀/`订单号/运单号/单号` 标注/12 位以上连续数字 → `[ORDER_NO]`；门禁/密码/取件码 → `[ACCESS_CODE]`；`收件人：张三先生` → `收件人：[NAME]先生`、`联系人：李四` → `联系人：[NAME]`（保留称谓语义）。
- `containsBlockedOutboundSecret`：对完整请求体 JSON 二次扫描 `data:image/`、明文 11 位手机号、18 位身份证、`-----BEGIN`、`sk-/ghp_/AKIA`，命中即熔断。
- `sanitizeExtractedRecord`：清除云端回显的 `[PHONE]/[NAME]/[ORDER_NO]/[TAIL]/[ACCESS_CODE]/[REDACTED_*]`，`phoneTail` 优先采用本地 4 位尾号。
- `redactForLog`：先压平 `\r/\n`，再脱敏 URL 中 `user:pass@` 与 `?key=/&token=` 查询参数，随后执行完整规则。
- `shouldBlockExternalMapSearch`：长度 <2、纯数字或数字占比 >60% 且含 3 位以上连续数字、手机号/身份证/邮箱/凭据前缀、或 20 个台账隐私关键词，均返回 true。
- `sanitizeExternalDestinationName`：清洗手机号/尾号/密码/脱敏标记，空则回退「目的地」。

### AiOrderAnalyzer

- 删除 `compressImage` / `applyExifRotation` / `scaleToMaxEdge` / `compressToLimit` 及 `Bitmap` 等图片上传相关代码与常量；`imageUri` 一律走本地 `orderTextRecognizer.analyze` 提文字。
- 出站前 `LocalPrivacyRedactor.redactForCloud` → 纯文本 `JsonPrimitive`；脱敏后为空则失败并提示手动填写。
- 请求体 `payloadString` 发出前执行 `containsBlockedOutboundSecret` 熔断。
- 返回后 `sanitizeExtractedRecord(extracted, redaction.localPhoneTail)` 清洗并本地回填尾号。
- `SYSTEM_PROMPT` 补充：`[PHONE]`、`[NAME]` 等占位符是正常脱敏标记，忽略且禁止编造。

### 配置 UI

- 所有预设 `defaultVision = false`（含 OpenAI）。
- `AiConfigSheet` 的 Vision 开关替换为只读隐私说明卡片（`surfaceVariant` + `LocalLouJiStatusColors.info` 语义色）。
- 保存配置固定传 `supportsVision = false`。
- `AiSettingsSection`、`AiQuickIngestSheet` 标题/副标题/页脚统一体现「本地脱敏后再分析、不上传原图」。

### 地图 / 日志 / 外跳

- `MapViewModel.searchPlaces` 增加 `shouldBlockExternalMapSearch` 门禁，隐私词输入只清空云端建议，本地 `MapPinFiltering` 筛选不受影响。
- `DiagnosticLog.sanitizeLogMessage` 委托 `redactForLog`；`logCrash` 的异常消息经 `sanitizeLogMessage` 后落盘。
- `CameraCaptureScreen` 删除全部 `Log.d`；`Log.e` 仅在 `BuildConfig.DEBUG` 下输出异常类名。
- `ExternalMapNavigator` 三个 URI 构建器统一经 `sanitizeExternalDestinationName` 清洗。
- `BuildingShareCard` 不再把 `accessCode` 绘制进分享图（`includeCode` 参数保留兼容）。
- `SettingsScreen` 隐私说明改为「截图仅本机离线 OCR、不上传原图、外发强制本地脱敏、地图隐私词仅本地筛选」；导出备份对话框补充「建议 AES-256 加密、勿明文上传公共网盘」。

## 定向验收（真实输出，均退出码 0）

```text
> .\gradlew.bat :app:testDebugUnitTest --tests "com.quabtun.louji.data.ai.*" --tests "com.quabtun.louji.util.ExternalMapNavigatorTest"
BUILD SUCCESSFUL in 9s

> .\gradlew.bat :app:compileDebugKotlin :app:assembleDebug
BUILD SUCCESSFUL in 5s
GRADLE_EXIT_CODE=0
```

用例统计（30 个，0 失败）：

| 测试类 | 用例 | 失败 | 错误 |
| --- | ---: | ---: | ---: |
| `LocalPrivacyRedactorTest` | 8 | 0 | 0 |
| `ExternalMapNavigatorTest` | 9 | 0 | 0 |
| `AiJsonParserTest` | 8 | 0 | 0 |
| `AiUrlValidatorTest` | 5 | 0 | 0 |

`impeccable detect` 无输出，退出码 0。

## 实机 UI 验证（API 35，`emulator-5558`）

- [设置页 AI 区块新副标题（强制本地脱敏）](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/privacy-01-settings.png)
- [配置面板只读隐私保护卡片，Vision 开关已移除](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/privacy-02-config-sheet.png)
- [快速入库面板隐私说明与页脚](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/privacy-03-quick-sheet.png)

## 逐项确认

- **AI 出站脱敏**：`redactForCloud` 在构造 payload 前强制执行，`userContent` 只发纯文本。✔
- **禁传原图**：图片上传通道（Base64 压缩管线）已从代码层面删除；全源码仅剩熔断正则中的 `data:image/` 检测。✔
- **二次熔断**：`payload.toString()` 后、`execute` 前执行 `containsBlockedOutboundSecret`，命中即返回拦截错误。✔
- **本地尾号回填**：`localPhoneTail` 只存活于单次调用方法栈，经 `sanitizeExtractedRecord` 回填，不落日志/DataStore。✔
- **地图搜索隐私拦截**：`searchPlaces` 门禁生效；本地记录筛选走 `setSearchQuery → MapPinFiltering` 不受影响。✔
- **日志/异常脱敏**：`sanitizeLogMessage`、`logCrash`、相机 `Log` 全部按规格收敛。✔
- **外部导航/分享图清洗**：导航 URI 目的地清洗、分享图不再含门禁密码、设置页隐私与备份文案更新。✔

## 缺口与说明

- 按要求未运行 `connectedAndroidTest` 与全量回归；`DiagnosticLogSanitizeTest`（旧日志单测）不在允许命令范围内未执行，其既有断言（仅压平换行/保持普通文本）与委托后的 `redactForLog` 行为兼容，逻辑由 `LocalPrivacyRedactorTest` 覆盖。
- 无真实 API Key，云端成功路径未做端到端网络验证；脱敏与熔断由 8 个 JVM 用例覆盖。
- 旧版本已保存的 `supportsVision=true` 配置仍存在于 DataStore，但分析器已完全不读取该字段，不会产生图片上传。
