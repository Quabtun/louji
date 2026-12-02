# AI 大模型配置与快速入库 · 调试报告（2026-12-02）

## 范围

- 设置页新增「AI 大模型与快速入库」区块：启用开关、OpenAI 兼容服务商配置、连接测试、AI 快速入库。
- 新增 Android Keystore AES-256-GCM 加密的 API Key 存储，明文不落 DataStore、日志、备份或 CSV。
- 新增 OpenAI 兼容 `/chat/completions` 客户端：文本分析、Vision 图片直析、非 Vision 本地 OCR 回退、超时与协程取消。
- 建单页「粘贴运单 / 识图填单」与系统 `ACTION_SEND` 分享优先调用 AI，失败自动回退本地 `ClipboardOrderParser`。
- AI 快速入库先走 `RecordDeduplicator`（经 `RecordRepository.findDuplicateRecord`）判重，再保存并支持跳转详情。

## 实现

### 模型与校验（`data/ai/AiModels.kt`）

- `AiProviderPreset`：DeepSeek / 通义千问 / 智谱 GLM / Kimi / OpenAI / 自定义，默认 Base URL、模型与 Vision 标记按规格内置。
- `AiLlmConfig`：只含 `hasApiKey` 与脱敏 `apiKeyHint`，不向 UI 暴露明文 Key。
- `AiUrlValidator`：
  - 强制 HTTPS，拒绝账号信息、查询参数、片段、非法端口；
  - 拒绝 localhost、`.localhost`、云元数据域名；
  - 拒绝 IPv4 环回/私网/链路本地/CGNAT/保留/组播/广播地址；
  - IPv6 使用 `InetAddress` 解析后拒绝环回、未指定、链路本地、站点本地、组播、`fc00::/7`、`2001:db8::/32`、NAT64 `64:ff9b::/96`、6to4 `2002::/16`；
  - `chatCompletionsUrl()` 只拼接一次 `/chat/completions`。
- `AiExtractedRecord.toRecordDraft(defaultTrustList)`：楼层缺失时用房号首位推导，`noStairs` 缺省按项目默认 `TriState.NO`。

### 加密存储（`data/ai/SecureKeyStore.kt` / `AiConfigStore.kt`）

- 独立 `SharedPreferences("louji_ai_secure")` 只存 Base64 密文与 12 字节 IV。
- AndroidKeyStore 别名 `louji_ai_api_key_aes`，AES-256-GCM，密钥生成参数 `setRandomizedEncryptionRequired(true)`。
- 加密成功后才 `commit` 新密文；失败返回 `Result.failure`，旧密文不被覆盖或清空。
- `clearApiKey()` 清密文与 IV，并删除 Keystore 别名，便于后续重新生成密钥。
- AI 非敏感配置存独立 DataStore `"louji_ai_config"`。
- `saveConfig(...)` 的 `newApiKey` 为空时完全不触碰已存密文。
- 新增 `keyRevision` 流：Keystore 侧保存/清除后主动触发 `AiLlmConfig` 重新读取，避免「密钥已清除但 UI 仍显示已配置」的陈旧状态。

### AI 客户端（`data/ai/AiJsonParser.kt` / `AiOrderAnalyzer.kt`）

- `AiJsonParser` 无 Android 依赖：剥离 Markdown 代码块与前后废话，按字符串感知扫描最外层平衡 `{}`，容错解析并清洗长度、尾号与枚举。
- `testConnection`：最小化 `POST /chat/completions`，10 秒超时；HTTP 401/403/404/429/5xx 映射为脱敏中文提示。
- `analyze`：25 秒超时，读取最新配置与加密 Key；未启用/无 Key 返回 `NotConfigured`。
- Vision 路径：`BitmapFactory` 按 `inSampleSize` 解码、EXIF 旋转、长边压到 1024px、JPEG 质量 80；超出 1.5MB 时降质量/缩放，仍超限则回退 OCR。
- 非 Vision 路径：先 `OrderTextRecognizer.analyze(imageUri)`，把 OCR 原文与输入文本拼接后发送纯文本请求。
- OkHttp 禁用重定向；自定义 `SafeDns` 拒绝解析到环回/私网/元数据/NAT64/6to4 的域名；协程取消时立即 `call.cancel()`。
- 所有异常映射为固定用户文案，不输出 `apiKey`、请求头或原始异常消息。

### 设置页（`ui/settings/AiSettings.kt` / `SettingsScreen.kt` / `SettingsViewModel.kt`）

- 「AI 大模型与快速入库」位于「效率工具」上方：
  - 启用开关（`ai_enabled_switch`）；
  - 配置行（`settings_ai_config`）：显示当前服务商/模型、`已配置密钥`/`未配置` 胶囊与脱敏尾号；
  - 快速入库行（`settings_ai_ingest`）。
- 配置 BottomSheet：
  - 横向服务商预设芯片；
  - Base URL 实时 HTTPS/私网校验与错误文案；
  - API Key 密码输入、显隐眼睛、已保存时占位「已加密保存（留空保持不变）」、清除按钮与二次确认；
  - 模型名、Vision 开关；
  - 「测试连接」与「保存配置」均有加载态并防连点；成功绿条显示耗时，失败红条显示脱敏原因。
- 快速入库 BottomSheet：
  - 多行文本、剪贴板按钮、可选相册图片、白/黑名单紧凑切换；
  - 未启用/无 Key 时显示说明并禁用主按钮；
  - 分析中加载态；成功显示记录标签 +「查看详情」；重复显示「已存在相同记录，未重复保存」+「查看已有记录」；失败红条可重试。
- 隐私说明补充：仅在用户主动开启并配置 AI 后，待分析文字/截图才发送到用户自行填写的 HTTPS 模型接口；API Key 由 Keystore 加密保存在本机。

### AI 快速入库（`SettingsViewModel`）

1. `aiOrderAnalyzer.analyze(text, imageUri, trustList)`。
2. `AiExtractedRecord.toRecordDraft(trustList)`，空位置落为「未知位置」，明确选择的入库名单覆盖 AI 分类。
3. `repository.findDuplicateRecord(draft)` 判重：
   - 重复 -> `DuplicateFound(existingId, label)`，不导入图片、不落库；
   - 不重复 -> 有图则 `mediaStore.importFromUri` 并挂为订单截图 -> `repository.save` -> `Saved(recordId, label)`。
4. 图片读取失败仍保存文字，并在成功条提示「图片未能读取，记录仅保存了文字」。
5. 关闭弹层会取消进行中的分析协程。

### 全链路接入

- `AppContainer` 新增 `aiConfigStore`、`aiOrderAnalyzer`，`AppViewModelFactory` 透传。
- `RecordEditViewModel`：
  - `parsePastedTextForFill` 先 AI，后本地解析；
  - `recognizeImage` 先 AI，失败回到原 OCR + 解析；
  - AI 成功合并位置、房号、楼层、尾号、性别、爬楼决策、门状态、上面能否开门、会下楼、名单、爬楼说明、备注，并提示「AI 已识别并填入」；
  - 分享进入的 `SharedPayload.aiExtracted` 在表单初始化时直接合并，避免二次网络请求。
- `MainActivity.prepareSharedOrder` 优先 AI，失败后再复制图片并走 OCR + 本地解析；自动保存失败仍把 AI 结果/截图/文字交回表单。
- `OrderAutoSaver.save` 接收 `aiExtracted`，AI 字段优先、本地解析补齐订单号/分机号等未覆盖字段。
- 修复分享 intent 未消费导致的 Activity 重建重复自动保存：处理完 `ACTION_SEND`/快捷方式后清空 launch intent。

## 定向验证（最终代码，全部退出码 0）

```text
> .\gradlew.bat :app:testDebugUnitTest --tests "com.quabtun.louji.data.ai.*"
BUILD SUCCESSFUL in 8s

> .\gradlew.bat :app:assembleDebug
BUILD SUCCESSFUL in 3s

> .\gradlew.bat :app:compileDebugAndroidTestKotlin
BUILD SUCCESSFUL in 3s
```

JVM 单测结果：

| 测试类 | 用例 | 跳过 | 失败 | 错误 |
| --- | ---: | ---: | ---: | ---: |
| `AiUrlValidatorTest` | 5 | 0 | 0 | 0 |
| `AiJsonParserTest` | 8 | 0 | 0 | 0 |

`impeccable detect` 无输出，退出码 0。

## 模拟器验证（`emulator-5558`，API 35，debug arm64）

| # | 用例 | 结果 | 证据 |
| --- | --- | --- | --- |
| 1 | 设置页 AI 区块位置、开关、配置/入库入口 | 通过 | `ai-v1-03-settings-ai-section.png` |
| 2 | 配置 BottomSheet：预设、URL、Key、模型、Vision、双按钮 | 通过 | `ai-v1-04-config-sheet.png` |
| 3 | 选择 DeepSeek 一键填入 Base URL 与模型 | 通过 | `ai-v1-05-config-preset.png` |
| 4 | 输入测试 Key 保存后显示 `已配置密钥 sk-****7890` | 通过 | `ai-v1-07-config-saved.png` |
| 5 | 显式 `http://` Base URL 实时红字并禁用测试/保存 | 通过 | `ai-v1-10c-url-error.png` |
| 6 | 真实请求 DeepSeek：假 Key 返回脱敏 `HTTP 401` | 通过 | `ai-v1-09-test-result.png` |
| 7 | 保存时留空 Key，已有密文保持不变 | 通过 | `ai-v1-21-key-preserved.png` |
| 8 | 清除密钥二次确认后 UI 即时变为「未配置」 | 通过 | `ai-v1-31-clear-confirm.png`、`ai-v1-36-key-clear-refresh.png`、`ai-v1-37-row-not-configured.png` |
| 9 | 未启用/无 Key 时快速入库显示说明并禁用主按钮 | 通过 | `ai-v1-12-quick-sheet.png` |
| 10 | 启用后快速入库可提交，假 Key 返回 `HTTP 401` 红条并可重试 | 通过 | `ai-v1-14-quick-ready.png`、`ai-v1-17-quick-result.png` |
| 11 | 系统分享文字：AI 失败后本地解析自动保存并打开记录 | 通过 | `ai-v1-18-share-fallback.png` |
| 12 | 深色 + 1.3× 字号设置区 | 通过 | `ai-v1-23-settings-dark-1.3x.png`、`ai-v1-24-ai-section-dark-1.3x.png` |
| 13 | 深色 + 1.3× 字号配置面板 | 通过 | `ai-v1-25-config-dark-1.3x.png` |
| 14 | 1.3× 字号快速入库面板不裁切（图片按钮换行） | 通过 | `ai-v1-28-quick-sheet-1.3.png` |

## 密钥零泄露核对

保存测试 Key 后直接读取 debug 应用私有目录：

```xml
<map>
    <string name="api_key_cipher">eGeX...SQ==</string>
    <string name="api_key_iv">Ev4dP41MFh8P4Kle</string>
</map>
```

- `grep -R "sk-test-1234567890" /data/data/com.quabtun.louji.debug` 结果为 `NOT_FOUND`。
- DataStore `louji_ai_config.preferences_pb` 不含 Key。
- 清除后 `louji_ai_secure.xml` 为 `<map />`。
- 备份/CSV/诊断日志源码中无 `shared_prefs`、`louji_ai_secure` 或 `api_key` 引用。
- HTTP 错误文案与 UI 状态只包含状态码和脱敏说明，不包含 Key。

## 已知缺口

- 没有可用真实 API Key，因此以下成功路径未做端到端验证：
  - 大模型成功返回结构化 JSON 后的建单字段合并；
  - 快速入库 `Saved` / `DuplicateFound` 结果与「查看详情」跳转；
  - Vision 图片实际发送与压缩后服务端接受；
  - 真实 OCR + 非 Vision 模型成功路径。
- 已通过假 Key 真实请求验证 OpenAI 兼容协议、401 错误映射与本地回退；成功响应解析由 `AiJsonParserTest` 覆盖。
- 按任务要求未运行 `connectedAndroidTest` / 全量仪器化套件；仅运行 `compileDebugAndroidTestKotlin`。同步更新了 `RecordEditViewModelTest` 的构造参数，未执行该测试。
- 仅在 API 35 模拟器验证 Keystore 运行路径；未在 API 24/26 设备上实测，但使用的 Keystore/KeyGenParameterSpec API 均为 API 23+。
- 建单页「粘贴运单」未通过 adb 写入剪贴板实测（系统无 `cmd clipboard`），其 AI + 本地回退逻辑与已实测的 ACTION_SEND 路径共用 analyzer；编译通过。
