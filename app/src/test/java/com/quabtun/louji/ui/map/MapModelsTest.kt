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
        assertEquals(emptyList<String>(), state.candidateAddresses)
        // 数据类默认值本身不锁定；VM 进入调整模式时用 newAdjustLocationState() 显式置 true。
        assertFalse(state.manualTextLocked)
        assertFalse(state.collapsed)
    }

    @Test
    fun newAdjustLocationStateLocksOriginalNameUntilUserDrags() {
        val state = newAdjustLocationState(
            recordId = 42L,
            originalLocation = "阳光花园 3栋",
            latitude = 31.2304,
            longitude = 121.4737,
        )
        // 刚进入拖动模式：展示原记录名且锁定，异步逆地理不会覆盖它。
        assertEquals("阳光花园 3栋", state.editedLocation)
        assertTrue("初始化必须锁定原记录名", state.manualTextLocked)
        assertTrue("进入即开始识别中心点", state.resolvingAddress)
        assertFalse(state.collapsed)
        // 用户开始拖动：onAdjustCameraMoving 的语义是解锁并让名称跟随针尖。
        assertFalse(state.copy(manualTextLocked = false, isDragging = true).manualTextLocked)
    }

    @Test
    fun adjustCandidatesAndManualLockAreIndependentFromOriginalName() {
        val state = adjustState().copy(
            candidateAddresses = listOf("清风巷", "某小学", "某广场"),
            editedLocation = "某小学",
            manualTextLocked = true,
        )
        assertEquals(listOf("清风巷", "某小学", "某广场"), state.candidateAddresses)
        assertEquals("某小学", state.editedLocation)
        assertTrue(state.manualTextLocked)
        // 候选点选只改输入框与锁定标记，绝不污染原记录名。
        assertEquals("阳光花园 3栋", state.originalLocation)

        // 再次拖动应解除锁定（状态本身可自由切换）。
        assertFalse(state.copy(manualTextLocked = false).manualTextLocked)
    }

    @Test
    fun adjustCollapsedToggleDoesNotTouchCoordinatesOrAddress() {
        val collapsed = adjustState().copy(collapsed = true)
        assertTrue(collapsed.collapsed)
        assertEquals("阳光花园 3栋", collapsed.editedLocation)
        assertEquals(31.2304, collapsed.latitude, 0.0)
        assertEquals(121.4737, collapsed.longitude, 0.0)
        assertFalse(collapsed.copy(collapsed = false).collapsed)
    }

    // ------------------------------------------------------------------
    // 针尖锚点几何（画在哪里 = setPointToCenter 传什么 = 确认时反投影哪个像素）
    // ------------------------------------------------------------------

    @Test
    fun anchorIsCenteredBetweenTopBarBottomAndCardTop() {
        // 规格口径：(topBarHeightPx + (canvasHeightPx - adjustCardHeightPx)) / 2。
        // 实测展开态：画布 0..2400、胶囊在画布内底边 275、卡片顶 1574、卡片高 516。
        val specRelative = (275 + (2400 - 516)) / 2
        assertEquals("规格公式本身", 1079, specRelative)

        // 卡片下方实际有 310px 留白（卡片底 2090，画布底 2400），规格公式假设紧贴底部，
        // 因此必须减去留白一半，才能与「胶囊底 / 卡片顶」中点（实测针尖锚点 924）重合。
        val gap = MapAdjustGeometry.cardBottomGapPx(
            canvasTopPx = 0,
            canvasHeightPx = 2400,
            adjustCardTopPx = 1574,
            adjustCardHeightPx = 516,
        )
        assertEquals("实测留白", 310, gap)
        val y = MapAdjustGeometry.visibleCenterY(
            canvasTopPx = 0,
            canvasHeightPx = 2400,
            topBarHeightPx = 275,
            adjustCardHeightPx = 516,
            cardBottomGapPx = gap,
        )
        assertEquals("修正后与真机实测锚点一致", (275 + 1574) / 2, y)
        assertEquals(924, y)
        assertEquals(924, MapAdjustGeometry.pinOffsetY(y, 0))
    }

    @Test
    fun specFormulaEqualsMidpointWhenCardSitsFlushWithCanvasBottom() {
        // 卡片紧贴画布底部（留白 0）时，规格公式与「胶囊底 / 卡片顶」中点严格等价。
        val y = MapAdjustGeometry.visibleCenterY(
            canvasTopPx = 0,
            canvasHeightPx = 2400,
            topBarHeightPx = 275,
            adjustCardHeightPx = 516,
            cardBottomGapPx = 0,
        )
        val cardTop = 2400 - 516
        assertEquals((275 + cardTop) / 2, y)
    }

    @Test
    fun cardBottomGapIsHalvedIntoAnchorWhenCardFloatsAboveCanvasBottom() {
        // 卡片下方有 12dp(≈31px) 留白时，锚点需上移留白的一半，否则针尖会偏低。
        val gap = MapAdjustGeometry.cardBottomGapPx(
            canvasTopPx = 0,
            canvasHeightPx = 2400,
            adjustCardTopPx = 1574,
            adjustCardHeightPx = 516,
        )
        assertEquals("留白 = 画布底 - 卡片底", 2400 - (1574 + 516), gap)
        val withGap = MapAdjustGeometry.visibleCenterY(0, 2400, 275, 516, gap)
        val withoutGap = MapAdjustGeometry.visibleCenterY(0, 2400, 275, 516, 0)
        assertEquals("上移留白一半", withoutGap - gap / 2, withGap)
    }

    @Test
    fun anchorFollowsCollapsedCardWithoutExtraOffset() {
        // 展开 516px / 收起 106px（实测），胶囊底 275，卡片均紧贴画布底部。
        val expanded = MapAdjustGeometry.visibleCenterY(0, 2400, 275, 516, 0)
        val collapsed = MapAdjustGeometry.visibleCenterY(0, 2400, 275, 106, 0)
        assertEquals(
            "收起后锚点下移量为卡片高度差的一半",
            (516 - 106) / 2,
            collapsed - expanded,
        )
        assertEquals((275 + (2400 - 106)) / 2, collapsed)
    }

    @Test
    fun anchorFallsBackAndClampsForInvalidGeometry() {
        assertEquals(
            "无卡片信息时回退画布中点",
            0 + 2400 / 2,
            MapAdjustGeometry.visibleCenterY(0, 2400, 0, 0),
        )
        assertEquals(
            "画布从屏幕 100px 起时回退到画布中点",
            100 + 1200,
            MapAdjustGeometry.visibleCenterY(100, 2400, 0, 0),
        )
        assertEquals(
            "零高画布返回 0",
            0,
            MapAdjustGeometry.visibleCenterY(0, 0, 275, 516),
        )
        assertEquals(
            "负留白钳制为 0",
            0,
            MapAdjustGeometry.cardBottomGapPx(0, 2400, 2000, 600),
        )
    }

    @Test
    fun pinAnchorEqualsMapAnchorPixel() {
        // 画布 64dp、offset = 锚点 - 32dp(px)：画布左上角 + 32dp 后正好回到锚点，针尖压在相机中心像素上。
        val dpPx = 2 // 示意密度
        val y = MapAdjustGeometry.visibleCenterY(0, 2400, 275, 1574)
        val pinTop = MapAdjustGeometry.pinOffsetY(y, 0) - 32 * dpPx
        val pinCanvasCenter = pinTop + 32 * dpPx
        assertEquals("针尖中心 = 相机锚点", y, pinCanvasCenter)
    }

    // ------------------------------------------------------------------
    // 拖动实时改名 / 候选点选（纯状态决策）
    // ------------------------------------------------------------------

    @Test
    fun draggingUpdatesEditedLocationToPinAddress() {
        // 用户正在拖动 → 已解锁 → 逆地理回来后位置名称自动跟随针尖主地址。
        val dragging = newAdjustLocationState(42L, "阳光花园 3栋", 31.2304, 121.4737)
            .copy(isDragging = true, manualTextLocked = false)
        val updated = dragging.applyReverseResult(
            primaryAddress = "清风巷 43号一单元",
            candidates = listOf("清风巷 43号一单元", "某小学"),
        )
        assertEquals("位置名称随针尖更新", "清风巷 43号一单元", updated.editedLocation)
        assertEquals("清风巷 43号一单元", updated.resolvedAddress)
        assertEquals(listOf("清风巷 43号一单元", "某小学"), updated.candidateAddresses)
        assertFalse(updated.resolvingAddress)
        assertEquals("原记录名不被覆盖", "阳光花园 3栋", updated.originalLocation)
    }

    @Test
    fun manualLockKeepsUserTextWhenReverseArrives() {
        // 进入时锁定原记录名 → 首次逆地理回来不覆盖。
        val initial = newAdjustLocationState(42L, "阳光花园 3栋", 31.2304, 121.4737)
        val first = initial.applyReverseResult("清风巷 43号一单元", listOf("清风巷 43号一单元"))
        assertEquals("锁定态保留原记录名", "阳光花园 3栋", first.editedLocation)
        assertEquals("但针尖地址与候选照常更新", "清风巷 43号一单元", first.resolvedAddress)
        assertEquals(listOf("清风巷 43号一单元"), first.candidateAddresses)

        // 用户点选候选 → 再锁；继续拖动前不会被覆盖。
        val picked = first.copy(editedLocation = "某小学", manualTextLocked = true)
        val second = picked.applyReverseResult("清风巷 43号", listOf("清风巷 43号"))
        assertEquals("点选后被锁定", "某小学", second.editedLocation)
    }

    @Test
    fun candidateSelectionTakesEffectImmediately() {
        val state = newAdjustLocationState(42L, "阳光花园 3栋", 31.2304, 121.4737)
            .copy(candidateAddresses = listOf("清风巷", "某小学", "某广场"))
        // 模拟 selectAdjustCandidate：写入 + 锁定。
        val selected = state.copy(editedLocation = "某广场", manualTextLocked = true)
        assertEquals("某广场", selected.editedLocation)
        assertTrue(selected.manualTextLocked)
        // 点选后即使逆地理再次返回，也不会覆盖用户刚选定的名称。
        val afterReverse = selected.applyReverseResult(
            primaryAddress = "清风巷 43号一单元",
            candidates = listOf("清风巷 43号一单元", "某小学"),
        )
        assertEquals("点选名称不被逆地理覆盖", "某广场", afterReverse.editedLocation)
        assertEquals("针尖地址照常刷新", "清风巷 43号一单元", afterReverse.resolvedAddress)
        assertEquals(listOf("清风巷 43号一单元", "某小学"), afterReverse.candidateAddresses)
        assertFalse(afterReverse.resolvingAddress)
    }

    @Test
    fun programmaticCameraMoveKeepsLockWhileUserDragUnlocks() {
        // v2.7.3 High：程序化镜头移动（定位回中/跳转）不得误解锁用户手写名称。
        val locked = newAdjustLocationState(42L, "阳光花园 3栋", 31.2304, 121.4737)
        assertTrue("进入调整态默认锁定原记录名", locked.manualTextLocked)
        val afterProgrammatic = locked.copy(isDragging = true)
        val keptLock = afterProgrammatic.applyReverseResult(
            primaryAddress = "清风巷 43号一单元",
            candidates = listOf("清风巷 43号一单元"),
        )
        assertEquals("程序化移动后仍保留用户手写名称", "阳光花园 3栋", keptLock.editedLocation)

        // 真实用户拖动 → 解锁 → 名称跟随针尖。
        val afterUserDrag = locked.copy(isDragging = true, manualTextLocked = false)
        val followed = afterUserDrag.applyReverseResult(
            primaryAddress = "清风巷 43号一单元",
            candidates = listOf("清风巷 43号一单元"),
        )
        assertEquals("用户拖动后名称跟随针尖", "清风巷 43号一单元", followed.editedLocation)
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

    @Test
    fun mapRecordPinAndUnlocatedKeepPhoneTailDefaultAndFilterNotRegressed() {
        // 新增 phoneTail 字段带默认空串，旧构造方式（不传 phoneTail）100% 向后兼容。
        val located = MapRecordPin(
            recordId = 1L,
            location = "阳光花园 3栋",
            floor = "3",
            roomNo = "301",
            noStairs = TriState.YES,
            willComeDown = TriState.UNKNOWN,
            doorIntact = DoorStatus.UNKNOWN,
            canOpenFromAbove = DoorOpenOption.UNKNOWN,
            remark = "",
            latitude = 31.0,
            longitude = 121.0,
            updatedAt = 0L,
        )
        assertEquals("", located.phoneTail)
        val unlocated = MapUnlocatedRecord(
            recordId = 2L,
            location = "清风巷 43号",
            floor = "4",
            roomNo = "401",
            noStairs = TriState.NO,
            trustList = TrustList.WHITELIST,
            updatedAt = 0L,
        )
        assertEquals("", unlocated.phoneTail)
        // 带尾号时筛选可命中尾号，过滤逻辑不回归。
        val withTail = located.copy(phoneTail = "4624")
        assertTrue(MapPinFiltering.matchesQuery(withTail, "4624"))
        assertTrue(MapPinFiltering.matchesQuery(withTail, "阳光花园 301"))
    }
}
