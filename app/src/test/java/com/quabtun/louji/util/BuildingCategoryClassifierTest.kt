package com.quabtun.louji.util

import org.junit.Assert.assertEquals
import org.junit.Test

class BuildingCategoryClassifierTest {

    @Test
    fun modernCompoundsHideClimbAndDoor() {
        listOf(
            "某小区 3栋",
            "阳光花园 2栋",
            "星辰公寓 B座",
            "益隆工业园",
            "科技大厦",
            "某某广场",
        ).forEach { location ->
            assertEquals(
                "应识别为现代小区：$location",
                BuildingCategory.RESIDENTIAL_COMPOUND,
                BuildingCategoryClassifier.classify(location, floor = "12", roomNo = ""),
            )
        }
    }

    @Test
    fun lanesVillagesAndOldCompoundsAreWalkUps() {
        assertEquals(
            BuildingCategory.OLD_WALKUP_WITH_FLOOR,
            BuildingCategoryClassifier.classify("某巷 12号一单元", floor = "4", roomNo = ""),
        )
        assertEquals(
            BuildingCategory.OLD_WALKUP_WITH_FLOOR,
            BuildingCategoryClassifier.classify("幸福村 8栋", floor = "", roomNo = "302"),
        )
        assertEquals(
            BuildingCategory.OLD_WALKUP_WITH_FLOOR,
            BuildingCategoryClassifier.classify("老小区 3栋", floor = "5", roomNo = ""),
        )
    }

    @Test
    fun explicitWalkUpHintOverridesCompoundSuffix() {
        assertEquals(
            BuildingCategory.OLD_WALKUP_WITH_FLOOR,
            BuildingCategoryClassifier.classify(
                location = "某花园 3栋",
                floor = "",
                roomNo = "",
                extraHint = "老小区无电梯，要爬 6 楼",
            ),
        )
    }

    @Test
    fun emptyOrFloorlessCommercialStaysUnclassified() {
        assertEquals(
            BuildingCategory.UNCLASSIFIED,
            BuildingCategoryClassifier.classify("", floor = "", roomNo = ""),
        )
        assertEquals(
            BuildingCategory.UNCLASSIFIED,
            BuildingCategoryClassifier.classify("临街铺面", floor = "", roomNo = ""),
        )
    }
}
