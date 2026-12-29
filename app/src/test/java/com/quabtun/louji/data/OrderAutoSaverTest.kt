package com.quabtun.louji.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** [OrderAutoSaver] companion 里地址残缺判定与补全的纯函数测试。 */
class OrderAutoSaverTest {

    // 1. isLocationIncomplete：含强地址主体词 → 完整，不被 POI 名覆盖。
    @Test
    fun locationWithAddressBodyIsComplete() {
        listOf(
            "阳光花园 3栋",
            "清风巷 43号一单元",
            "星辰公寓 B座",
            "科技大厦",
        ).forEach { location ->
            assertFalse("应视为完整：$location", OrderAutoSaver.isLocationIncomplete(location))
        }
    }

    // 2. isLocationIncomplete：空白 / 未知 / 纯楼栋片段 / 极短无主体 → 残缺。
    //    「3栋」「2号楼」「3栋2单元」不知道是哪个小区的，必须进入补全流程，不能因为含楼栋词就豁免。
    @Test
    fun buildingFragmentAndShortTextAreIncomplete() {
        listOf(
            "",
            "   ",
            OrderAutoSaver.UNKNOWN_LOCATION,
            "3栋",
            "2号楼",
            "3栋2单元",
            "1单元 502",
            "A座",
        ).forEach { location ->
            assertTrue("应视为残缺：'$location'", OrderAutoSaver.isLocationIncomplete(location))
        }
    }

    // 3. mergeIncompleteLocation：残缺楼栋号前置档案名，不丢用户输入。
    @Test
    fun mergeKeepsUserBuildingNumber() {
        assertEquals("阳光花园 3栋", OrderAutoSaver.mergeIncompleteLocation("3栋", "阳光花园"))
        assertEquals(
            "阳光花园 3栋2单元",
            OrderAutoSaver.mergeIncompleteLocation("3栋2单元", "阳光花园"),
        )
    }

    // 4. mergeIncompleteLocation：空白 / 未知 → 直接采用档案名。
    @Test
    fun mergeAdoptsProfileWhenOriginalEmpty() {
        assertEquals("阳光花园", OrderAutoSaver.mergeIncompleteLocation("", "阳光花园"))
        assertEquals(
            "阳光花园",
            OrderAutoSaver.mergeIncompleteLocation(OrderAutoSaver.UNKNOWN_LOCATION, "阳光花园"),
        )
    }

    // 5. mergeIncompleteLocation：幂等——原串已含档案名，或档案名已涵盖原串，都不重复拼接。
    @Test
    fun mergeIsIdempotent() {
        assertEquals("阳光花园 3栋", OrderAutoSaver.mergeIncompleteLocation("阳光花园 3栋", "阳光花园"))
        assertEquals("某区万科中心", OrderAutoSaver.mergeIncompleteLocation("万科中心", "某区万科中心"))
    }

    // 6. mergeIncompleteLocation：档案名为空 → 原样返回。
    @Test
    fun mergeKeepsOriginalWhenProfileEmpty() {
        assertEquals("3栋", OrderAutoSaver.mergeIncompleteLocation("3栋", "  "))
    }
}
