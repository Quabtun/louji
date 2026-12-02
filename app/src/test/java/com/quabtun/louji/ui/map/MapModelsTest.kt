package com.quabtun.louji.ui.map

import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapModelsTest {

    // ------------------------------------------------------------------
    // 2D/3D 视角
    // ------------------------------------------------------------------

    @Test
    fun perspectiveExposesExpectedTilts() {
        assertEquals(0f, MapPerspective.VIEW_2D.tilt)
        assertEquals(45f, MapPerspective.VIEW_3D.tilt)
        assertEquals("2D", MapPerspective.VIEW_2D.label)
        assertEquals("3D", MapPerspective.VIEW_3D.label)
    }

    @Test
    fun perspectiveToggledFlipsAndIsIdempotentAfterTwoSteps() {
        assertEquals(MapPerspective.VIEW_3D, MapPerspective.VIEW_2D.toggled())
        assertEquals(MapPerspective.VIEW_2D, MapPerspective.VIEW_3D.toggled())
        assertEquals(MapPerspective.VIEW_2D, MapPerspective.VIEW_2D.toggled().toggled())
    }

    // ------------------------------------------------------------------
    // 聚合冒烟（与 MapPinClusteringTest 互补，覆盖默认半径边界）
    // ------------------------------------------------------------------

    private fun pin(id: Long, lat: Double, lng: Double) = MapRecordPin(
        recordId = id,
        location = "地点",
        floor = "7",
        roomNo = "701",
        noStairs = TriState.YES,
        willComeDown = TriState.UNKNOWN,
        doorIntact = TriState.UNKNOWN,
        canOpenFromAbove = TriState.UNKNOWN,
        remark = "",
        latitude = lat,
        longitude = lng,
        updatedAt = id,
        trustList = TrustList.WHITELIST,
    )

    @Test
    fun nearbyPinsClusterWhileDistantPinsStaySeparate() {
        val nearby = listOf(
            pin(1, 31.2304, 121.4737),
            pin(2, 31.2304, 121.47375), // 同一个位置
        )
        assertEquals(1, MapPinClustering.cluster(nearby).size)

        val distant = listOf(
            pin(1, 31.2304, 121.4737),
            pin(2, 31.2404, 121.4837), // 约 1.4km 以外
        )
        assertEquals(2, MapPinClustering.cluster(distant).size)
    }

    // ------------------------------------------------------------------
    // 未定位记录的前向地理编码脱敏门禁
    // ------------------------------------------------------------------

    @Test
    fun mapSearchBlocksPhoneTailRoomNoAndPii() {
        assertTrue(LocalPrivacyRedactor.shouldBlockExternalMapSearch("13800138000"))
        assertTrue(LocalPrivacyRedactor.shouldBlockExternalMapSearch("3-501"))
        assertTrue(LocalPrivacyRedactor.shouldBlockExternalMapSearch("尾号 8888"))
        assertFalse(LocalPrivacyRedactor.shouldBlockExternalMapSearch("阳光花园"))
    }

    @Test
    fun destinationNameSanitizationStripsSecretsAndFallsBack() {
        assertEquals("目的地", LocalPrivacyRedactor.sanitizeExternalDestinationName(null))
        assertEquals("目的地", LocalPrivacyRedactor.sanitizeExternalDestinationName("   "))
        assertEquals("阳光花园", LocalPrivacyRedactor.sanitizeExternalDestinationName("阳光花园"))
        val cleaned = LocalPrivacyRedactor.sanitizeExternalDestinationName("阳光花园 13800138000")
        assertFalse(cleaned.contains("13800138000"))
        assertTrue(cleaned.contains("阳光花园"))
    }
}
