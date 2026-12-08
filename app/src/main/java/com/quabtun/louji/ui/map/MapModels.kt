package com.quabtun.louji.ui.map

import com.quabtun.louji.model.DoorOpenOption
import com.quabtun.louji.model.DoorStatus
import com.quabtun.louji.model.TrustList
import com.quabtun.louji.model.TriState
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One record with a usable coordinate, rendered as a map pin. */
data class MapRecordPin(
    val recordId: Long,
    val location: String,
    val floor: String,
    val roomNo: String,
    val noStairs: TriState,
    val willComeDown: TriState,
    val doorIntact: DoorStatus,
    val canOpenFromAbove: DoorOpenOption,
    val remark: String,
    val latitude: Double,
    val longitude: Double,
    val updatedAt: Long,
    val trustList: TrustList = TrustList.WHITELIST,
)

/** A long-pressed map point waiting to become a new record. */
data class PickedMapPoint(
    val latitude: Double,
    val longitude: Double,
    val address: String = "",
    val resolving: Boolean = false,
    val resolveFailed: Boolean = false,
)

/** A place suggestion from AMap Inputtips, shown under the search field. */
data class MapPlaceSuggestion(
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
)

/** A group of records whose pins overlap on the map (within 30m of the group anchor). */
data class MapPinCluster(
    val id: String,
    val pins: List<MapRecordPin>,
    val latitude: Double,
    val longitude: Double,
) {
    val count: Int get() = pins.size
    val hasBlacklist: Boolean get() = pins.any { it.trustList == TrustList.BLACKLIST }
}

enum class MapBaseLayer(val label: String) {
    STANDARD("标准"),
    SATELLITE("卫星"),
    NIGHT("夜间"),
    ;

    fun next(): MapBaseLayer = entries[(ordinal + 1) % entries.size]
}

data class MapCameraTarget(
    val latitude: Double,
    val longitude: Double,
    val zoom: Float = 17f,
)

enum class MapPinFilter(val label: String) {
    ALL("全部"),
    NO_STAIRS("免爬"),
    STAIRS("要爬"),
}

enum class MapTrustFilter(val label: String) {
    ALL("全部名单"),
    WHITELIST("白名单"),
    BLACKLIST("黑名单"),
}

/** 2D/3D 视角：俯仰角 0° ↔ 45°，由手势 / 右侧按钮双向同步。 */
enum class MapPerspective(val label: String, val tilt: Float) {
    VIEW_2D("2D", 0f),
    VIEW_3D("3D", 45f),
    ;

    fun toggled(): MapPerspective = if (this == VIEW_2D) VIEW_3D else VIEW_2D
}

/** A lightweight view of an active record that has no usable coordinate yet. */
data class MapUnlocatedRecord(
    val recordId: Long,
    val location: String,
    val floor: String,
    val roomNo: String,
    val noStairs: TriState,
    val trustList: TrustList,
    val updatedAt: Long,
)

/** 拖动地图修改位置（中心大头针微调模式）的完整状态。 */
data class MapAdjustLocationState(
    val recordId: Long,
    val originalLocation: String,
    val latitude: Double,
    val longitude: Double,
    /** 针尖位置的逆地理结果（只读展示，可一键「采用此地址」写入 [editedLocation]）。 */
    val resolvedAddress: String = "",
    /** 用户可编辑的位置名称；确认时随坐标一起写回记录。 */
    val editedLocation: String = originalLocation,
    val resolvingAddress: Boolean = false,
    /** 正在按 [editedLocation] 正向寻址。 */
    val searchingAddress: Boolean = false,
    val isDragging: Boolean = false,
)

data class MapUiState(
    val allMarkers: List<MapRecordPin> = emptyList(),
    val filteredMarkers: List<MapRecordPin> = emptyList(),
    val clusters: List<MapPinCluster> = emptyList(),
    val filter: MapPinFilter = MapPinFilter.ALL,
    val trustFilter: MapTrustFilter = MapTrustFilter.ALL,
    val searchQuery: String = "",
    val selectedPin: MapRecordPin? = null,
    val expandedClusterId: String? = null,
    val pickedPoint: PickedMapPoint? = null,
    val myLocation: Pair<Double, Double>? = null,
    val currentPlaceName: String? = null,
    val placeSuggestions: List<MapPlaceSuggestion> = emptyList(),
    val searchingPlaces: Boolean = false,
    val locating: Boolean = false,
    val trafficEnabled: Boolean = false,
    val message: String? = null,
    val unlocatedRecords: List<MapUnlocatedRecord> = emptyList(),
    val resolvingUnlocated: Boolean = false,
    val bindingRecord: MapUnlocatedRecord? = null,
    val perspective: MapPerspective = MapPerspective.VIEW_2D,
    val adjustingLocation: MapAdjustLocationState? = null,
) {
    /** Resolved from the current cluster list so it never goes stale after a filter change. */
    val expandedCluster: MapPinCluster?
        get() = expandedClusterId?.let { id -> clusters.firstOrNull { it.id == id } }
}

/**
 * Pure overlap clustering, kept free of Android types so it can be unit tested on the JVM.
 * Pins are grouped greedily against the first (newest) pin of an existing group. Cluster ids use
 * the smallest record id, so adding newer records never renames an existing cluster.
 */
object MapPinClustering {
    const val CLUSTER_RADIUS_METERS = 30.0
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double,
    ): Double {
        val lat1 = Math.toRadians(latitude1)
        val lat2 = Math.toRadians(latitude2)
        val deltaLat = lat2 - lat1
        val deltaLng = Math.toRadians(longitude2 - longitude1)
        val a = sin(deltaLat / 2) * sin(deltaLat / 2) +
            cos(lat1) * cos(lat2) * sin(deltaLng / 2) * sin(deltaLng / 2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun cluster(
        pins: List<MapRecordPin>,
        radiusMeters: Double = CLUSTER_RADIUS_METERS,
    ): List<MapPinCluster> {
        if (pins.isEmpty()) return emptyList()
        val ordered = pins.sortedWith(
            compareByDescending<MapRecordPin> { it.updatedAt }.thenBy { it.recordId },
        )
        val groups = mutableListOf<MutableList<MapRecordPin>>()
        ordered.forEach { pin ->
            val group = groups.firstOrNull { candidate ->
                val anchor = candidate.first()
                distanceMeters(
                    anchor.latitude,
                    anchor.longitude,
                    pin.latitude,
                    pin.longitude,
                ) <= radiusMeters
            }
            if (group == null) groups += mutableListOf(pin) else group += pin
        }
        return groups.map { group ->
            MapPinCluster(
                id = "cluster-${group.minOf { it.recordId }}",
                pins = group,
                latitude = group.sumOf { it.latitude } / group.size,
                longitude = group.sumOf { it.longitude } / group.size,
            )
        }
    }

    /** Compact distance label for cards; empty for invalid input so the UI can omit it. */
    fun formatDistance(meters: Double): String = when {
        meters.isNaN() || meters < 0 -> ""
        meters < 10 -> "不到 10 米"
        meters < 1_000 -> "${meters.roundToInt()} 米"
        else -> String.format(Locale.US, "%.1f 公里", meters / 1_000.0)
    }
}


/**
 * Pure pin filtering, kept free of Android types so it can be unit tested on the JVM.
 */
object MapPinFiltering {

    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        !latitude.isNaN() && !longitude.isNaN() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0

    fun matchesFilter(pin: MapRecordPin, filter: MapPinFilter): Boolean = when (filter) {
        MapPinFilter.ALL -> true
        MapPinFilter.NO_STAIRS -> pin.noStairs == TriState.YES
        MapPinFilter.STAIRS -> pin.noStairs != TriState.YES
    }

    fun matchesTrustFilter(pin: MapRecordPin, trustFilter: MapTrustFilter): Boolean =
        when (trustFilter) {
            MapTrustFilter.ALL -> true
            MapTrustFilter.WHITELIST -> pin.trustList == TrustList.WHITELIST
            MapTrustFilter.BLACKLIST -> pin.trustList == TrustList.BLACKLIST
        }

    fun matchesQuery(pin: MapRecordPin, query: String): Boolean {
        val value = query.trim()
        if (value.isEmpty()) return true
        return listOf(pin.location, pin.floor, pin.roomNo, pin.remark)
            .any { it.contains(value, ignoreCase = true) }
    }

    fun apply(
        pins: List<MapRecordPin>,
        filter: MapPinFilter,
        query: String,
        trustFilter: MapTrustFilter = MapTrustFilter.ALL,
    ): List<MapRecordPin> = pins.filter { pin ->
        isValidCoordinate(pin.latitude, pin.longitude) &&
            matchesFilter(pin, filter) &&
            matchesTrustFilter(pin, trustFilter) &&
            matchesQuery(pin, query)
    }
}
