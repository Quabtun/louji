package com.quabtun.louji.util

import com.quabtun.louji.model.Gender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardOrderParserTest {
    @Test
    fun parsesLabeledOrderText() {
        val parsed = ClipboardOrderParser.parse(
            """
            订单号：D5566
            收货地址：江景苑 2 栋
            楼层：21层
            房号：2103
            王女士 尾号 2145
            """.trimIndent(),
        )

        assertEquals("江景苑 2 栋", parsed.location)
        assertEquals("D5566", parsed.orderNo)
        assertEquals("2145", parsed.phoneTail)
        assertEquals("21", parsed.floor)
        assertEquals("2103", parsed.roomNo)
        assertEquals(Gender.FEMALE, parsed.gender)
        assertFalse(parsed.isEmpty)
    }

    @Test
    fun parsesAddressRoomPhoneAndGenderWithoutFloorFalsePositive() {
        val parsed = ClipboardOrderParser.parse(
            """
            阳光花园3号楼2单元501室
            李先生 13812344821
            """.trimIndent(),
        )

        assertEquals("阳光花园3号楼2单元", parsed.location)
        assertEquals("5", parsed.floor)
        assertEquals("501", parsed.roomNo)
        assertEquals("4821", parsed.phoneTail)
        assertEquals(Gender.MALE, parsed.gender)
    }

    @Test
    fun parsesFloorSuffixAndDashedRoom() {
        val parsed = ClipboardOrderParser.parse("7F · 2-301 尾号 4821")

        assertEquals("7", parsed.floor)
        assertEquals("2-301", parsed.roomNo)
        assertEquals("4821", parsed.phoneTail)
    }

    @Test
    fun dateIsNotMistakenForRoom() {
        val parsed = ClipboardOrderParser.parse("日期 2026-11-04")

        assertNull(parsed.roomNo)
        assertTrue(parsed.isEmpty)
    }

    @Test
    fun unrecognizedTextDoesNotInventFields() {
        val parsed = ClipboardOrderParser.parse("今天下午三点送到，辛苦了")

        assertTrue(parsed.isEmpty)
        assertNull(parsed.location)
        assertNull(parsed.orderNo)
    }

    @Test
    fun parsesSingleLineLabeledOrder() {
        val parsed = ClipboardOrderParser.parse(
            "收货地址：江景苑 2 栋 楼层：21层 房号：2103 订单号：D5566 王女士 尾号 2145",
        )

        assertEquals("江景苑 2 栋", parsed.location)
        assertEquals("21", parsed.floor)
        assertEquals("2103", parsed.roomNo)
        assertEquals("D5566", parsed.orderNo)
        assertEquals("2145", parsed.phoneTail)
        assertEquals(Gender.FEMALE, parsed.gender)
    }

    @Test
    fun parsesOcrStyleNoisyText() {
        // OCR 常把冒号后空格吞掉、并引入多余空行/空格。
        val parsed = ClipboardOrderParser.parse(
            "订单号:D5566\n\n收货地址: 江景苑 2 栋\n楼层: 21 层\n房号:2103\n王女士 尾号 2145",
        )

        assertEquals("D5566", parsed.orderNo)
        assertEquals("江景苑 2 栋", parsed.location)
        assertEquals("21", parsed.floor)
        assertEquals("2103", parsed.roomNo)
        assertEquals("2145", parsed.phoneTail)
        assertEquals(Gender.FEMALE, parsed.gender)
    }

    @Test
    fun extractsVirtualNumberExtension() {
        val a = ClipboardOrderParser.parse("138****1234转5678 阳光花园3栋")
        assertEquals("1234", a.phoneTail)
        assertEquals("5678", a.phoneExt)

        val b = ClipboardOrderParser.parse("13812349876-5678")
        assertEquals("9876", b.phoneTail)
        assertEquals("5678", b.phoneExt)

        val c = ClipboardOrderParser.parse("手机尾号4821 分机号 902")
        assertEquals("4821", c.phoneTail)
        assertEquals("902", c.phoneExt)
    }

    @Test
    fun splitsCompoundAddressIntoBuildingFloorRoom() {
        val a = ClipboardOrderParser.parse("阳光花园三期12栋2单元1804室")
        assertEquals("阳光花园三期12栋2单元", a.location)
        assertEquals("18", a.floor)
        assertEquals("1804", a.roomNo)

        val b = ClipboardOrderParser.parse("锦绣公寓B座7楼702")
        assertEquals("锦绣公寓B座", b.location)
        assertEquals("7", b.floor)
        assertEquals("702", b.roomNo)

        val c = ClipboardOrderParser.parse("老城小区3号楼B1-105")
        assertEquals("老城小区3号楼", c.location)
        assertEquals("B1", c.floor)
        assertEquals("B1-105", c.roomNo)
    }

    @Test
    fun splitsRoomImmediatelyAfterBuildingMarkerWithoutSeparator() {
        val a = ClipboardOrderParser.parse("阳光花园3栋1804")
        assertEquals("阳光花园3栋", a.location)
        assertEquals("18", a.floor)
        assertEquals("1804", a.roomNo)

        val b = ClipboardOrderParser.parse("锦绣公寓B座702")
        assertEquals("锦绣公寓B座", b.location)
        assertEquals("7", b.floor)
        assertEquals("702", b.roomNo)

        val c = ClipboardOrderParser.parse("阳光花园3号楼2单元501")
        assertEquals("阳光花园3号楼2单元", c.location)
        assertEquals("5", c.floor)
        assertEquals("501", c.roomNo)
    }

    @Test
    fun deriveFloorFromRoomHandlesPrefixesAndMultiDigitRooms() {
        // 4 位纯数字取前 2 位
        assertEquals("18", ClipboardOrderParser.deriveFloorFromRoom("1804"))
        assertEquals("12", ClipboardOrderParser.deriveFloorFromRoom("1203"))
        assertEquals("25", ClipboardOrderParser.deriveFloorFromRoom("2506"))
        // 4 位带前导零：0104 → 1（不能落成「01」）；0004 → 0 层不存在 → null
        assertEquals("1", ClipboardOrderParser.deriveFloorFromRoom("0104"))
        assertEquals("5", ClipboardOrderParser.deriveFloorFromRoom("0502"))
        assertNull(ClipboardOrderParser.deriveFloorFromRoom("0004"))
        // 3 位纯数字取前 1 位
        assertEquals("3", ClipboardOrderParser.deriveFloorFromRoom("302"))
        assertEquals("6", ClipboardOrderParser.deriveFloorFromRoom("601"))
        // 字母前缀剥离后按 3 位处理
        assertEquals("5", ClipboardOrderParser.deriveFloorFromRoom("A502"))
        // 短横线：纯数字左侧 → 取右侧房号段推导
        assertEquals("3", ClipboardOrderParser.deriveFloorFromRoom("2-301"))
        // 短横线：「字母+数字」楼栋前缀 → 直接作楼层
        assertEquals("B1", ClipboardOrderParser.deriveFloorFromRoom("B1-105"))
        assertEquals("B2", ClipboardOrderParser.deriveFloorFromRoom("b2-201"))
        // 1–2 位纯数字或不含数字：不猜
        assertNull(ClipboardOrderParser.deriveFloorFromRoom("05"))
        assertNull(ClipboardOrderParser.deriveFloorFromRoom("12"))
        assertNull(ClipboardOrderParser.deriveFloorFromRoom("无数字"))
        assertNull(ClipboardOrderParser.deriveFloorFromRoom(""))
        assertNull(ClipboardOrderParser.deriveFloorFromRoom(null))
    }

    @Test
    fun labelsOnlyExposeFieldsTheSimplifiedFormShows() {
        val labels = ClipboardOrderParser.parse(
            "订单号：D5566\n收货地址：江景苑 2 栋\n房号：2103\n分机号：902\n王女士 尾号 2145 放门口",
        ).labels()

        assertEquals(listOf("位置", "尾号", "楼层", "房号", "性别"), labels)
    }

    @Test
    fun keepsBuildingNumbersOutOfRooms() {
        val parsed = ClipboardOrderParser.parse("阳光花园12号院3号楼")

        assertNull(parsed.roomNo)
        assertEquals("阳光花园12号院3号楼", parsed.location)
    }

    @Test
    fun readsCrossLineLabelsWithoutColon() {
        val parsed = ClipboardOrderParser.parse(
            """
            美团外卖
            收货地址
            江景苑 2 栋
            订单号
            D5566
            房号
            2103
            """.trimIndent(),
        )

        assertEquals("江景苑 2 栋", parsed.location)
        assertEquals("D5566", parsed.orderNo)
        assertEquals("2103", parsed.roomNo)
    }

    @Test
    fun toleratesOcrSpacesInsideLabelsAndNumbers() {
        val parsed = ClipboardOrderParser.parse(
            "收货地址：江景苑 2 栋 楼 层 ： 2 1 房 号 ： 2 1 0 3 尾 号 ： 4 8 2 1",
        )

        assertEquals("江景苑 2 栋", parsed.location)
        assertEquals("21", parsed.floor)
        assertEquals("2103", parsed.roomNo)
        assertEquals("4821", parsed.phoneTail)
    }

    @Test
    fun acceptsPrivacyMaskStarVariants() {
        assertEquals("1234", ClipboardOrderParser.parse("138＊＊1234").phoneTail)
        assertEquals("1234", ClipboardOrderParser.parse("138××1234").phoneTail)
        assertEquals("1234", ClipboardOrderParser.parse("138••1234").phoneTail)
        assertEquals("1234", ClipboardOrderParser.parse("138 **** 1234").phoneTail)
    }

    @Test
    fun readsPlatformOrderIdentifiers() {
        assertEquals("12", ClipboardOrderParser.parse("订单 #12").orderNo)
        assertEquals("8899001122", ClipboardOrderParser.parse("流水号 8899001122").orderNo)
        assertEquals("4455", ClipboardOrderParser.parse("取货码 4455").orderNo)
    }

    @Test
    fun mergedVisualRowKeepsAddressWhenRoomLabelFollows() {
        val parsed = ClipboardOrderParser.parse("收货地址 江景苑2栋 房号2103")

        assertEquals("江景苑2栋", parsed.location)
        assertEquals("2103", parsed.roomNo)
        assertEquals("21", parsed.floor)
    }

    @Test
    fun parsesMixedChineseAndDigitsLayout() {
        val parsed = ClipboardOrderParser.parse(
            "美团外卖 #18\n江景苑2栋1804室 王女士 138＊＊4821 21层 D5566 送到门口",
        )

        assertEquals("江景苑2栋", parsed.location)
        assertEquals("1804", parsed.roomNo)
        assertEquals("21", parsed.floor)
        assertEquals("4821", parsed.phoneTail)
        assertEquals("18", parsed.orderNo)
        assertEquals(Gender.FEMALE, parsed.gender)
        assertEquals(
            com.quabtun.louji.model.DeliveryMethod.DOORSTEP,
            parsed.deliveryMethod,
        )
    }

    @Test
    fun mapsDeliveryPreferencesAndRemarkHints() {        assertEquals(
            com.quabtun.louji.model.DeliveryMethod.LOCKER,
            ClipboardOrderParser.parse("放外卖柜").deliveryMethod,
        )
        assertEquals(
            com.quabtun.louji.model.DeliveryMethod.COME_DOWN,
            ClipboardOrderParser.parse("客户会下楼拿").deliveryMethod,
        )
        assertEquals(
            com.quabtun.louji.model.DeliveryMethod.DOORSTEP,
            ClipboardOrderParser.parse("放门口，别敲门").deliveryMethod,
        )
        val hint = ClipboardOrderParser.parse("放鞋架 别按铃 家里有狗").remarkHint
        assertEquals("别按铃、家里有狗", hint)
    }

    @Test
    fun splitsBracketWrappedCompoundAddress() {
        val a = ClipboardOrderParser.splitAddress("清风巷（43号一单元401房）")
        assertEquals("清风巷 43号一单元", a.location)
        assertEquals("401", a.roomNo)
        assertEquals("4", a.floor)

        val b = ClipboardOrderParser.splitAddress("488 m 幸福小区(2栋602房) 导航")
        assertEquals("幸福小区 2栋", b.location)
        assertEquals("602", b.roomNo)
        assertEquals("6", b.floor)

        val c = ClipboardOrderParser.splitAddress("阳光花园（1804室）")
        assertEquals("阳光花园", c.location)
        assertEquals("1804", c.roomNo)
        assertEquals("18", c.floor)
    }

    @Test
    fun parses401RoomSuffix() {
        val parsed = ClipboardOrderParser.parse("清风巷 43号一单元401房 尾号4624")

        assertEquals("清风巷 43号一单元", parsed.location)
        assertEquals("401", parsed.roomNo)
        assertEquals("4", parsed.floor)
        assertEquals("4624", parsed.phoneTail)
    }

    @Test
    fun riderOrderPageIgnoresMapNoiseAndGoods() {
        val parsed = ClipboardOrderParser.parse(
            """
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
            9栋
            建议优先面对面交付，携手打造更省心的配送体验
            剩余 24分钟(19:02前送达) #4
            某糕点店
            488 m 清风巷（43号一单元401房） 导航
            闵**** 尾号4624
            货品 实付¥20.9
            某商品甲 x1 ¥12
            某商品乙1支-350ml x1 ¥15.9
            优惠 ¥10.7
            未联系 遇到问题 拍照送达 我已送达
            """.trimIndent(),
        )

        assertEquals("清风巷 43号一单元", parsed.location)
        assertEquals("401", parsed.roomNo)
        assertEquals("4", parsed.floor)
        assertEquals("4624", parsed.phoneTail)
        assertNull(parsed.remarkHint)
    }

    @Test
    fun bracketRoomWithoutSuffixIsStillExtracted() {
        val a = ClipboardOrderParser.splitAddress("清风巷（12号一单元401）")
        assertEquals("清风巷 12号一单元", a.location)
        assertEquals("401", a.roomNo)
        assertEquals("4", a.floor)

        val b = ClipboardOrderParser.parse("某小区 3楼 318")
        assertEquals("某小区", b.location)
        assertEquals("318", b.roomNo)
        assertEquals("3", b.floor)
    }

    @Test
    fun letterPrefixedRoomsAreExtracted() {
        val parsed = ClipboardOrderParser.parse("某公寓 B座 A502房 尾号 4821")
        assertEquals("某公寓 B座", parsed.location)
        assertEquals("A502", parsed.roomNo)
        assertEquals("5", parsed.floor)
        assertEquals("4821", parsed.phoneTail)

        val bare = ClipboardOrderParser.parse("某工业园 3楼 318")
        assertEquals("318", bare.roomNo)
    }

    @Test
    fun distancePrefixWithoutSpaceIsStripped() {
        // v2.7.1 Medium #10：无空格黏连的距离前缀也要清掉。
        val a = ClipboardOrderParser.splitAddress("488m某巷 12号一单元")
        assertEquals("某巷 12号一单元", a.location)

        val b = ClipboardOrderParser.splitAddress("1.2公里某小区 3栋")
        assertEquals("某小区 3栋", b.location)
    }

    @Test
    fun yearIsNeverMistakenForRoom() {
        // v2.7.1 Medium #10：末尾年份（2020..2035）不能当房号（留在 location 里无害）。
        val a = ClipboardOrderParser.splitAddress("某小区 3栋 2025")
        assertNull("年份不得被当成房号", a.roomNo)
        assertTrue(a.location.orEmpty().contains("某小区 3栋"))

        val b = ClipboardOrderParser.splitAddress("某小区 3栋 1804")
        assertEquals("1804", b.roomNo)
    }

    @Test
    fun industrialParkAddressScoresAsStrongLocation() {
        // v2.7.1 Medium #10：园区类地址与 addressKeyword 一致，能胜出成为 location。
        val parsed = ClipboardOrderParser.parse(
            """
            某科技园
            某工业园 5栋 302
            """.trimIndent(),
        )
        assertEquals("某工业园 5栋", parsed.location)
        assertEquals("302", parsed.roomNo)
    }

    @Test
    fun splitDistanceResidueDoesNotPolluteLocation() {
        // v2.7.2：`488某巷 m 43号一单元` 这类 OCR 错位残留必须整体清掉。
        val parsed = ClipboardOrderParser.parse("488某巷 m 43号一单元 尾号 4624")
        assertEquals("某巷 43号一单元", parsed.location)
        assertEquals("4624", parsed.phoneTail)
        assertNull(parsed.roomNo)
    }

    @Test
    fun crossLineWrappedAddressJoinsBodyAndDoorplate() {
        // v2.7.4：地址主体与括号门牌被换行拆开时，拼出完整地址而非只截后半截门牌。
        val parsed = ClipboardOrderParser.parse(
            """
            清风巷
            （43号一单元401房）
            张**** 尾号4624
            """.trimIndent(),
        )
        assertEquals("清风巷 43号一单元", parsed.location)
        assertEquals("401", parsed.roomNo)
        assertEquals("4", parsed.floor)
        assertEquals("4624", parsed.phoneTail)
    }

    @Test
    fun mainAddressOwnRoomAndFloorBeatFullTextNoise() {
        // v2.7.4：主地址自身拆出的房号/楼层优先于同屏其他行的干扰数字（如货品价格/距离）。
        val parsed = ClipboardOrderParser.parse(
            """
            收货地址：某公寓 B座 7楼 702
            货品 实付¥20.9
            优惠 ¥10.7
            剩余 24分钟
            """.trimIndent(),
        )
        assertEquals("某公寓 B座", parsed.location)
        assertEquals("702", parsed.roomNo)
        assertEquals("7", parsed.floor)
    }

    @Test
    fun wrappedBracketKeepsFullerInnerPrefixAndRoom() {
        // 折行括号：外前缀与括号内重复时采用更完整的括号内写法，房号从括号末尾提取。
        val a = ClipboardOrderParser.parse(
            """
            清风雅居（清风雅居3栋2单元
            502）
            林***** 尾号0779
            """.trimIndent(),
        )
        assertEquals("清风雅居3栋2单元", a.location)
        assertEquals("502", a.roomNo)
        assertEquals("5", a.floor)
        assertEquals("0779", a.phoneTail)
    }

    @Test
    fun wrappedBracketKeepsOuterBuildingWhenInnerIsCoreName() {
        // 括号内只剩核心名（松林东村3号）而外前缀更细（松林东村-3号楼）时，保留外前缀。
        val b = ClipboardOrderParser.parse(
            """
            松林东村-3号楼（松林东村3号
            602）
            陈**** 尾号1506
            """.trimIndent(),
        )
        assertEquals("松林东村-3号楼", b.location)
        assertEquals("602", b.roomNo)
        assertEquals("6", b.floor)
        assertEquals("1506", b.phoneTail)
    }

    @Test
    fun wrappedBracketJoinsCommunityAndStreetSegments() {
        // 两段不同地名：外前缀与括号内剩余拼接成完整地址。
        val c = ClipboardOrderParser.parse(
            """
            南山社区（广场街30号二单元
            601）
            周****** 尾号1341
            """.trimIndent(),
        )
        assertEquals("南山社区 广场街30号二单元", c.location)
        assertEquals("601", c.roomNo)
        assertEquals("6", c.floor)
        assertEquals("1341", c.phoneTail)
    }

    @Test
    fun bracketWithOnlyFloorHasNoRoom() {
        // 括号内只有楼层没有房号：floor 取到，roomNo 保持 null，单元词留在地址里。
        val d = ClipboardOrderParser.parse(
            """
            松林西村-18栋（2单元5楼）
            吴**** 尾号4237
            """.trimIndent(),
        )
        assertEquals("松林西村-18栋 2单元", d.location)
        assertNull(d.roomNo)
        assertEquals("5", d.floor)
        assertEquals("4237", d.phoneTail)
    }

    @Test
    fun nestedBracketNoteBecomesRemarkAndKeepsRoom() {
        // 嵌套描述性括号（绿色铁门）转为备注；房号取内层残留，楼层由房号首位推导。
        val e = ClipboardOrderParser.parse(
            """
            新安东街24号（新安东街24号1单元
            201（绿色铁门））
            赵**** 尾号6316
            """.trimIndent(),
        )
        assertEquals("新安东街24号1单元", e.location)
        assertEquals("201", e.roomNo)
        assertEquals("2", e.floor)
        assertEquals("绿色铁门", e.remarkHint)
        assertEquals("6316", e.phoneTail)
    }

    @Test
    fun singleLineShortDoorplateRoomIsExtracted() {
        // 短门牌 + 裸房号：`清风巷（1号401）` → 地址保留 1号，房号 401。
        val f = ClipboardOrderParser.parse(
            """
            清风巷（1号401）
            林****** 尾号3789
            """.trimIndent(),
        )
        assertEquals("清风巷 1号", f.location)
        assertEquals("401", f.roomNo)
        assertEquals("4", f.floor)
        assertEquals("3789", f.phoneTail)
    }
}
