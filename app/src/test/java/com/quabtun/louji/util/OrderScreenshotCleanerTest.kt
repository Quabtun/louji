package com.quabtun.louji.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderScreenshotCleanerTest {

    private val riderPage = """
        18:37 9 KB/S 62
        5.72 5G
        某路
        1栋 反馈
        3号楼, |西北门
        某中学
        E南 6号楼
        1单元4层
        送
        |某中心 2栋
        骑行
        北一路
        建议优先面对面交付，携手打造更省心的配送体验
        剩余 24分钟(19:02前送达) #4
        某糕点店
        488 m 清风巷（43号一单元401房） 导航
        某**** 尾号4624
        货品 实付¥20.9
        某商品甲 x1 ¥12
        某商品乙1支-350ml x1 ¥15.9
        优惠 ¥10.7
        未联系 遇到问题 拍照送达 我已送达
    """.trimIndent()

    @Test
    fun trimsMapNoiseAndGoodsFromRiderPage() {
        val cleaned = OrderScreenshotCleaner.clean(riderPage)

        assertTrue("应识别为截图并裁剪", cleaned.trimmedMapNoise)
        // 地图噪点全部剔除（含合并标注行、状态栏、单个地图按钮字）。
        listOf(
            "某路", "某中学", "西北门", "1栋", "3号楼", "1单元4层", "北一路",
            "18:37 9 KB/S 62", "5.72 5G", "1栋 反馈", "E南 6号楼", "|某中心 2栋", "送",
        ).forEach { noise ->
            assertFalse("不应保留地图/状态栏噪点：$noise", cleaned.coreText.contains(noise))
        }
        // 平台横幅与货品区全部剔除
        listOf("建议优先面对面交付", "剩余 24分钟", "货品", "实付", "某商品乙", "优惠", "我已送达")
            .forEach { noise ->
                assertFalse("不应保留横幅/货品：$noise", cleaned.coreText.contains(noise))
            }
        // 订单卡核心保留：地址行去掉距离前缀与「导航」，尾号行保留
        assertTrue(cleaned.coreText.contains("清风巷（43号一单元401房）"))
        assertTrue(cleaned.coreText.contains("尾号4624"))
        assertFalse(cleaned.coreText.contains("488 m"))
        assertFalse(cleaned.coreText.contains("导航"))
    }

    @Test
    fun riderPageParsesOnlyTheCustomerDeliveryAddress() {
        val parsed = ClipboardOrderParser.parse(riderPage)

        assertEquals("清风巷 43号一单元", parsed.location)
        assertEquals("401", parsed.roomNo)
        assertEquals("4", parsed.floor)
        assertEquals("4624", parsed.phoneTail)
        assertNull("平台横幅/货品不得进入备注", parsed.remarkHint)
    }

    @Test
    fun plainShortTextPassesThroughUntouched() {
        val raw = "阳光花园 3栋 1804室 尾号 4821 放门口别敲门"
        val cleaned = OrderScreenshotCleaner.clean(raw)

        assertFalse(cleaned.trimmedMapNoise)
        assertEquals(raw, cleaned.coreText)

        val parsed = ClipboardOrderParser.parse(raw)
        assertEquals("阳光花园 3栋", parsed.location)
        assertEquals("1804", parsed.roomNo)
        assertEquals("18", parsed.floor)
        assertEquals("4821", parsed.phoneTail)
        assertEquals("别敲门", parsed.remarkHint)
    }

    @Test
    fun detectsMerchantShopNamesButNotDeliveryAddresses() {
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某糕点店"))
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某小厨"))
        assertFalse(OrderScreenshotCleaner.isLikelyMerchantLine("清风巷（43号一单元401房）"))
        assertFalse(OrderScreenshotCleaner.isLikelyMerchantLine("阳光花园3栋1804室"))
        assertFalse(OrderScreenshotCleaner.isLikelyMerchantLine("人民广场"))
    }

    @Test
    fun standaloneDistanceAndStatusLinesAreNoise() {
        assertFalse(OrderScreenshotCleaner.clean("488 m\n某巷 12号\n尾号 4624").coreText.contains("488 m"))
        assertFalse(OrderScreenshotCleaner.clean("5.72\n某巷 12号").coreText.contains("5.72"))
        // 纯整数可能是房号（4 位不会命中电量状态栏），不能被当作距离噪点删掉。
        assertTrue(OrderScreenshotCleaner.clean("1804\n某巷 12号").coreText.contains("1804"))
    }

    @Test
    fun mergedOverlayAndStatusNoiseAboveAddressLabelStillTriggersTrim() {
        // v2.7.1 Medium #10：合并标注行/状态栏行也算「像截图」，地址标签上方有它们时必须裁掉。
        val raw = """
            18:37 9 KB/S 62
            1栋 反馈
            3号楼, |西北门
            收货地址：某巷 12号一单元
            尾号 4624
        """.trimIndent()
        val cleaned = OrderScreenshotCleaner.clean(raw)
        assertTrue("合并标注/状态栏应触发裁剪", cleaned.trimmedMapNoise)
        assertFalse(cleaned.coreText.contains("1栋 反馈"))
        assertFalse(cleaned.coreText.contains("9 KB/S"))
        assertTrue(cleaned.coreText.contains("某巷 12号一单元"))
    }

    @Test
    fun fallbackPathAlsoDropsStatusAndDistanceNoise() {
        // 无任何锚点、kept 为空走 fallback：状态栏与独立距离行同样不得残留。
        val raw = """
            5.72 5G
            488 m
            某巷 12号一单元
        """.trimIndent()
        val cleaned = OrderScreenshotCleaner.clean(raw)
        assertFalse(cleaned.coreText.contains("5.72 5G"))
        assertFalse(cleaned.coreText.contains("488 m"))
        assertTrue(cleaned.coreText.contains("某巷 12号一单元"))
    }

    @Test
    fun splitDistanceResidueIsStripped() {
        // v2.7.2：OCR 把距离拆到主地址中间（488某巷 m 43号一单元）时同时移除数字与孤立单位。
        assertEquals(
            "某巷 43号一单元",
            OrderScreenshotCleaner.stripSplitDistanceNoise("488某巷 m 43号一单元"),
        )
        assertEquals(
            "某路 12号",
            OrderScreenshotCleaner.stripSplitDistanceNoise("320某路 km 12号"),
        )
        // 正常门牌不受影响。
        assertEquals(
            "某巷 43号一单元",
            OrderScreenshotCleaner.stripSplitDistanceNoise("某巷 43号一单元"),
        )
    }

    @Test
    fun splitDistanceCleaningKeepsLegitDoorplateAndDropsStrayUnit() {
        // v2.7.3 Medium：无空格黏连时数字与单位都要清掉。
        assertEquals(
            "清风巷 43号一单元",
            OrderScreenshotCleaner.stripSplitDistanceNoise("488清风巷m43号一单元"),
        )
        // 行尾孤立单位（`m`）必须清掉，不能残留。
        assertEquals(
            "清风巷",
            OrderScreenshotCleaner.stripSplitDistanceNoise("488清风巷 m"),
        )
        // 英文字母楼栋后缀不是距离单位，必须原样保留。
        assertEquals(
            "102号楼 M座",
            OrderScreenshotCleaner.stripSplitDistanceNoise("102号楼 M座"),
        )
        // 合法门牌前缀不得被当距离剥掉。
        assertEquals(
            "102号楼 3单元",
            OrderScreenshotCleaner.stripSplitDistanceNoise("102号楼 3单元"),
        )
    }

    @Test
    fun merchantLineStripsArrowAndBranchSuffix() {
        // 行尾下拉箭头 / 括号分店后缀剥离后再判商家。
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某糕点店 v"))
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某小吃馆(分店) >"))
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某小吃馆（二店）"))
        // 含户室的真实地址不误判商家。
        assertFalse(OrderScreenshotCleaner.isLikelyMerchantLine("某奶茶店旁 2单元301房"))
    }

    @Test
    fun categoryBracketAndShopAddressLinesAreMerchants() {
        // 品类括号（糖水.小吃）剥离后命中甜品；商铺门面尾词直接命中。
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某甜品（糖水.小吃）"))
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某小厨（木桶饭.某店）"))
        assertTrue(OrderScreenshotCleaner.isLikelyMerchantLine("某市某区某路1188号商铺"))
        // 含户室的真实地址（1单元 + 201）绝不误判商家。
        assertFalse(OrderScreenshotCleaner.isLikelyMerchantLine("新安东街24号1单元 201"))
    }

    @Test
    fun doneOrderAndRatingCardsAreUiNoise() {
        // 已完成订单的状态行与评价卡都是 UI 噪点。
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("取送路线示意，仅供参考"))
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("顾客所在楼是否可以上楼?"))
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("商家出餐慢，已延长 12 分钟"))
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("美团导航"))
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("添加标记"))
        assertTrue(OrderScreenshotCleaner.isUiNoiseLine("已对商家匿名"))
        // 真实地址不受影响。
        assertFalse(OrderScreenshotCleaner.isUiNoiseLine("南山社区 广场街30号二单元"))
    }

    @Test
    fun leadDistanceBeforeAddressIsStrippedButDoorplateKept() {
        // 行首 2–4 位数字 + 空格 + 明确地名 → 剥除距离数字；门牌 `102号楼 M座` 原样保留。
        assertEquals("清风巷 43号", OrderScreenshotCleaner.cleanLine("488 清风巷 43号"))
        assertEquals("102号楼 M座", OrderScreenshotCleaner.cleanLine("102号楼 M座"))
    }
}
