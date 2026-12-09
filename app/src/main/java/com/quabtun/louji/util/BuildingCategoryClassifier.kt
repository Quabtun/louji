package com.quabtun.louji.util

/** 地址建筑类型：决定表单是否展示「爬楼决策 / 门状态」。 */
enum class BuildingCategory {
    /** 识别到现代小区/花园/公寓/园区/写字楼等：不显示爬楼与门状态。 */
    RESIDENTIAL_COMPOUND,

    /** 识别到老楼/步梯/巷/村/弄/街等且有楼层（或显式步梯/老楼词）：显示爬楼与门状态。 */
    OLD_WALKUP_WITH_FLOOR,

    /** 地址为空或尚无楼层信息：暂不展开爬楼与门状态。 */
    UNCLASSIFIED,
}

/**
 * 纯 Kotlin 的通用建筑类型分类器：只依赖通用结构词，不认识任何具体地名。
 * 规则顺序即优先级：显式老楼特征 > 现代小区后缀 > 有楼层的老街巷 > 未分类。
 */
object BuildingCategoryClassifier {

    private val OLD_WALKUP_HINT = Regex(
        "老小区|老楼|步梯|无电梯|没电梯|没有电梯|楼梯房|筒子楼|自建房|出租屋|民房" +
            "|城中村|家属院|宿舍楼|老院",
    )

    private val EXPLICIT_STAIRS = Regex("步梯|无电梯|没电梯|爬楼")

    private val COMPOUND_SUFFIX = Regex(
        "小区|花园|家园|佳苑|嘉园|名苑|雅苑|苑|公馆|名邸|雅居|名居|华府|御府|府" +
            "|豪庭|庭|境|公寓|大厦|广场|中心|写字楼|商业城|SOHO|工业园|科技园" +
            "|产业园|创意园|创业园|园区|新城|名城|御景|国际城|一期|二期|三期|四期|五期",
        RegexOption.IGNORE_CASE,
    )

    fun classify(
        location: String,
        floor: String,
        roomNo: String,
        extraHint: String = "",
    ): BuildingCategory {
        val loc = location.trim()
        val hint = extraHint.trim()
        val hasFloor = floor.trim().isNotEmpty() ||
            ClipboardOrderParser.deriveFloorFromRoom(roomNo) != null

        // 优先级 1：显式老楼/步梯特征优先，绝不落入现代小区分支。
        if (OLD_WALKUP_HINT.containsMatchIn(loc) || OLD_WALKUP_HINT.containsMatchIn(hint)) {
            return if (hasFloor ||
                EXPLICIT_STAIRS.containsMatchIn(loc) ||
                EXPLICIT_STAIRS.containsMatchIn(hint)
            ) {
                BuildingCategory.OLD_WALKUP_WITH_FLOOR
            } else {
                // 老楼但尚无楼层/显式步梯信息：暂不展开，也别当成现代小区。
                BuildingCategory.UNCLASSIFIED
            }
        }

        // 优先级 2：现代小区/园区/商业综合体。
        if (COMPOUND_SUFFIX.containsMatchIn(loc)) {
            return BuildingCategory.RESIDENTIAL_COMPOUND
        }

        // 优先级 3：任意非现代小区地址，只要已有楼层/房号，就按老楼处理。
        if (loc.isNotEmpty() && hasFloor) {
            return BuildingCategory.OLD_WALKUP_WITH_FLOOR
        }

        return BuildingCategory.UNCLASSIFIED
    }
}
