package com.quabtun.louji.util

import com.quabtun.louji.data.OcrLineBox
import com.quabtun.louji.data.OcrLineComposer
import com.quabtun.louji.data.OcrResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 空间布局分析（v2.7.2 阶段一）：小地图公开参照、左栏距离剔除、大字主地址与商家标注。
 */
class OcrLayoutAnalyzerTest {

    private fun box(
        text: String,
        left: Int,
        centerY: Int,
        height: Int = 40,
        right: Int = left + 80,
    ) = OcrLineBox(
        text = text,
        left = left,
        centerY = centerY,
        height = height,
        right = right,
    )

    private val riderLayout = OcrResult(
        rawText = "某路\n某小学\n1栋\n剩余 24分钟\n488 某巷 43号一单元\n某糕点店\n某巷 43号一单元\n货品",
        boxes = listOf(
            box("18:37 9 KB/S 62", 40, 60),
            box("某路", 50, 150),
            box("某小学", 60, 220),
            box("1栋", 70, 300),
            box("剩余 24分钟", 40, 500),
            box("488", 10, 600, height = 40, right = 40),
            box("某巷 43号一单元", 120, 600),
            box("某糕点店", 60, 660),
            box("某巷 43号一单元", 60, 720, height = 70),
            box("货品 实付¥20.9", 40, 900),
        ),
        imageWidth = 1_000,
        imageHeight = 2_000,
    )

    @Test
    fun extractsMiniMapLandmarksAndTagsOrderCard() {
        val layout = OcrLayoutAnalyzer.analyze(riderLayout)

        // 小地图公开参照：路/小学保留，状态栏与楼栋碎片剔除。
        assertTrue(layout.miniMapLandmarks.contains("某路"))
        assertTrue(layout.miniMapLandmarks.contains("某小学"))
        assertFalse(layout.miniMapLandmarks.any { it.contains("KB/S") })
        assertFalse(layout.miniMapLandmarks.contains("1栋"))

        val prompt = layout.structuredPromptText
        assertTrue(prompt.contains("[小地图周边参照]"))
        assertTrue(prompt.contains("[订单核心卡片]"))
        assertTrue("大字号主地址应带标注", prompt.contains("[大字主地址]"))
        assertTrue("商家行应带标注", prompt.contains("[疑似商家·非顾客地址]"))

        // 左栏独立距离不进核心区。
        assertFalse(layout.coreText.split("\n").any { it.trim() == "488" })
        assertTrue(layout.coreText.contains("某巷 43号一单元"))
    }

    @Test
    fun emptyBoxesFallBackToScreenshotCleaner() {
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(rawText = "收货地址：某巷 12号一单元\n尾号 4624"),
        )
        assertTrue(layout.miniMapLandmarks.isEmpty())
        assertTrue(layout.structuredPromptText.contains("[订单核心卡片]"))
        assertTrue(layout.coreText.contains("某巷 12号一单元"))
    }

    @Test
    fun leftDistanceBoxIsNotMergedIntoAddress() {
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "剩余 24分钟\n488 某巷 12号一单元",
                boxes = listOf(
                    box("剩余 24分钟", 40, 300),
                    box("488", 10, 600, right = 40),
                    box("某巷 12号一单元", 120, 600),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertFalse(layout.coreText.contains("488"))
        assertEquals("某巷 12号一单元", layout.coreText.trim())
    }

    @Test
    fun composerDropsLeftColumnDistanceOnlyWhenImageWidthKnown() {
        val boxes = listOf(
            box("488", 10, 100, right = 40),
            box("某巷 12号一单元", 120, 100),
        )
        // 已知图片宽度：左栏窄框 + 纯距离 + 明显间距 → 不拼进主地址行。
        assertEquals(
            listOf("某巷 12号一单元"),
            OcrLineComposer.compose(boxes, imageWidth = 1_000),
        )
        // 宽度未知（旧调用）：保持原行为，不误删。
        assertTrue(OcrLineComposer.compose(boxes).single().contains("488"))
    }

    // ------------------------------------------------------------------
    // v2.7.3 High：地址标签行必须落在核心区内，不能被锚点裁掉。
    // ------------------------------------------------------------------

    @Test
    fun addressLabelOnlyLayoutKeepsCustomerAddress() {
        // 没有倒计时横幅、没有尾号行，只有「收货地址：」同行标签。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "某路\n某小学\n收货地址：某巷 43号一单元401房",
                boxes = listOf(
                    box("某路", 50, 150),
                    box("某小学", 60, 220),
                    box("收货地址：某巷 43号一单元401房", 60, 900),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertTrue(
            "地址标签行必须保留在核心区：${layout.coreText}",
            layout.coreText.contains("某巷 43号一单元401房"),
        )
        assertTrue("小地图地标仍应提取", layout.miniMapLandmarks.contains("某小学"))
    }

    @Test
    fun tailAnchorLayoutKeepsLandmarksAddressAndTail() {
        // 只有尾号锚点时，紧邻尾号上方的地址行必须完整保留（v2.7.3 回归：曾整段被裁掉）。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "某路\n某小学\n某巷 43号一单元\n某**** 尾号4624",
                boxes = listOf(
                    box("某路", 50, 120),
                    box("某小学", 60, 160),
                    box("某巷 43号一单元", 60, 800),
                    box("某**** 尾号4624", 60, 860),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertTrue("地址行不得被尾号锚点裁掉：${layout.coreText}", layout.coreText.contains("某巷 43号一单元"))
        assertTrue("尾号行应保留", layout.coreText.contains("尾号4624"))
        assertTrue("小地图地标不得混进核心区", !layout.coreText.contains("某小学"))
    }

    @Test
    fun merchantTagAndHeadlineTagAreMutuallyExclusive() {
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "剩余 1分钟\n某糕点店\n某巷 43号一单元401房",
                boxes = listOf(
                    box("剩余 1分钟", 40, 300),
                    box("某糕点店", 60, 700, height = 80),
                    box("某巷 43号一单元401房", 60, 820, height = 40),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        val prompt = layout.structuredPromptText
        val merchantLine = prompt.lines().first { it.contains("某糕点店") }
        assertTrue("商家行应标注商家", merchantLine.contains("[疑似商家·非顾客地址]"))
        assertFalse("商家行不得同时被当成大字主地址", merchantLine.contains("[大字主地址]"))

        // 含户室的地址行字号再大也不是商家。
        val addressLine = prompt.lines().first { it.contains("43号一单元") }
        assertFalse("含户室的行不能标商家", addressLine.contains("[疑似商家·非顾客地址]"))
    }

    @Test
    fun bannerStackedDistanceArrowButtonAllCleanedFromCore() {
        // v2.7.4：顶部平台横幅 + 下方地图碎片 `9栋` + 倒计时 `#4` + 商家带箭头 +
        // 左栏堆叠 `488`/`m` + 大字主地址 + 右侧 `导航` + 尾号行。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "建议优先面对面交付，携手打造更省心\n9栋\n剩余 24分钟(19:02前送达) #4\n某糕点店 v\n488 m 清风巷（43号一单元401房） 导航\n张**** 尾号4624",
                boxes = listOf(
                    box("建议优先面对面交付，携手打造更省心", 60, 100),
                    box("9栋", 70, 260),
                    box("剩余 24分钟(19:02前送达) #4", 60, 380),
                    box("某糕点店 v", 60, 600),
                    box("488", 10, 720, height = 40, right = 44),
                    box("m", 30, 720, height = 40, right = 52),
                    box("清风巷（43号一单元401房）", 140, 720, height = 70, right = 880),
                    box("导航", 900, 720, right = 960),
                    box("张**** 尾号4624", 60, 800),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        val core = layout.coreText
        assertFalse("地图碎片 9栋 不得进入核心区：$core", core.contains("9栋"))
        assertFalse("倒计时不得进入核心区：$core", core.contains("剩余 24分钟"))
        assertFalse("#4 不得进入核心区：$core", core.contains("#4"))
        assertFalse("左栏距离 488 不得进入核心区：$core", core.contains("488"))
        assertFalse("孤立单位 m 不得进入核心区：$core", core.contains(" m "))
        assertFalse("右侧导航按钮不得进入核心区：$core", core.contains("导航"))
        assertTrue("大字主地址必须保留", core.contains("清风巷（43号一单元401房）"))

        val prompt = layout.structuredPromptText
        val merchantLine = prompt.lines().first { it.contains("某糕点店") }
        assertTrue("商家行应带商家标注", merchantLine.contains("[疑似商家·非顾客地址]"))
        assertFalse("商家行不得带大字主地址", merchantLine.contains("[大字主地址]"))
        val headlineLine = prompt.lines().first { it.contains("清风巷") }
        assertTrue("大字主地址应带标注", headlineLine.contains("[大字主地址]"))
    }

    @Test
    fun doneOrderDualAddressCardMergesWrapAndDropsShop() {
        // 已完成订单双地址卡：商家 + 商铺地址在上方，顾客折行嵌套括号地址在下，评价卡在底。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "订单已送达\n某甜品（糖水.小吃）\n某市某区某路1188号商铺\n1.7 km\n" +
                    "南山社区（广场街30号二单元\n601）\n对该商家满意吗？",
                boxes = listOf(
                    box("订单已送达", 60, 100),
                    box("某甜品（糖水.小吃）", 60, 200),
                    box("某市某区某路1188号商铺", 60, 300),
                    box("1.7", 10, 420, height = 40, right = 50),
                    box("km", 40, 420, height = 40, right = 70),
                    box("南山社区（广场街30号二单元", 60, 420),
                    box("601）", 60, 500),
                    box("对该商家满意吗？", 60, 620),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        val core = layout.coreText
        assertTrue(
            "折行括号应合并为一行：$core",
            core.contains("南山社区（广场街30号二单元 601）"),
        )
        assertFalse("商铺地址不得进入核心区：$core", core.contains("1188号商铺"))
        assertFalse("评价卡不得进入核心区：$core", core.contains("对该商家满意吗"))
        val prompt = layout.structuredPromptText
        val shopLine = prompt.lines().firstOrNull { it.contains("1188号商铺") }
        assertTrue(
            "商铺地址应标注商家供大模型避开：$prompt",
            shopLine != null && shopLine.contains("[疑似商家·非顾客地址]"),
        )
    }

    @Test
    fun chevronBrandWithoutFoodSuffixIsStillMerchant() {
        // 无餐饮后缀的品牌店（行尾箭头 + 下方更大的顾客地址行）也要标商家。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "订单已完成\n某饮品 v\n清风雅居3栋2单元502",
                boxes = listOf(
                    box("订单已完成", 60, 100),
                    box("某饮品 v", 60, 240, height = 36),
                    box("清风雅居3栋2单元502", 60, 420, height = 60),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        val prompt = layout.structuredPromptText
        val brandLine = prompt.lines().first { it.contains("某饮品") }
        assertTrue(
            "无后缀品牌店应标商家：$prompt",
            brandLine.contains("[疑似商家·非顾客地址]"),
        )
        assertFalse(
            "品牌店不得进入核心区（下方已有顾客地址）：${layout.coreText}",
            layout.coreText.contains("某饮品"),
        )
    }

    @Test
    fun deliveryPinFloorHintAndLandmarkOrdering() {
        // 「送」图标下方 3号楼2单元5层 → floorHint=5；地标按距送图标由近到远排序；
        // 地图 UI 噪点与隐私门牌不进入地标/核心区。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "某路\n取送路线示意，仅供参考\n送\n3号楼2单元5层\n某小学\n美团导航\n" +
                    "添加标记\n顾客所在楼是否可以上楼?\n某路101房",
                boxes = listOf(
                    box("某路", 700, 200),
                    box("取送路线示意，仅供参考", 60, 260),
                    box("送", 300, 320),
                    box("3号楼2单元5层", 260, 430),
                    box("某小学", 760, 380),
                    box("美团导航", 60, 520),
                    box("添加标记", 300, 560),
                    box("顾客所在楼是否可以上楼?", 60, 620),
                    box("某路101房", 900, 240),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertEquals("楼层参考应取送图标下方标注的层数", "5", layout.miniMapFloorHint)
        val landmarks = layout.miniMapLandmarks
        assertTrue("应含送图标紧邻地标 某路：$landmarks", landmarks.contains("某路"))
        assertTrue("应含某小学：$landmarks", landmarks.contains("某小学"))
        assertEquals(
            "送图标紧邻地标应排最前",
            "某路",
            landmarks.firstOrNull(),
        )
        assertFalse(
            "带门牌的地图边角文字不得进入地标：$landmarks",
            landmarks.any { it.contains("101房") },
        )
        val prompt = layout.structuredPromptText
        assertTrue("送达点标注应写入结构化文本：$prompt", prompt.contains("[小地图送达点标注]"))
        val core = layout.coreText
        assertFalse("地图 UI 噪点不得进入核心区：$core", core.contains("美团导航"))
        assertFalse("上楼提示不得进入核心区：$core", core.contains("是否可以上楼"))
        // 送达点标注应是完整楼栋/楼层文本，不是孤立裸数字。
        assertTrue(
            "送达点标注应含楼栋单元信息：$prompt",
            prompt.contains("[小地图送达点标注]") && prompt.contains("3号楼2单元5层"),
        )
    }

    @Test
    fun hashOnlyRowDoesNotShiftMerchantChevronDetection() {
        // 索引错位回归：`#4` 被 HASH_ONLY 过滤后，商家箭头行的 hadChevron
        // 不得偏移到下一行（否则顾客主地址会被误判成商家并从核心区剔除）。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "#4\n某品牌茶饮 v\n清风花园（3栋2单元502）\n尾号 1234",
                boxes = listOf(
                    box("#4", 60, 100),
                    box("某品牌茶饮 v", 60, 240, height = 36),
                    box("清风花园（3栋2单元502）", 60, 420, height = 56),
                    box("尾号 1234", 60, 540),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        val core = layout.coreText
        assertTrue(
            "顾客地址必须完整保留且不被误判商家：$core",
            core.contains("清风花园（3栋2单元502）"),
        )
        assertFalse("顾客地址不得带商家标注：$core", core.contains("[疑似商家·非顾客地址] 清风花园"))
        val prompt = layout.structuredPromptText
        val brandLine = prompt.lines().firstOrNull { it.contains("某品牌茶饮") }
        assertTrue(
            "带箭头商家行应正确标注：$prompt",
            brandLine != null && brandLine.contains("[疑似商家·非顾客地址]"),
        )
    }

    @Test
    fun deliveryPinNoteKeepsBuildingUnitNotBareDigit() {
        // 小地图送达点标注回归：[小地图送达点标注] 必须包含楼栋/单元与「5层」，
        // 而不是只输出裸数字 5（floorHint 仍为纯数字 5 向后兼容）。
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "送\n3号楼2单元5层",
                boxes = listOf(
                    box("送", 300, 320),
                    box("3号楼2单元5层", 260, 430),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertEquals("楼层参考应为纯数字 5", "5", layout.miniMapFloorHint)
        val noteIndex = layout.structuredPromptText.indexOf("[小地图送达点标注]")
        assertTrue("应写入送达点标注段：${layout.structuredPromptText}", noteIndex >= 0)
        val noteSection = layout.structuredPromptText.substring(noteIndex)
        assertTrue(
            "标注应含完整楼栋/楼层文本：$noteSection",
            noteSection.contains("3号楼2单元5层") && noteSection.contains("5层"),
        )
    }

    // 混排横幅行：同一地址行夹带横幅片段（#1234）时，不能整行丢弃地址正文。
    @Test
    fun bannerMixedWithAddressKeepsAddressBody() {
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "剩余 24分钟\n收货地址 幸福小区3栋2单元 #1234\n尾号 4624",
                boxes = listOf(
                    box("剩余 24分钟", 40, 500),
                    box("收货地址 幸福小区3栋2单元 #1234", 40, 800, height = 50, right = 640),
                    box("尾号 4624", 40, 1100),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertTrue(
            "剥除横幅片段后应保留地址正文：${layout.coreText}",
            layout.coreText.contains("幸福小区3栋2单元"),
        )
        assertFalse("横幅片段不应残留", layout.coreText.contains("剩余") || layout.coreText.contains("#1234"))
    }

    // 无括号长地址折行：地址主体行 + 下一行短楼栋段 → 合并为同一逻辑行。
    @Test
    fun unwrappedAddressWrapMergesNextBlockRow() {
        val layout = OcrLayoutAnalyzer.analyze(
            OcrResult(
                rawText = "剩余 24分钟\n收货地址 石门东村\n3号楼2单元\n尾号 4624",
                boxes = listOf(
                    box("剩余 24分钟", 40, 500),
                    box("收货地址 石门东村", 40, 800, height = 40, right = 240),
                    box("3号楼2单元", 40, 846, height = 40, right = 260),
                    box("尾号 4624", 40, 1100),
                ),
                imageWidth = 1_000,
                imageHeight = 2_000,
            ),
        )
        assertTrue(
            "折行地址应合并到同一逻辑行：${layout.coreText}",
            layout.coreText.contains("石门东村 3号楼2单元") ||
                layout.coreText.contains("石门东村3号楼2单元"),
        )
    }
}
