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
}
