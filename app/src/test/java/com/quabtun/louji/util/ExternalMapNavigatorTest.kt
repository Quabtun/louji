package com.quabtun.louji.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalMapNavigatorTest {

    @Test
    fun coordinateValidationAcceptsBoundariesAndRejectsBadValues() {
        assertTrue(ExternalMapNavigator.isValidCoordinate(31.2304, 121.4737))
        assertTrue(ExternalMapNavigator.isValidCoordinate(-90.0, -180.0))
        assertTrue(ExternalMapNavigator.isValidCoordinate(90.0, 180.0))
        assertFalse(ExternalMapNavigator.isValidCoordinate(90.0001, 0.0))
        assertFalse(ExternalMapNavigator.isValidCoordinate(-90.0001, 0.0))
        assertFalse(ExternalMapNavigator.isValidCoordinate(0.0, 180.0001))
        assertFalse(ExternalMapNavigator.isValidCoordinate(0.0, -180.0001))
        assertFalse(ExternalMapNavigator.isValidCoordinate(Double.NaN, 0.0))
        assertFalse(ExternalMapNavigator.isValidCoordinate(0.0, Double.NaN))
        assertFalse(ExternalMapNavigator.isValidCoordinate(Double.POSITIVE_INFINITY, 0.0))
    }

    @Test
    fun coordinatesAreFormattedWithDotIndependentOfLocale() {
        assertEquals("31.230400", ExternalMapNavigator.formatCoordinate(31.2304))
        assertEquals("-0.500000", ExternalMapNavigator.formatCoordinate(-0.5))
    }

    @Test
    fun amapUriEncodesChineseAndCarriesDestination() {
        val uri = ExternalMapNavigator.amapUri(31.2304, 121.4737, "阳光花园 3 栋")

        assertTrue(uri.startsWith("amapuri://route/plan/?"))
        assertTrue(uri.contains("dlat=31.230400"))
        assertTrue(uri.contains("dlon=121.473700"))
        assertTrue(uri.contains("dname=%E9%98%B3%E5%85%89%E8%8A%B1%E5%9B%AD%203%20%E6%A0%8B"))
        assertFalse(uri.contains("阳光"))
        assertTrue(uri.contains("dev=0"))
    }

    @Test
    fun baiduUriUsesDestinationAndGcj02() {
        val uri = ExternalMapNavigator.baiduUri(-12.5, 130.25, "江景苑")

        assertTrue(uri.startsWith("baidumap://map/direction?"))
        assertTrue(uri.contains("destination=%E6%B1%9F%E6%99%AF%E8%8B%91%7C-12.500000,130.250000"))
        assertTrue(uri.contains("coord_type=gcj02"))
        assertTrue(uri.contains("mode=driving"))
    }

    @Test
    fun geoUriCarriesNameInQuery() {
        val uri = ExternalMapNavigator.geoUri(1.5, 2.25, "测试 小区")

        assertEquals(
            "geo:1.500000,2.250000?q=1.500000,2.250000(%E6%B5%8B%E8%AF%95%20%E5%B0%8F%E5%8C%BA)",
            uri,
        )
    }

    @Test
    fun candidatesFallBackInAmapBaiduGeoOrder() {
        val candidates = ExternalMapNavigator.candidates(31.2, 121.4, "小区")

        assertEquals(3, candidates.size)
        assertTrue(candidates[0].startsWith("amapuri://"))
        assertTrue(candidates[1].startsWith("baidumap://"))
        assertTrue(candidates[2].startsWith("geo:"))
    }

    @Test
    fun invalidCoordinateProducesNoCandidates() {
        assertTrue(ExternalMapNavigator.candidates(91.0, 0.0, "小区").isEmpty())
        assertTrue(ExternalMapNavigator.candidates(0.0, Double.NaN, "小区").isEmpty())
    }

    @Test
    fun blankNameFallsBackToGenericDestination() {
        val uri = ExternalMapNavigator.amapUri(31.2, 121.4, "  ")

        // 目的地
        assertTrue(uri.contains("dname=%E7%9B%AE%E7%9A%84%E5%9C%B0"))
    }

    @Test
    fun uriEncodingHandlesReservedCharacters() {
        assertEquals("A%26B%3DC%20D", ExternalMapNavigator.encode("A&B=C D"))
        assertEquals("%2F", ExternalMapNavigator.encode("/"))
    }
}
