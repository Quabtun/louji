# v2.7.4 发布验证报告（2026-12-14）

## 版本信息

| 项 | 值 |
|---|---|
| versionName | 2.7.3 → **2.7.4** |
| versionCode | 43 → **44** |
| 提交 | `2fa9ff8` feat: v2.7.4 地图浮层/识图清洗/地图搜点位与点位编辑 |
| Tag | `v2.7.4` |
| Release | https://github.com/Quabtun/louji/releases/tag/v2.7.4 （Latest） |

## 发布资产（6 个）

| 资产 | 字节 | SHA-256 |
|---|---|---|
| louji-v2.7.4.apk | 106,371,662 | `5af2844932998a19f64c7d9055585601e4a40c5673057e03ff65ed1bf5e40947` |
| louji-v2.7.4-arm64-v8a.apk | 53,077,290 | `cadb80e8193f67150dd9cc58f30414b9d72f6ce6cf25d475c5a4f50f04636b39` |
| louji-v2.7.4-armeabi-v7a.apk | 40,963,142 | `e449825b86130d12cfcfe4c0f2c322cad1866b91aa7ea777e126a0e2d91ca3a8` |

签名校验（apksigner）：SHA-256 `48d7799eeff1bba3c3da9f63102365431ca6272042343ac9d8197113276525bd`、
SHA-1 `6c5edc27028a8e6db0fae9dfe5511c490f6f361a`，与 v2.7.0–v2.7.3 完全一致。

## 测试门禁

| 门禁 | 结果 |
|---|---|
| `:app:testDebugUnitTest`（全量） | **247 条 / 32 类，0 失败 0 错误** |
| `:app:lintDebug` | BUILD SUCCESSFUL，**0 error**（23 warning，与基线一致） |
| `:app:connectedDebugAndroidTest`（API 35，LouJiAudit） | **82 条，0 失败**，BUILD SUCCESSFUL 1m46s |
| 定向验证命令 1（7 类） | 104 条，0 失败，exit=0 |
| 定向验证命令 2（编译） | BUILD SUCCESSFUL，exit=0 |
| Mimosa deep scan | **0 findings**，seal `sha256:4c522d4b…1e3f` |

## 覆盖安装验证（2.7.3 → 2.7.4）

- 基线：先装 2.7.3（versionCode 43），白名单 2 条（`Dip X1`，11-04 18:36）
- `adb install -r louji-v2.7.4-arm64-v8a.apk` → Success，versionCode **44** / 2.7.4
- 冷启动后：白名单仍 **2** 条、黑名单 **0**，两条记录的位置/名单/时间戳与升级前逐条一致
- Room 仍为 v8，未触发迁移

## 本轮修复范围（4 大问题）

1. **编辑页地图浮层**：同窗 TextureMapView 浮层替代独立 Dialog，消除黑屏/拖不动；三级兜底居中。
2. **图片识图清洗**：横幅锚点取最靠下、左栏多段距离与右侧按钮剥除、商家箭头/分店后缀、跨行地址拼接、主地址房号优先、AI 备注补齐。
3. **地图搜索已有点位与点位修改**：搜索面向全量记录（尾号/房号/多词元/去空格），三段分组面板；标点热区 ≥48dp + 28dp 像素吸附；新增「编辑记录」直达与点位总览列表。
4. **免爬门状态链路**：分类默认/语音/AI 合并/秒存/分享入库统一收口。

## 说明

- 本轮任务规格的 In Scope 未包含 `app/build.gradle.kts`，但用户明确要求「发布更新」，版本号 bump 是发布的必要步骤，故仅改动 `versionCode`/`versionName` 两行，未触碰签名/权限/依赖。
- 全量单测首次运行时 Gradle test worker 崩溃（`Connection refused` / `Unexpected type tag 71`，0 失败但 XML 不完整），按既有处置 `--stop` + 清结果 + `--max-workers=1` 重跑后 32 类 247 条全部写出且 0 失败。
- 两次 commit/push 时 Mimosa hook 报告扫描结论不完整，已在发布后补跑完整 deep 扫描（0 findings）。
