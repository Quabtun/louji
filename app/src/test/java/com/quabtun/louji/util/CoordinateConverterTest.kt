package com.quabtun.louji.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class CoordinateConverterTest {

    private fun distanceMeters(
        lat1: Double, lng1: Double, lat2: Double, lng2: Double,
    ): Double {
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)
        val dLat = radLat2 - radLat1
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(radLat1) * cos(radLat2) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    @Test
    fun convertsChinaCoordinatesWithReasonableOffset() {
        val shanghai = CoordinateConverter.wgs84ToGcj02(31.2304, 121.4737)
        val shanghaiOffset = distanceMeters(31.2304, 121.4737, shanghai.first, shanghai.second)
        assertTrue("上海偏移应在 200–700m，实际 ${shanghaiOffset}", shanghaiOffset in 200.0..700.0)
        assertTrue(shanghai.first in 30.0..33.0)
        assertTrue(shanghai.second in 120.0..123.0)

        val beijing = CoordinateConverter.wgs84ToGcj02(39.9087, 116.3975)
        val beijingOffset = distanceMeters(39.9087, 116.3975, beijing.first, beijing.second)
        assertTrue("北京偏移应在 200–700m，实际 ${beijingOffset}", beijingOffset in 200.0..700.0)
        assertTrue(beijing.first in 38.0..41.0)
        assertTrue(beijing.second in 115.0..118.0)
    }

    @Test
    fun leavesOverseasCoordinatesUntouched() {
        val tokyo = CoordinateConverter.wgs84ToGcj02(35.6762, 139.6503)
        assertEquals(35.6762, tokyo.first, 1e-9)
        assertEquals(139.6503, tokyo.second, 1e-9)

        val nyc = CoordinateConverter.wgs84ToGcj02(40.7128, -74.0060)
        assertEquals(40.7128, nyc.first, 1e-9)
        assertEquals(-74.0060, nyc.second, 1e-9)
    }

    @Test
    fun normalizesAddressQueryCandidates() {
        assertEquals(
            listOf("阳光花园 3栋2单元", "阳光花园 3栋", "阳光花园"),
            CoordinateConverter.normalizeAddressQueryCandidates("阳光花园 3栋2单元"),
        )
        assertEquals(
            listOf("万科城5号楼", "万科城"),
            CoordinateConverter.normalizeAddressQueryCandidates("万科城5号楼"),
        )
        assertEquals(
            listOf("人民广场"),
            CoordinateConverter.normalizeAddressQueryCandidates("人民广场"),
        )
    }

    @Test
    fun flattensBracketsAndStripsUnitThenDoorplate() {
        // 全角括号包裹的「43号一单元」先平整，再逐级剥离到路名。
        assertEquals(
            listOf("清风巷 43号一单元", "清风巷 43号", "清风巷"),
            CoordinateConverter.normalizeAddressQueryCandidates("清风巷（43号一单元）"),
        )
        assertEquals(
            listOf("清风巷 43号一单元", "清风巷 43号", "清风巷"),
            CoordinateConverter.normalizeAddressQueryCandidates("清风巷 43号一单元"),
        )
        // 半角括号同样平整；中文数字单元也能剥离。
        assertEquals(
            listOf("幸福小区 2栋", "幸福小区"),
            CoordinateConverter.normalizeAddressQueryCandidates("幸福小区(2栋)"),
        )
        assertEquals(
            listOf("万科城 三号楼 二单元", "万科城 三号楼", "万科城"),
            CoordinateConverter.normalizeAddressQueryCandidates("万科城 三号楼 二单元"),
        )
    }

    @Test
    fun keepsRegionPrefixAndDropsEmptyBrackets() {
        assertEquals(
            listOf("某镇清风巷 43号一单元", "某镇清风巷 43号", "某镇清风巷"),
            CoordinateConverter.normalizeAddressQueryCandidates("某镇清风巷 43号一单元"),
        )
        assertEquals(
            listOf("阳光花园"),
            CoordinateConverter.normalizeAddressQueryCandidates("阳光花园（）"),
        )
        assertTrue(CoordinateConverter.normalizeAddressQueryCandidates("   ").isEmpty())
    }

    @Test
    fun gcj02ToWgs84RoundTripsWithinOneMeter() {
        val gcj = CoordinateConverter.wgs84ToGcj02(31.2304, 121.4737)
        val back = CoordinateConverter.gcj02ToWgs84(gcj.first, gcj.second)
        val error = distanceMeters(31.2304, 121.4737, back.first, back.second)
        assertTrue("反算误差应 < 1m，实际 $error", error < 1.0)

        // 境外坐标不做偏移。
        assertEquals(35.6762, CoordinateConverter.gcj02ToWgs84(35.6762, 139.6503).first, 1e-9)
        assertEquals(139.6503, CoordinateConverter.gcj02ToWgs84(35.6762, 139.6503).second, 1e-9)
    }

    @Test
    fun bracketedDuplicatePrefixCollapsesToFullerSegment() {
        // `清风雅居（清风雅居3栋2单元）` 扁平化后是「清风雅居 清风雅居3栋2单元」，
        // 必须去重成更完整的「清风雅居3栋2单元」，不能把同一地名查两遍。
        val candidates = CoordinateConverter.normalizeAddressQueryCandidates(
            "清风雅居（清风雅居3栋2单元）",
        )
        assertTrue("应含更完整的整串：$candidates", "清风雅居3栋2单元" in candidates)
        assertFalse(
            "不应保留重复前缀的碎串：$candidates",
            "清风雅居 清风雅居3栋2单元" in candidates,
        )
        assertEquals("主候选必须排最前", "清风雅居3栋2单元", candidates.first())
    }

    @Test
    fun multiSegmentAddressAppendsIndependentSegments() {
        // `南山社区 广场街30号二单元`：除完整组合外，还要追加独立段及其去门牌版。
        val candidates = CoordinateConverter.normalizeAddressQueryCandidates(
            "南山社区 广场街30号二单元",
        )
        assertTrue("应含完整组合：$candidates", "南山社区 广场街30号二单元" in candidates)
        assertTrue("应含独立段 南山社区：$candidates", "南山社区" in candidates)
        assertTrue("应含去单元段 广场街30号：$candidates", "广场街30号" in candidates)
        assertTrue("应含去门牌段 广场街：$candidates", "广场街" in candidates)
        // 去重保序。
        assertEquals("候选不应重复", candidates.size, candidates.distinct().size)
    }
}
