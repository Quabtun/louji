package com.quabtun.louji.ui.map

import com.quabtun.louji.data.ai.LocalPrivacyRedactor
import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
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
        doorIntact = DoorStatus.UNKNOWN,
        canOpenFromAbove = DoorOpenOption.UNKNOWN,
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

    // ------------------------------------------------------------------
    // 拖动修改位置模型（MapAdjustLocationState）
    // ------------------------------------------------------------------

    private fun adjustState() = MapAdjustLocationState(
        recordId = 42L,
        originalLocation = "阳光花园 3栋",
        latitude = 31.2304,
        longitude = 121.4737,
    )

    @Test
    fun adjustLocationDefaultsKeepEditedLocationEqualToRecordName() {
        val state = adjustState()
        assertEquals("默认位置名称等于记录原名", state.originalLocation, state.editedLocation)
        assertFalse(state.isDragging)
        assertFalse(state.resolvingAddress)
        assertFalse(state.searchingAddress)
        assertEquals("", state.resolvedAddress)
        assertEquals("阳光花园 3栋", state.originalLocation)
    }

    @Test
    fun adjustLocationTogglesDraggingWithoutLosingCoordinates() {
        val state = adjustState()
        val dragging = state.copy(isDragging = true)
        assertTrue(dragging.isDragging)
        assertEquals(state.latitude, dragging.latitude, 0.0)
        assertEquals(state.longitude, dragging.longitude, 0.0)
        assertFalse(dragging.copy(isDragging = false).isDragging)
    }

    @Test
    fun adjustLocationResolvedAddressDoesNotPolluteOriginalLocation() {
        val state = adjustState()
        val resolved = state.copy(
            resolvedAddress = "清风巷43号一单元",
            editedLocation = "清风巷43号一单元",
            latitude = 31.2310,
            longitude = 121.4740,
        )
        // 逆地理结果与新坐标更新后，原始位置文字保持不变（保护用户手写的楼栋号）。
        assertEquals("阳光花园 3栋", resolved.originalLocation)
        assertEquals("清风巷43号一单元", resolved.resolvedAddress)
        assertEquals("清风巷43号一单元", resolved.editedLocation)
        assertEquals(31.2310, resolved.latitude, 0.0)
        assertEquals(121.4740, resolved.longitude, 0.0)
    }

    @Test
    fun adjustingAddressSearchFlagsAreIndependent() {
        val searching = adjustState().copy(
            editedLocation = "清风巷 43号一单元",
            searchingAddress = true,
            resolvingAddress = true,
        )
        assertTrue(searching.searchingAddress)
        assertTrue(searching.resolvingAddress)
        // 寻址结束后只关 searchingAddress，针尖逆地理状态保持自己的生命周期。
        assertFalse(searching.copy(searchingAddress = false).searchingAddress)
        assertTrue(searching.copy(searchingAddress = false).resolvingAddress)
    }
}
