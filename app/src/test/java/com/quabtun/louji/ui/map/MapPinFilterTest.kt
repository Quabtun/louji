package com.quabtun.louji.ui.map

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPinFilterTest {

    private fun pin(
        id: Long,
        noStairs: TriState,
        location: String = "江景苑",
        floor: String = "7",
        roomNo: String = "701",
        remark: String = "",
        latitude: Double = 31.2304,
        longitude: Double = 121.4737,
        trustList: TrustList = TrustList.WHITELIST,
    ) = MapRecordPin(
        recordId = id,
        location = location,
        floor = floor,
        roomNo = roomNo,
        noStairs = noStairs,
        willComeDown = TriState.UNKNOWN,
        doorIntact = DoorStatus.UNKNOWN,
        canOpenFromAbove = DoorOpenOption.UNKNOWN,
        remark = remark,
        latitude = latitude,
        longitude = longitude,
        updatedAt = id,
        trustList = trustList,
    )

    @Test
    fun filterSelectsMatchingClimbDecision() {
        val pins = listOf(
            pin(1, TriState.YES),
            pin(2, TriState.NO),
            pin(3, TriState.UNKNOWN),
        )

        assertEquals(
            listOf(1L),
            MapPinFiltering.apply(pins, MapPinFilter.NO_STAIRS, "").map { it.recordId },
        )
        assertEquals(
            listOf(2L, 3L),
            MapPinFiltering.apply(pins, MapPinFilter.STAIRS, "").map { it.recordId },
        )
        assertEquals(3, MapPinFiltering.apply(pins, MapPinFilter.ALL, "").size)
    }

    @Test
    fun trustFilterSeparatesWhiteAndBlackLedgers() {
        val pins = listOf(
            pin(1, TriState.YES, trustList = TrustList.WHITELIST),
            pin(2, TriState.NO, trustList = TrustList.BLACKLIST),
            pin(3, TriState.YES, trustList = TrustList.BLACKLIST),
        )

        assertEquals(
            listOf(1L),
            MapPinFiltering.apply(
                pins,
                MapPinFilter.ALL,
                "",
                MapTrustFilter.WHITELIST,
            ).map { it.recordId },
        )
        assertEquals(
            listOf(2L, 3L),
            MapPinFiltering.apply(
                pins,
                MapPinFilter.ALL,
                "",
                MapTrustFilter.BLACKLIST,
            ).map { it.recordId },
        )
        assertEquals(3, MapPinFiltering.apply(pins, MapPinFilter.ALL, "").size)
    }

    @Test
    fun searchMatchesLocationFloorRoomAndRemark() {
        val pins = listOf(
            pin(1, TriState.YES, location = "阳光花园", roomNo = "1804", remark = "放门口"),
            pin(2, TriState.NO, location = "锦绣公寓", roomNo = "502", remark = "别敲门"),
        )

        assertEquals(
            listOf(1L),
            MapPinFiltering.apply(pins, MapPinFilter.ALL, "阳光").map { it.recordId },
        )
        assertEquals(
            listOf(1L),
            MapPinFiltering.apply(pins, MapPinFilter.ALL, "1804").map { it.recordId },
        )
        assertEquals(
            listOf(2L),
            MapPinFiltering.apply(pins, MapPinFilter.ALL, "敲门").map { it.recordId },
        )
        assertEquals(
            listOf(2L),
            MapPinFiltering.apply(pins, MapPinFilter.ALL, "5").map { it.recordId },
        )
    }

    @Test
    fun searchIsCaseInsensitiveAndIgnoresBlank() {
        val pins = listOf(pin(1, TriState.YES, remark = "VIP 客户"))

        assertEquals(1, MapPinFiltering.apply(pins, MapPinFilter.ALL, "vip").size)
        assertEquals(1, MapPinFiltering.apply(pins, MapPinFilter.ALL, "   ").size)
    }

    @Test
    fun filterAndSearchCombine() {
        val pins = listOf(
            pin(1, TriState.YES, location = "阳光花园"),
            pin(2, TriState.NO, location = "阳光花园"),
            pin(3, TriState.YES, location = "锦绣公寓"),
        )

        assertEquals(
            listOf(1L),
            MapPinFiltering.apply(pins, MapPinFilter.NO_STAIRS, "阳光").map { it.recordId },
        )
    }

    @Test
    fun invalidCoordinatesAreDropped() {
        val pins = listOf(
            pin(1, TriState.YES),
            pin(2, TriState.YES, latitude = Double.NaN),
            pin(3, TriState.YES, latitude = 95.0),
            pin(4, TriState.YES, longitude = -181.0),
            pin(5, TriState.YES, latitude = -90.0, longitude = 180.0),
        )

        assertEquals(
            listOf(1L, 5L),
            MapPinFiltering.apply(pins, MapPinFilter.ALL, "").map { it.recordId },
        )
    }

    @Test
    fun coordinateValidationBoundaries() {
        assertTrue(MapPinFiltering.isValidCoordinate(90.0, 180.0))
        assertTrue(MapPinFiltering.isValidCoordinate(-90.0, -180.0))
        assertFalse(MapPinFiltering.isValidCoordinate(90.1, 0.0))
        assertFalse(MapPinFiltering.isValidCoordinate(0.0, Double.NaN))
    }
}
