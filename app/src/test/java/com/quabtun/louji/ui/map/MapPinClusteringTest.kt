package com.quabtun.louji.ui.map

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPinClusteringTest {

    @Test
    fun distanceMeters_isZeroForSamePoint() {
        assertEquals(
            0.0,
            MapPinClustering.distanceMeters(30.2741, 120.1551, 30.2741, 120.1551),
            0.001,
        )
    }

    @Test
    fun distanceMeters_matchesKnownLatitudeOffset() {
        // 0.001° latitude is ~111.2m anywhere on Earth.
        assertEquals(
            111.2,
            MapPinClustering.distanceMeters(30.2741, 120.1551, 30.2751, 120.1551),
            1.0,
        )
    }

    @Test
    fun cluster_groupsPinsWithinThirtyMeters() {
        val pins = listOf(
            pin(id = 1, lat = 30.27410, lng = 120.15510, updatedAt = 100L),
            pin(id = 2, lat = 30.27420, lng = 120.15510, updatedAt = 200L),
        )

        val clusters = MapPinClustering.cluster(pins)

        assertEquals(1, clusters.size)
        val cluster = clusters.single()
        assertEquals(2, cluster.count)
        assertEquals(30.27415, cluster.latitude, 0.000001)
        assertEquals(120.15510, cluster.longitude, 0.000001)
        // Newest pin is listed first, while the id stays anchored to the oldest record.
        assertEquals("cluster-1", cluster.id)
        assertEquals(listOf(2L, 1L), cluster.pins.map { it.recordId })
    }

    @Test
    fun cluster_keepsPinsOverHundredMetersApart() {
        val pins = listOf(
            pin(id = 1, lat = 30.2741, lng = 120.1551),
            pin(id = 2, lat = 30.2755, lng = 120.1551),
        )

        val clusters = MapPinClustering.cluster(pins)

        assertEquals(2, clusters.size)
        assertTrue(clusters.all { it.count == 1 })
    }

    @Test
    fun cluster_respectsCustomRadius() {
        val pins = listOf(
            pin(id = 1, lat = 30.2741, lng = 120.1551),
            pin(id = 2, lat = 30.2745, lng = 120.1551),
        )

        assertEquals(1, MapPinClustering.cluster(pins, radiusMeters = 100.0).size)
        assertEquals(2, MapPinClustering.cluster(pins, radiusMeters = 10.0).size)
    }

    @Test
    fun cluster_marksBlacklistAndKeepsSinglePinRingData() {
        val clusters = MapPinClustering.cluster(
            listOf(
                pin(id = 1, lat = 30.2741, lng = 120.1551),
                pin(
                    id = 2,
                    lat = 30.2741,
                    lng = 120.1551,
                    trustList = TrustList.BLACKLIST,
                ),
            ),
        )

        assertTrue(clusters.single().hasBlacklist)
        assertFalse(
            MapPinClustering.cluster(listOf(pin(id = 3, lat = 30.2741, lng = 120.1551)))
                .single()
                .hasBlacklist,
        )
    }

    @Test
    fun formatDistance_isReadableAcrossRanges() {
        assertEquals("", MapPinClustering.formatDistance(Double.NaN))
        assertEquals("", MapPinClustering.formatDistance(-1.0))
        assertEquals("不到 10 米", MapPinClustering.formatDistance(8.4))
        assertEquals("85 米", MapPinClustering.formatDistance(85.0))
        assertEquals("1.2 公里", MapPinClustering.formatDistance(1_234.0))
    }

    @Test
    fun mapBaseLayer_cyclesStandardSatelliteNight() {
        assertEquals(MapBaseLayer.SATELLITE, MapBaseLayer.STANDARD.next())
        assertEquals(MapBaseLayer.NIGHT, MapBaseLayer.SATELLITE.next())
        assertEquals(MapBaseLayer.STANDARD, MapBaseLayer.NIGHT.next())
    }

    private fun pin(
        id: Long,
        lat: Double,
        lng: Double,
        updatedAt: Long = id,
        trustList: TrustList = TrustList.WHITELIST,
    ): MapRecordPin = MapRecordPin(
        recordId = id,
        location = "测试花园 3 栋",
        floor = "3",
        roomNo = "301",
        noStairs = TriState.YES,
        willComeDown = TriState.NO,
        doorIntact = DoorStatus.INTACT,
        canOpenFromAbove = DoorOpenOption.CAN_OPEN,
        remark = "",
        latitude = lat,
        longitude = lng,
        updatedAt = updatedAt,
        trustList = trustList,
    )
}
