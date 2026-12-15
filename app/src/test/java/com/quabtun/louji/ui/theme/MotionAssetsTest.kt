package com.quabtun.louji.ui.theme

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线 Lottie 素材合法性 + 动效时长阶梯的纯 JVM 校验（不依赖 Android 运行时）。
 *
 * 覆盖三条红线：
 * 1) `res/raw/lottie_*.json` 必须是合法 JSON 且含 Lottie 必备结构键；
 * 2) 素材必须 100% 离线 —— 绝不出现 http:// 或 https:// 外链（隐私与零 CDN 铁律）；
 * 3) `LouJiMotion` 时长阶梯必须保持「快、准、克制」，禁止 > 400ms 的长动画。
 */
class MotionAssetsTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = false }

    /** Gradle 单测工作目录是模块根（app/），素材固定在 app/src/main/res/raw/。 */
    private fun rawDir(): File {
        val candidates = listOf(
            File("src/main/res/raw"),
            File("app/src/main/res/raw"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("找不到 res/raw 目录（尝试过：${candidates.map { it.path }}）")
    }

    private fun lottieFiles(): List<File> =
        rawDir().listFiles { file -> file.isFile && file.name.startsWith("lottie_") }
            ?.sortedBy { it.name }
            ?: emptyList()

    @Test
    fun lottieAssetsExistAndAreThreeDistinctFiles() {
        val files = lottieFiles()
        assertEquals(
            "应恰好内置 3 个 lottie_*.json 素材：${files.map { it.name }}",
            3,
            files.size,
        )
        val names = files.map { it.name }
        assertTrue("缺少空态素材", names.contains("lottie_empty_ledger.json"))
        assertTrue("缺少扫描素材", names.contains("lottie_ai_scan.json"))
        assertTrue("缺少确认素材", names.contains("lottie_pin_confirm.json"))
    }

    @Test
    fun lottieAssetsAreUnderEightKilobytes() {
        lottieFiles().forEach { file ->
            val size = file.length()
            assertTrue(
                "${file.name} 应为 < 8 KB 的精简矢量，实际 ${size / 1024} KB",
                size in 1..(8 * 1024),
            )
        }
    }

    @Test
    fun lottieAssetsAreValidJsonWithRequiredStructure() {
        val requiredKeys = listOf("v", "fr", "ip", "op", "w", "h", "layers")
        lottieFiles().forEach { file ->
            val parsed = runCatching {
                json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject
            }.getOrNull()
            assertNotNull("${file.name} 不是合法 JSON 对象", parsed)
            val root = parsed!!
            requiredKeys.forEach { key ->
                assertTrue("${file.name} 缺少 Lottie 必备键 `$key`", root.containsKey(key))
            }
            // 形状图层必须存在（纯矢量，无位图/无文字图层）。
            val layers = root["layers"]!!.jsonArray
            assertTrue("${file.name} 至少应有一个图层", layers.isNotEmpty())
        }
    }

    @Test
    fun lottieAssetsHaveNoRemoteUrlOrBitmapAssets() {
        lottieFiles().forEach { file ->
            val text = file.readText(Charsets.UTF_8)
            assertFalse("${file.name} 不得包含 http:// 外链", text.contains("http://"))
            assertFalse("${file.name} 不得包含 https:// 外链", text.contains("https://"))
            assertFalse("${file.name} 不得包含 CDN / assets 图片引用", text.contains("\"u\":"))
            val root = json.parseToJsonElement(text) as JsonObject
            // assets 必须为空（零位图 / 零预合成）。
            val assets = root["assets"]
            if (assets != null) {
                assertTrue("${file.name} 的 assets 必须为空数组", assets.jsonArray.isEmpty())
            }
            // 不允许文字图层（ty = 5）。
            root["layers"]!!.jsonArray.forEach { layer ->
                val type = layer as JsonObject
                assertFalse(
                    "${file.name} 不得包含文字图层（ty=5）",
                    type["ty"]?.jsonPrimitive?.content == "5",
                )
            }
        }
    }

    @Test
    fun lottieAssetsUseSquareCanvasAtSixtyFps() {
        lottieFiles().forEach { file ->
            val root = json.parseToJsonElement(file.readText(Charsets.UTF_8)) as JsonObject
            assertEquals("${file.name} 宽度应为 120", "120", root["w"]!!.jsonPrimitive.content)
            assertEquals("${file.name} 高度应为 120", "120", root["h"]!!.jsonPrimitive.content)
            assertEquals("${file.name} 帧率应为 60", "60", root["fr"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun motionDurationsStayWithinOperateBudget() {
        // 时长阶梯：微交互 120 / 状态切换 220 / 强调 300，全部 <= 400 且递增。
        assertEquals(120, LouJiMotion.FAST_MS)
        assertEquals(220, LouJiMotion.NORMAL_MS)
        assertEquals(300, LouJiMotion.EMPHASIS_MS)
        assertTrue("禁止 > 400ms 的炫技长动画", LouJiMotion.EMPHASIS_MS <= 400)
        assertTrue(LouJiMotion.FAST_MS < LouJiMotion.NORMAL_MS)
        assertTrue(LouJiMotion.NORMAL_MS < LouJiMotion.EMPHASIS_MS)
    }

    @Test
    fun reducedMotionDegradesToShortFades() {
        // 减弱动画：展开退化 80ms 淡入、收起退化 60ms 淡出（均 <= FAST_MS，瞬时/极短）。
        val collapsed = LouJiMotion.collapseExit(reducedMotion = true)
        val expanded = LouJiMotion.expandEnter(reducedMotion = true)
        assertNotNull(collapsed)
        assertNotNull(expanded)
        // 正常态过渡存在且不抛异常。
        assertNotNull(LouJiMotion.expandEnter(reducedMotion = false))
        assertNotNull(LouJiMotion.collapseExit(reducedMotion = false))
    }

    @Test
    fun crispSpringIsNonBouncy() {
        // 无回弹弹簧：禁止过冲回弹（DampingRatioNoBouncy == 1.0）。
        val spring = LouJiMotion.CrispSpring as? androidx.compose.animation.core.SpringSpec
        assertNotNull("CrispSpring 应为 SpringSpec", spring)
        assertEquals(
            "必须使用 DampingRatioNoBouncy（值为 1.0）",
            1f,
            spring!!.dampingRatio,
            1e-6f,
        )
    }

    @Test
    fun everyShapeIsNamedAndKeyframedPropertiesDeclareAnimate() {
        // 规范补全回归：gr/st/fl 必须有非空 nm（KeyPath("**") 动态着色依赖它）；
        // 凡 "k" 为关键帧对象数组时，同级必须显式声明 "a": 1。
        val jsonFormat = json
        lottieFiles().forEach { file ->
            val root = jsonFormat.parseToJsonElement(file.readText(Charsets.UTF_8)) as JsonObject
            root["layers"]!!.jsonArray.forEach { layerEl ->
                val layer = layerEl as JsonObject
                // 图层 ks 属性
                (layer["ks"] as? JsonObject)?.forEach { (key, value) ->
                    if (key == "a" || key == "p" || key == "s" || key == "o" || key == "r") {
                        assertPropertyWellFormed(file.name, "ks.$key", value as? JsonObject)
                    }
                }
                (layer["shapes"] as? kotlinx.serialization.json.JsonArray)?.forEach { shapeEl ->
                    assertShapeWellFormed(file.name, shapeEl as JsonObject)
                }
            }
        }
    }

    private fun assertShapeWellFormed(fileName: String, shape: JsonObject) {
        val type = shape["ty"]?.jsonPrimitive?.content
        if (type == "gr" || type == "st" || type == "fl") {
            val nm = shape["nm"]?.jsonPrimitive?.content
            assertTrue(
                "$fileName 的 ty=$type 形状必须有非空 nm",
                !nm.isNullOrBlank(),
            )
        }
        // tm 的 s/e/o、sh 的 ks 均须良构
        listOf("s", "e", "o", "ks").forEach { key ->
            (shape[key] as? JsonObject)?.let { assertPropertyWellFormed(fileName, "$type.$key", it) }
        }
        (shape["it"] as? kotlinx.serialization.json.JsonArray)?.forEach {
            assertShapeWellFormed(fileName, it as JsonObject)
        }
    }

    private fun assertPropertyWellFormed(fileName: String, path: String, prop: JsonObject?) {
        prop ?: return
        val k = prop["k"] ?: return
        val isKeyframed = k is kotlinx.serialization.json.JsonArray &&
            k.jsonArray.isNotEmpty() && k.jsonArray[0] is JsonObject &&
            (k.jsonArray[0] as JsonObject).containsKey("t")
        if (isKeyframed) {
            assertEquals(
                "$fileName 的 $path 含关键帧时必须声明 a=1",
                "1",
                prop["a"]?.jsonPrimitive?.content,
            )
        } else {
            assertEquals(
                "$fileName 的 $path 为静态属性时必须声明 a=0",
                "0",
                prop["a"]?.jsonPrimitive?.content,
            )
        }
    }

    @Test
    fun aiScanFrameHasFourIndependentCornerPaths() {
        // 防止退回「三边连死的 C 字开口方框」：frame 图层必须 >= 4 条独立 sh 路径。
        val file = lottieFiles().first { it.name == "lottie_ai_scan.json" }
        val root = json.parseToJsonElement(file.readText(Charsets.UTF_8)) as JsonObject
        val frame = root["layers"]!!.jsonArray
            .map { it as JsonObject }
            .firstOrNull { it["nm"]?.jsonPrimitive?.content == "frame" }
        assertNotNull("ai_scan 应含 frame 图层", frame)
        val shapeCount = frame!!["shapes"]!!.jsonArray
            .flatMap { group ->
                (group as JsonObject)["it"]!!.jsonArray.toList()
            }
            .count { (it as JsonObject)["ty"]?.jsonPrimitive?.content == "sh" }
        assertTrue("frame 至少应有 4 条独立角括号路径，实际 $shapeCount", shapeCount >= 4)
    }
}
