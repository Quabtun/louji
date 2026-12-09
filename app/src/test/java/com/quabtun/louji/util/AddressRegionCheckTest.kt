package com.quabtun.louji.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨城 80km 过滤的行政区识别（v2.7.1 High #2 回归）：
 * 「城市花园 / 都市广场 / 市政路 / 市中心 / 省政府」不是异地省市，不得跳过距离校验；
 * 真正的异地省市（广州市天河区 / 北京市朝阳区 / 广东省某市）必须识别出来。
 */
class AddressRegionCheckTest {

    private fun declares(query: String, city: String? = "珠海市"): Boolean =
        AddressGeocoder.declaresOtherRegion(query, city)

    @Test
    fun nonAdministrativeCityWordsAreNotOtherRegions() {
        listOf(
            "城市花园 3栋",
            "都市广场 2期",
            "市政路 12号",
            "市中心公寓",
            "省政府家属院",
            "夜市街 5号",
            "超市旁边 3栋",
            "楼市观察点",
        ).forEach {
            assertFalse("不应视为异地省市：$it", declares(it))
        }
    }

    @Test
    fun realForeignRegionsAreDetected() {
        listOf(
            "广州市天河区某路 12号",
            "北京市朝阳区某小区",
            "广东省某市某巷 3号",
            "上海市浦东新区某大厦",
        ).forEach {
            assertTrue("应识别为异地省市：$it", declares(it))
        }
    }

    @Test
    fun currentCityItselfIsNotOtherRegion() {
        assertFalse(declares("珠海市香洲区某路 9号", "珠海市"))
        assertFalse(declares("珠海某小区 3栋", "珠海市"))
        assertTrue("未知城市时视为异地", declares("珠海市某路 9号", null))
    }

    @Test
    fun plainAddressWithoutRegionIsNotOtherRegion() {
        assertFalse(declares("某巷 12号一单元", "珠海市"))
        assertFalse(declares("", "珠海市"))
    }

    @Test
    fun gpsAnchorOnlyAppliesWhenWorkCityMatchesCachedCity() {
        // 未设置工作城市：沿用原 GPS 行为。
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor(null, "珠海"))
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor("", "珠海"))
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor("   ", "珠海"))
        // 工作城市与缓存城市同城（含/不含「市」后缀）。
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor("珠海市", "珠海"))
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor("珠海", "珠海市"))
        assertTrue(AddressGeocoder.shouldApplyGpsAnchor("广州市", "广州"))
        // 跨城：旧 GPS 坐标不得参与 80km 过滤与距离排序。
        assertFalse(AddressGeocoder.shouldApplyGpsAnchor("珠海市", "广州市"))
        assertFalse(AddressGeocoder.shouldApplyGpsAnchor("广州市", "珠海市"))
        // 设置了工作城市但还没有 GPS 缓存城市：不能拿过期坐标当锚点。
        assertFalse(AddressGeocoder.shouldApplyGpsAnchor("珠海市", null))
        assertFalse(AddressGeocoder.shouldApplyGpsAnchor("珠海市", ""))
    }

    @Test
    fun workDistrictAcceptsBareNameAndFullName() {
        assertTrue(AddressGeocoder.matchesWorkDistrict("香洲区", "香洲"))
        assertTrue(AddressGeocoder.matchesWorkDistrict("香洲", "香洲区"))
        assertFalse(AddressGeocoder.matchesWorkDistrict("金湾区", "香洲区"))
        assertTrue("未设置区县时一律通过", AddressGeocoder.matchesWorkDistrict("金湾区", null))
    }
}
