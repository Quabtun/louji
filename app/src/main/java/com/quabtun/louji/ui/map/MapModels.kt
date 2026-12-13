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
    val phoneTail: String = "",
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
    val phoneTail: String = "",
)

/** 拖动地图修改位置（中心大头针微调模式）的完整状态。 */
data class MapAdjustLocationState(
    val recordId: Long,
    val originalLocation: String,
    val latitude: Double,
    val longitude: Double,
    /** 针尖主逆地理地址。 */
    val resolvedAddress: String = "",
    /** 针尖周边多个可选地名（按距离优先、已去重），供用户点选。 */
    val candidateAddresses: List<String> = emptyList(),
    /** 当前位置名称输入框文本；拖动地图时默认随针尖主地址实时更新，也可手动编辑或点选候选。 */
    val editedLocation: String = originalLocation,
    /** 用户手动输入/点选候选后锁定；下一次拖动地图自动解除，恢复随针尖实时更新。 */
    val manualTextLocked: Boolean = false,
    /** 底部调整卡片是否缩小为单行极简模式（释放地图视野方便拖动）。 */
    val collapsed: Boolean = false,
    val resolvingAddress: Boolean = false,
    /** 正在按 [editedLocation] 正向寻址。 */
    val searchingAddress: Boolean = false,
    val isDragging: Boolean = false,
)

/**
 * 拖动调整模式针尖锚点的像素位置。
 *
 * 主公式按规格：`(topBarHeightPx + (canvasHeightPx - adjustCardHeightPx)) / 2`（画布内相对 Y），
 * 其中 `topBarHeightPx` 是顶部胶囊在画布内的底边偏移、`adjustCardHeightPx` 是卡片实测高度。
 *
 * 由于卡片外层还有 padding（不紧贴画布底部），该公式需要减去「卡片下方留白」的一半才能与
 * 实际渲染位置重合：`cardBottomGapPx = canvasHeight - 卡片顶(画布内) - 卡片高度`。
 * 纯函数，保证「画在哪里」「setPointToCenter 传什么」「确认时反投影哪个像素」用同一份计算。
 */
object MapAdjustGeometry {

    /** 卡片下方留白（画布坐标）。 */
    fun cardBottomGapPx(
        canvasTopPx: Int,
        canvasHeightPx: Int,
        adjustCardTopPx: Int,
        adjustCardHeightPx: Int,
    ): Int {
        if (canvasHeightPx <= 0 || adjustCardTopPx <= 0 || adjustCardHeightPx <= 0) return 0
        return (canvasHeightPx - (adjustCardTopPx - canvasTopPx) - adjustCardHeightPx)
            .coerceAtLeast(0)
    }

    /**
     * 净空中心（屏幕绝对像素）。
     * 规格公式 `(topBarHeightPx + (canvasHeightPx - adjustCardHeightPx)) / 2` 得画布内相对 Y，
     * 加画布绝对偏移、减去卡片下方留白的一半，即为针尖与相机中心的共同锚点。
     */
    fun visibleCenterY(
        canvasTopPx: Int,
        canvasHeightPx: Int,
        topBarHeightPx: Int,
        adjustCardHeightPx: Int,
        cardBottomGapPx: Int = 0,
    ): Int {
        if (canvasHeightPx <= 0) return 0
        if (topBarHeightPx <= 0 || adjustCardHeightPx <= 0) {
            return canvasTopPx + canvasHeightPx / 2
        }
        val specRelative = (topBarHeightPx + (canvasHeightPx - adjustCardHeightPx)) / 2
        return (canvasTopPx + specRelative - cardBottomGapPx / 2)
            .coerceIn(canvasTopPx, canvasTopPx + canvasHeightPx)
    }

    /** 针尖相对画布的 Y（用于 Compose offset）。 */
    fun pinOffsetY(visibleCenterY: Int, canvasTopPx: Int): Int = visibleCenterY - canvasTopPx
}

/**
 * 逆地理结果落到调整状态上的决策（纯函数，可 JVM 单测）：
 * - 未手动锁定（用户正在拖动）时，位置名称自动跟随针尖主地址；
 * - 用户已手动输入/点选候选则保持不变，直到下次拖动解锁。
 */
fun MapAdjustLocationState.applyReverseResult(
    primaryAddress: String,
    candidates: List<String>,
): MapAdjustLocationState {
    val primary = primaryAddress.trim()
    return copy(
        resolvedAddress = primary,
        candidateAddresses = candidates.distinct(),
        resolvingAddress = false,
        editedLocation = if (!manualTextLocked && primary.isNotEmpty()) {
            primary.take(60)
        } else {
            editedLocation
        },
    )
}

/**
 * 进入拖动调整模式时的初始状态（VM 的 `startAdjustingPin` / `startAdjustingUnlocated` 共用）：
 * 先展示原记录名并锁定，避免异步逆地理一回来就把用户熟悉的名称替换掉；
 * 用户一拖动地图，`onAdjustCameraMoving` 会解除锁定并让名称跟随针尖实时更新。
 */
fun newAdjustLocationState(
    recordId: Long,
    originalLocation: String,
    latitude: Double,
    longitude: Double,
): MapAdjustLocationState = MapAdjustLocationState(
    recordId = recordId,
    originalLocation = originalLocation,
    latitude = latitude,
    longitude = longitude,
    editedLocation = originalLocation,
    manualTextLocked = true,
    resolvingAddress = true,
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
    /** 搜索命中的已有点位（面向全量记录，不受筛选屏蔽）。 */
    val searchMatchedPins: List<MapRecordPin> = emptyList(),
    /** 搜索命中的未定位记录（面向全量记录）。 */
    val searchMatchedUnlocated: List<MapUnlocatedRecord> = emptyList(),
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
        // 多词元 AND：每个词元都必须命中（原始或去空格归一化文本），支持尾号/房号/去空格匹配。
        val tokens = value.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true
        val aggregated = listOf(
            pin.location, pin.floor, pin.roomNo, pin.phoneTail, pin.remark,
        ).joinToString(" ")
        val normalized = normalizedSearchable(aggregated)
        return tokens.all { token ->
            aggregated.contains(token, ignoreCase = true) ||
                normalized.contains(normalizedSearchable(token), ignoreCase = true)
        }
    }

    fun matchesUnlocatedQuery(record: MapUnlocatedRecord, query: String): Boolean {
        val value = query.trim()
        if (value.isEmpty()) return true
        val tokens = value.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true
        val aggregated = listOf(
            record.location, record.floor, record.roomNo, record.phoneTail,
        ).joinToString(" ")
        val normalized = normalizedSearchable(aggregated)
        return tokens.all { token ->
            aggregated.contains(token, ignoreCase = true) ||
                normalized.contains(normalizedSearchable(token), ignoreCase = true)
        }
    }

    /** 去空白与常见标点 `·-（）()` 的归一化，让「清风巷43号」能命中「清风巷 43号」。 */
    private fun normalizedSearchable(text: String): String =
        text.replace(Regex("""[\s·\-（）()]+"""), "")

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
