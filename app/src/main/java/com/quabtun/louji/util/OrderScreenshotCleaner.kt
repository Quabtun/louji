package com.quabtun.louji.util

/**
 * 骑手订单页（上半屏地图 + 中部订单卡 + 下半屏货品/操作栏）OCR 全文清洗器。
 *
 * 纯 Kotlin，零 Android 依赖：把整屏 OCR 文本裁剪成只含订单卡的核心区，
 * 普通手打/粘贴短文本原样无损通过。
 */
data class CleanedOrderText(
    val coreText: String,
    val coreLines: List<String>,
    val trimmedMapNoise: Boolean,
)

object OrderScreenshotCleaner {

    /** 订单卡起始的强锚点：倒计时 / 预计送达 / 订单号 #N / 平台横幅 / 地址标签 / 已完成状态。 */
    private val ORDER_HEAD_ANCHOR = Regex(
        "剩余\\s*\\d+\\s*分钟|预计.*送达|\\d{1,2}:\\d{2}\\s*前送达" +
            "|(?:^|\\s)#\\d{1,4}(?:\\s|$)|建议优先面对面交付|携手打造更省心" +
            "|送货地址|收货地址|配送地址|顾客地址" +
            "|订单已送达|订单已完成|订单已取消",
    )

    /** 显式地址标签（只在“看起来像截图”时才据此截断，避免砍掉普通粘贴文本上方的备注）。 */
    private val ADDRESS_LABEL_ANCHOR = Regex("送货地址|收货地址|配送地址|顾客地址")

    /** 尾号行（如「张**** 尾号4624」）。 */
    private val PHONE_TAIL_ANCHOR = Regex("尾\\s*号\\s*[:：]?\\s*\\d{4}")

    /** 行首距离前缀（如「488 m 」）。 */
    private val DISTANCE_PREFIX = Regex("^\\s*\\d+(?:\\.\\d+)?\\s*(?:m|M|米|km|KM|公里)\\b")

    /** 底部货品与操作栏截断锚点（含已完成订单的评价卡）。 */
    private val BOTTOM_ANCHOR = Regex(
        "^(?:货品|商品|商品清单|实付|小计|优惠|打包费|配送费" +
            "|未联系|遇到问题|拍照送达|我已送达|确认送达|已送达" +
            "|对该商家满意吗|对该顾客满意吗|已对商家匿名|已对顾客匿名)",
    )

    private val STATUS_TIME = Regex("^\\d{1,2}:\\d{2}$")
    private val COUNTDOWN_LINE = Regex("剩余\\s*\\d+\\s*分钟.*$")
    private val ETA_LINE = Regex(".*\\d{1,2}:\\d{2}\\s*前送达.*|^预计.*送达$")
    private val PLATFORM_BANNER = Regex("^建议优先面对面交付.*$|^携手打造更省心.*$")
    private val DELIVERY_PROGRESS_LINE = Regex("^已出餐.*$|^待取餐.*$|^配送中.*$")

    /** 取送路线示意 / 交规提示（地图 UI 文字，不是地址）。 */
    private val ROUTE_HINT_LINE = Regex(
        "取送路线示意.*|非导航规划.*|请遵守交规.*",
    )

    /** 「顾客所在楼是否可以上楼?」这类问卷式提示。 */
    private val UPSTAIRS_HINT_LINE = Regex("顾客所在楼是否可以上楼.*")

    /** 商家出餐慢 / 已延长 / 查看审核详情（进度提示，不是地址）。 */
    private val MERCHANT_DELAY_LINE = Regex(
        "^商家出餐慢.*|^已延长\\s*\\d+\\s*分钟.*|^查看审核详情.*",
    )

    /** 地图底部单独出现的操作按钮 / 评价按钮字。 */
    private val MAP_ACTION_BUTTON_LINE = Regex(
        "^(?:美团导航|添加标记|不满意|满意|是|否|已对商家匿名|已对顾客匿名)$",
    )
    private val UI_BUTTON_LINE = Regex(
        "^(?:反馈|骑行|步行|导航|未联系|遇到问题|拍照送达|我已送达|确认送达)$",
    )
    private val HASH_ORDER_LINE = Regex("^#\\s*\\d{1,4}$")

    /** 手机状态栏：网速 / 信号 / 电量组合。 */
    private val STATUS_BAR_SPEED = Regex("(?i)(?:KB/S|MB/S|B/S|\\b[45]G\\b)")
    private val STATUS_BAR_COMBO = Regex(
        "(?i)^\\d{1,2}:\\d{2}\\b.*(?:KB/S|MB/S|[45]G|\\b\\d{1,3}%?)$",
    )
    private val STATUS_BAR_PERCENT = Regex("^\\d{1,3}%?$")
    private val STATUS_BAR_SINGLE = Regex("^(?:送|取|店|起|终|骑行|步行|反馈|导航)$")

    private val DISTANCE_LINE_PREFIX = Regex(
        "^\\s*\\d+(?:\\.\\d+)?\\s*(?:m|M|米|km|KM|公里)(?:\\s+|(?=[\\u4e00-\\u9fa5]))",
    )
    private val STANDALONE_DISTANCE = Regex(
        "^\\s*\\d+(?:\\.\\d+)?\\s*(?:m|M|米|km|KM|公里)?\\s*$",
    )
    private val TRAILING_UI_SUFFIX = Regex(
        "\\s+(?:导航|查看地图|拨打电话|联系顾客|复制|详情|路线)$",
    )

    /** 行尾孤立下拉箭头/图标符号（如 `某糕点店 v`、`某小吃馆(分店) >`）。 */
    private val TRAILING_ARROW_SUFFIX = Regex("""\s*[vV∨▼▽>＞»]+$""")

    /** 行首独立左栏距离残留：2–4 位纯数字 + 空格 + 明确路/巷/小区等地名（排除门牌量词）。 */
    private val LEAD_DISTANCE_THEN_ADDRESS = Regex(
        """^\s*\d{2,4}\s+(?=(?![号栋幢座楼层室巷弄期院村组]|单元)[\u4e00-\u9fa5])""",
    )

    /** 末尾括号分店后缀（如 `(中心店)`、`（二店）`、`（平沙分店）`）。 */
    private val BRANCH_SUFFIX = Regex("""[(（][^)）]{1,8}(?:店|分店)[)）]$""")

    /** 末尾任意括号的品类/分店后缀（最多 14 字，如 `（糖水.小吃）`、`（木桶饭.某店）`）。 */
    private val TRAILING_BRANCH_OR_CATEGORY = Regex("""[(（][^)）]{1,14}[)）]$""")

    /** 纯地图碎片：`1栋`、`3号楼`、`1单元4层`、`西北门` 等，本身不是有效地址。 */
    private val MAP_FRAGMENT = Regex(
        "^\\d+\\s*(?:栋|号楼|座|单元|层|楼)$|^\\d+单元\\d+层$|^(?:[东南西北]{1,2})?门$",
    )

    /** 合并地图标注行的分段元素：楼栋/单元层/门/地图按钮。 */
    private val MAP_SEGMENT_BUILDING = Regex("^\\d+(?:栋|号楼|座|单元|层|楼)$")
    private val MAP_SEGMENT_UNIT_FLOOR = Regex("^\\d+单元\\d+层$")
    private val MAP_SEGMENT_GATE = Regex("^[A-Za-z]?[东南西北]{1,2}门?$")
    private val MAP_SEGMENT_ACTION = Regex("^(?:反馈|骑行|步行|送|取|店|起|终|导航)$")

    /** 取货商家店名常见后缀。 */
    private val MERCHANT_SUFFIX = Regex(
        "(?:店|餐厅|饭店|饭庄|茶饮|奶茶|咖啡|蛋糕|糕点|烘焙|甜品|烧烤|火锅" +
            "|面馆|粉馆|饺子馆|超市|便利店|药房|药店|水果店|鲜花店|零食铺" +
            "|炸鸡|汉堡|披萨|小厨|粥铺|馆|小吃|烧腊|餐饮|卤味|熟食|茶楼|酒楼|食府|快餐" +
            "|料理|寿司|串串|麻辣烫|米线|螺蛳粉|煲仔饭|私房菜|包子铺|汤包|鲜果|生鲜|百货" +
            "|商行|诊所|酒店|宾馆|客栈|工作室|大排档|烤肉|烤鱼|鸡公煲|砂锅|水饺|拉面|牛肉面" +
            "|酸菜鱼|冒菜|铁板烧|饮品|果汁|冰淇淋|面包|熟食店" +
            // 商铺门面类（已完成订单页的「…号商铺」行）。
            "|商铺|门面|门店|档口|铺面|水产" +
            // 饭/粉/面类尾词只允许完整品类词，避免把「解放路」「建面」等地名误判为商家。
            "|木桶饭|炒饭|盖浇饭|石锅饭|猪脚饭|煲仔饭|米饭|米粉|河粉|肠粉|酸辣粉" +
            "|牛肉粉|拉面|拌面|炒面|汤面)\\s*$",
    )

    /** 明确户室/单元信息（商家名通常不含这些）。 */
    private val EXPLICIT_ROOM = Regex("\\d{3,4}\\s*(?:室|房|号房)|单元")

    /**
     * 把整屏 OCR 文本裁剪为核心订单区。命中地图/货品结构时返回精简文本；
     * 普通短文本（无任何锚点）原样返回。
     */
    fun clean(rawText: String): CleanedOrderText {
        val lines = rawText.replace("\r\n", "\n").lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (lines.isEmpty()) return CleanedOrderText("", emptyList(), false)

        var start = 0
        var end = lines.size
        var trimmed = false

        val anchorIdx = lines.indexOfFirst { ORDER_HEAD_ANCHOR.containsMatchIn(it) }
        if (anchorIdx >= 0) {
            val before = lines.subList(0, anchorIdx)
            val looksLikeScreenshot = before.any {
                isMapFragment(it) || isLikelyMerchantLine(it) || isStatusLine(it) ||
                    isMapOverlayLine(it) || isStatusBarLine(it)
            }
            val isAddressLabel = ADDRESS_LABEL_ANCHOR.containsMatchIn(lines[anchorIdx])
            // 地址标签只在“上方确实像截图噪点”时截断，避免把普通粘贴文本上方的备注行砍掉。
            if (anchorIdx > 0 && (!isAddressLabel || looksLikeScreenshot)) {
                start = anchorIdx
                trimmed = true
            }
        } else {
            // 无强锚点：若「尾号/距离」行上方有 ≥3 行地图碎片，仅保留该行上方 3 行到下方 2 行。
            val tailIdx = lines.indexOfFirst {
                PHONE_TAIL_ANCHOR.containsMatchIn(it) || DISTANCE_PREFIX.containsMatchIn(it)
            }
            if (tailIdx >= 0) {
                val fragments = lines.subList(0, tailIdx).count {
                    isMapFragment(it) || isMapOverlayLine(it) || isStatusBarLine(it)
                }
                if (fragments >= 3) {
                    start = (tailIdx - 3).coerceAtLeast(0)
                    end = (tailIdx + 3).coerceAtMost(lines.size)
                    trimmed = true
                }
            }
        }

        // 底部货品/操作栏截断。
        for (i in start until end) {
            if (BOTTOM_ANCHOR.containsMatchIn(lines[i])) {
                end = i
                trimmed = true
                break
            }
        }

        val kept = mutableListOf<String>()
        var droppedNoise = false
        for (i in start until end) {
            val value = cleanLine(lines[i])
            if (value.isEmpty() || isUiNoiseLine(value) || isMapOverlayLine(value) ||
                isStatusBarLine(value) || isStandaloneDistanceLine(value)
            ) {
                droppedNoise = true
                continue
            }
            kept += value
        }

        // 裁剪后为空说明是纯短句或非常规文本：安全回退原非空行，绝不裁空。
        if (kept.isEmpty()) {
            val fallback = lines.map { cleanLine(it) }
                .filter {
                    it.isNotEmpty() && !isUiNoiseLine(it) && !isMapOverlayLine(it) &&
                        !isStatusBarLine(it) && !isStandaloneDistanceLine(it)
                }
                .ifEmpty { lines }
            return CleanedOrderText(fallback.joinToString("\n"), fallback, trimmed)
        }
        return CleanedOrderText(
            coreText = kept.joinToString("\n"),
            coreLines = kept,
            trimmedMapNoise = trimmed || droppedNoise || kept.size < lines.size,
        )
    }

    /** 单行清洗：去距离前缀、去行尾 UI 按钮、去行尾下拉箭头、收敛空白。 */
    fun cleanLine(line: String): String = stripSplitDistanceNoise(line)
        .replace(LEAD_DISTANCE_THEN_ADDRESS, "")
        .replace(DISTANCE_LINE_PREFIX, "")
        .replace(TRAILING_UI_SUFFIX, "")
        .replace(TRAILING_ARROW_SUFFIX, "")
        .trim()
        .trim('，', ',', '。', '；', ';')

    /**
     * 行首距离数字（紧跟汉字，如 `488清风巷`）。
     * 负向前瞻排除合法门牌/楼栋量词：`102号楼`、`43号一单元`、`3栋`、`5单元` 等不得被当作距离剥掉。
     */
    private val SPLIT_DISTANCE_LEAD = Regex(
        """^\s*\d{2,4}(?:\.\d+)?\s*(?=(?![号栋幢座楼层室巷弄期院村组]|单元)[\u4e00-\u9fa5])""",
    )

    /**
     * 孤立距离单位（如 `某巷 m 43号`）。
     * 排除英文字母楼栋后缀：`M座`、`M栋`、`M单元`、`M楼`、`M区`、`M期` 是楼栋标识，不是米。
     */
    private val ISOLATED_UNIT = Regex(
        """(?<=[\u4e00-\u9fa5\s])(?:m|M|km|KM)(?=(?![座栋幢楼层室区期]|单元)(?:[\s\d\u4e00-\u9fa5]|$))""",
    )

    /** 多空格收敛（顶层常量，避免每次调用新建）。 */
    private val MULTI_SPACE = Regex("""\s{2,}""")

    /**
     * 清理 OCR 错位造成的拆分距离残留：`488清风巷 m 43号一单元` → `清风巷 43号一单元`。
     * 只有「行首 2–4 位数字紧跟汉字（且不是门牌量词）」且「行内存在孤立距离单位」时才同时移除两者；
     * 孤立单位支持无空格黏连（`488清风巷m43号`）与行尾残留（`488清风巷 m`）。
     */
    fun stripSplitDistanceNoise(value: String): String {
        var text = value
        val lead = SPLIT_DISTANCE_LEAD.find(text)
        if (lead != null && ISOLATED_UNIT.containsMatchIn(text)) {
            text = text.removeRange(lead.range)
            text = ISOLATED_UNIT.replace(text, " ")
        }
        return text.replace(MULTI_SPACE, " ").trim()
    }

    /** 纯状态栏 / 平台横幅 / 倒计时 / 取送进度 / UI 按钮行。 */
    fun isUiNoiseLine(line: String): Boolean =
        STATUS_TIME.matches(line) ||
            COUNTDOWN_LINE.matches(line) ||
            ETA_LINE.matches(line) ||
            PLATFORM_BANNER.matches(line) ||
            UI_BUTTON_LINE.matches(line) ||
            HASH_ORDER_LINE.matches(line) ||
            DELIVERY_PROGRESS_LINE.matches(line) ||
            ROUTE_HINT_LINE.matches(line.trim()) ||
            UPSTAIRS_HINT_LINE.matches(line.trim()) ||
            MERCHANT_DELAY_LINE.matches(line.trim()) ||
            MAP_ACTION_BUTTON_LINE.matches(line.trim())

    /** 手机状态栏（时间+网速/信号/电量、纯电量、单个地图按钮字）。 */
    private fun isStatusBarLine(line: String): Boolean {
        val value = line.trim()
        if (value.isEmpty()) return false
        if (STATUS_BAR_PERCENT.matches(value)) return true
        if (STATUS_BAR_SINGLE.matches(value)) return true
        if (STATUS_BAR_COMBO.matches(value)) return true
        // 形如「5.72 5G」「18:37 9 KB/S 62」的行：含网速/5G 特征且不是地址句。
        return STATUS_BAR_SPEED.containsMatchIn(value) &&
            value.length <= 24 &&
            !EXPLICIT_ROOM.containsMatchIn(value) &&
            !PHONE_TAIL_ANCHOR.containsMatchIn(value)
    }

    /**
     * ML Kit 常把同一水平线的地图标注拼成一行（`1栋 反馈`、`3号楼, |西北门`、`E南 6号楼`、
     * `|某中心 2栋`）。整行只由楼栋/单元层/门/地图按钮片段组成时视为地图覆盖层。
     */
    fun isMapOverlayLine(line: String): Boolean {
        val value = line.trim()
        if (value.isEmpty()) return false
        if (value.startsWith("|") || value.startsWith("｜")) {
            // 竖线打头的纯标注行；含明确房号/尾号时仍按有效内容保留。
            return !EXPLICIT_ROOM.containsMatchIn(value) &&
                !PHONE_TAIL_ANCHOR.containsMatchIn(value)
        }
        val segments = value.split(Regex("""[\s,，|｜]+""")).filter { it.isNotEmpty() }
        if (segments.size < 2) return false
        return segments.all { segment ->
            MAP_SEGMENT_BUILDING.matches(segment) ||
                MAP_SEGMENT_UNIT_FLOOR.matches(segment) ||
                MAP_SEGMENT_GATE.matches(segment) ||
                MAP_SEGMENT_ACTION.matches(segment)
        }
    }

    private fun isStandaloneDistanceLine(line: String): Boolean {
        val value = line.trim()
        if (!STANDALONE_DISTANCE.matches(value)) return false
        // 纯整数可能本身就是房号，只有带距离单位或小数点的独立行才按噪点丢弃。
        return value.any { it.isLetter() || it == '.' || it == '米' }
    }

    private fun isStatusLine(line: String): Boolean =
        STATUS_TIME.matches(line) || UI_BUTTON_LINE.matches(line)

    private fun isMapFragment(line: String): Boolean = MAP_FRAGMENT.matches(line.trim())

    /**
     * 识别取货商家店名（如「XX糕点店」「XX餐厅」），用于避免把商家误判为顾客送货地址。
     * 判定前先剥离尾部下拉箭头与括号分店后缀；含明确户室号/单元的地址行不算商家。
     */
    fun isLikelyMerchantLine(line: String): Boolean {
        val original = line.trim()
        if (original.isEmpty()) return false
        if (EXPLICIT_ROOM.containsMatchIn(original)) return false
        // 剥离前命中即可（如「某市某路1188号商铺」）。
        if (MERCHANT_SUFFIX.containsMatchIn(original)) return true
        // 再剥离尾部下拉符号与末尾分店/品类括号后重测（如「某甜品（糖水.小吃）」→「某甜品」）。
        val stripped = original
            .replace(TRAILING_ARROW_SUFFIX, "")
            .replace(TRAILING_BRANCH_OR_CATEGORY, "")
            .trim()
        if (stripped.isEmpty()) return false
        if (EXPLICIT_ROOM.containsMatchIn(stripped)) return false
        return MERCHANT_SUFFIX.containsMatchIn(stripped)
    }
}
