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
}
