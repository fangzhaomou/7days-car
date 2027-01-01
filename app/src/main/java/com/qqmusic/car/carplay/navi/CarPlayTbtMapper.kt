package com.qqmusic.car.carplay.navi

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 领克 08 AR-HUD 与液晶仪表 TBT 转向图标、距离、ETA 与车道线精确映射器：
 * - 54 项 Apple ManeuverType (0..53) 映射 1:1 对齐领克原厂 `assets/tbt.cfg` 与 `TBTIconIdMapper`；
 * - 距离与 ETA 格式化 1:1 对齐 `ECarXClusterService` `IPCPFormat`；
 * - 42 项原厂单向高亮方向组合图标 + 2 项可变车道图标（暗 `55` / 亮 `62`）1:1 对齐领克 08 原厂高德 `LaneInfoResUtil`。
 */
object CarPlayTbtMapper {
    private const val DISTANCE_1KM = 1_000
    private const val DISTANCE_100KM = 100_000
    private const val DISTANCE_9999KM = 9_999_000

    /** 领克 08 原厂高德 `LaneInfoResUtil` 暗色可变车道图标 ID (`"23" -> 55`)。 */
    const val LANE_ICON_VARIABLE_DIM = 55

    /** 领克 08 原厂高德 `LaneInfoResUtil` 高亮可变车道图标 ID (`"Z2323" -> 62`)。 */
    const val LANE_ICON_VARIABLE = 62

    /**
     * Apple ManeuverType (0..53) -> Pair(左行区域/英日图标, 右行区域/中国左舵图标)。
     * 严格对照领克 08 原厂 `tbt.cfg` 与 `TBTIconIdMapper.java`（中国左舵 `driverSeat == 1` 取 `.second`）。
     */
    private val MANEUVER_TABLE: Array<Pair<Int, Int>> = arrayOf(
        109 to 109, // 0:  NO_TURN
        102 to 102, // 1:  LEFT_TURN
        103 to 103, // 2:  RIGHT_TURN
        109 to 109, // 3:  STRAIGHT_AHEAD
        119 to 108, // 4:  U_TURN
        120 to 120, // 5:  FOLLOW_THE_ROAD
        117 to 111, // 6:  ENTER_ROUNDABOUT
        118 to 112, // 7:  EXIT_ROUNDABOUT
        189 to 189, // 8:  OFF_RAMP
        190 to 190, // 9:  ON_RAMP
        191 to 191, // 10: END_OF_NAVIGATION
        192 to 192, // 11: START_ROUTE
        193 to 193, // 12: DESTINATION
        104 to 104, // 13: KEEP_LEFT
        105 to 105, // 14: KEEP_RIGHT
        184 to 184, // 15: ENTER_FERRY
        194 to 194, // 16: EXIT_FERRY
        195 to 195, // 17: CHANGE_FERRY
        119 to 108, // 18: START_ROUTE_WITH_U_TURN
        196 to 196, // 19: U_TURN_AT_ROUNDABOUT
        102 to 102, // 20: LEFT_TURN_AT_THE_END_OF_THE_ROAD
        103 to 103, // 21: RIGHT_TURN_AT_THE_END_OF_THE_ROAD
        197 to 197, // 22: HIGHWAY_OFF_RAMP_LEFT
        198 to 198, // 23: HIGHWAY_OFF_RAMP_RIGHT
        199 to 199, // 24: DESTINATION_LEFT
        200 to 200, // 25: DESTINATION_RIGHT
        119 to 108, // 26: U_TURN_WHEN_POSSIBLE
        201 to 201, // 27: END_OF_DIRECTIONS
        131 to 121, // 28: ROUNDABOUT_EXIT_1
        132 to 122, // 29: ROUNDABOUT_EXIT_2
        133 to 123, // 30: ROUNDABOUT_EXIT_3
        134 to 124, // 31: ROUNDABOUT_EXIT_4
        135 to 125, // 32: ROUNDABOUT_EXIT_5
        136 to 126, // 33: ROUNDABOUT_EXIT_6
        137 to 127, // 34: ROUNDABOUT_EXIT_7
        138 to 128, // 35: ROUNDABOUT_EXIT_8
        139 to 129, // 36: ROUNDABOUT_EXIT_9
        140 to 130, // 37: ROUNDABOUT_EXIT_10
        183 to 183, // 38: ROUNDABOUT_EXIT_11
        183 to 183, // 39: ROUNDABOUT_EXIT_12
        183 to 183, // 40: ROUNDABOUT_EXIT_13
        183 to 183, // 41: ROUNDABOUT_EXIT_14
        183 to 183, // 42: ROUNDABOUT_EXIT_15
        183 to 183, // 43: ROUNDABOUT_EXIT_16
        183 to 183, // 44: ROUNDABOUT_EXIT_17
        183 to 183, // 45: ROUNDABOUT_EXIT_18
        183 to 183, // 46: ROUNDABOUT_EXIT_19
        202 to 202, // 47: SHARP_LEFT_TURN
        203 to 203, // 48: SHARP_RIGHT_TURN
        104 to 104, // 49: SLIGHT_LEFT_TURN
        105 to 105, // 50: SLIGHT_RIGHT_TURN
        204 to 204, // 51: CHANGE_HIGHWAY
        205 to 205, // 52: CHANGE_HIGHWAY_LEFT
        206 to 206, // 53: CHANGE_HIGHWAY_RIGHT
    )

    /**
     * 领克 08 原厂高德 `LaneInfoResUtil` 100% 实测支持的车道箭头白名单表：
     * Key = `0[L][L*][R][R*][F][F*][U][U*]`。
     * 注意：领克 08 原厂高德与 AR-HUD/仪表固件仅使用「全暗」或「单向高亮」ID，
     * 严格剔除 `XSFNaviService` 百度扩展的多向全高亮 ID（`17/19/21/22/24/26/27/56/58/59`）与四向 ID（`90..94`），
     * 防止 Master 芯片图标表缺失或错位映射导致 HUD 高亮车道标错。
     */
    private val LANE_ICON_TABLE: Map<String, Int> = mapOf(
        // 单向
        "011000000" to 16, "010000000" to 1, // 左转
        "000110000" to 18, "000100000" to 3, // 右转
        "000001100" to 15, "000001000" to 0, // 直行
        "000000011" to 20, "000000010" to 5, // 掉头
        // 两向组合（严格对齐 LaneInfoResUtil：全暗 + 单向高亮）
        "010001000" to 2, "011001000" to 31, "010001100" to 30, // 左+直
        "000101000" to 4, "000111000" to 33, "000101100" to 32, // 右+直
        "010100000" to 6, "011100000" to 34, "010110000" to 35, // 左+右
        "010000010" to 11, "011000010" to 43, "010000011" to 44, // 左+掉头
        "000100010" to 50, "000110010" to 74, "000100011" to 75, // 右+掉头
        "000001010" to 9, "000001110" to 39, "000001011" to 40, // 直+掉头
        // 三向组合（严格对齐 LaneInfoResUtil：全暗 + 单向高亮）
        "010101000" to 7, "011101000" to 37, "010111000" to 38, "010101100" to 36, // 左+右+直
        "010100010" to 51, "011100010" to 76, "010110010" to 77, "010100011" to 78, // 左+右+掉头
        "010001010" to 49, "011001010" to 72, "010001110" to 71, "010001011" to 73, // 左+直+掉头
        "000101010" to 52, "000111010" to 80, "000101110" to 79, "000101011" to 81, // 右+直+掉头
    )

    /**
     * 将 Apple `ManeuverType (0..53)` 归类为主转向方向（`'F'` / `'L'` / `'R'` / `'U'`），
     * 用于在复合车道未单独给出 `highlightAngle` 时，结合当前路口转向动作精准选定唯一高亮箭头。
     */
    fun preferredDirectionForManeuver(maneuverType: Int): Char? = when (maneuverType) {
        0, 3, 5, 11 -> 'F'
        1, 13, 20, 22, 24, 47, 49, 52 -> 'L'
        2, 14, 21, 23, 25, 48, 50, 53 -> 'R'
        4, 18, 19, 26 -> 'U'
        else -> null
    }

    /**
     * 将 Apple `ManeuverType (0..53)` 映射为领克 AR-HUD / 仪表盘转向图标 ID。
     * @param leftHandTraffic `false` = 中国大陆等右行左舵地区（默认）；`true` = 英日等左行右舵地区。
     * 未知枚举返回 `0`（无指引），避免将无法识别的动作误导为直行。
     */
    fun mapManeuverType(maneuverType: Int, leftHandTraffic: Boolean = false): Int {
        if (maneuverType !in MANEUVER_TABLE.indices) return 0
        val pair = MANEUVER_TABLE[maneuverType]
        return if (leftHandTraffic) pair.first else pair.second
    }

    /**
     * 将单条 Apple iAP2 车道信息（方向角度列表 + 高亮角度 + 状态）转换为领克 08 原厂白名单车道箭头图标 ID。
     * @param maneuverType 当前路口 Apple `ManeuverType`（可选），用于复合车道缺省 `highlightAngle` 时推算单一高亮方向。
     * @param treatGoodAsRecommended 是否将 `status == 1 (Good)` 视为高亮推荐（整组同时存在 `Preferred (2)` 时应传 `false`，仅保留带显式高亮角或 `Preferred` 车道标亮）。
     * 返回 `-1` 表示该车道无有效方向角度。
     */
    fun mapLaneIconId(
        lane: CarPlayLaneInfo,
        maneuverType: Int = -1,
        treatGoodAsRecommended: Boolean = true,
    ): Int {
        var hasLeft = false
        var hasRight = false
        var hasFront = false
        var hasUturn = false

        fun classifyAngle(angleDeg: Int): Char {
            val norm = normalizeSignedAngle(angleDeg)
            return when {
                // Apple CPLane / 高德 CarPlay 常用 ±30° / ±45° 表示左前方/右前方岔口，直行通常为 0°
                abs(norm) <= 22 -> 'F'
                norm in -150..-23 -> 'L'
                norm in 23..150 -> 'R'
                else -> 'U'
            }
        }

        val validHighlight = lane.highlightAngle?.takeIf { abs(it) <= 180 }
        val allAngles = ArrayList<Int>(lane.angles.size + 1).apply {
            for (deg in lane.angles) {
                if (abs(deg) <= 180) add(deg)
            }
            // 兼容 Apple CPLane 旧版 secondaryAngles 不包含 primaryAngle 的场景
            if (validHighlight != null && !contains(validHighlight)) {
                add(validHighlight)
            }
        }
        if (allAngles.isEmpty()) return -1

        for (deg in allAngles) {
            when (classifyAngle(deg)) {
                'L' -> hasLeft = true
                'R' -> hasRight = true
                'F' -> hasFront = true
                'U' -> hasUturn = true
            }
        }

        val isRecommended = when (lane.status) {
            2 -> true
            1 -> treatGoodAsRecommended || validHighlight != null
            CarPlayLaneInfo.STATUS_UNSPECIFIED -> validHighlight != null
            else -> false // 0 = NotGood 明确非推荐
        }

        // 决定唯一高亮方向（领克 08 原厂高德表全部为单向高亮，绝不输出多向同时高亮的百度扩展 ID）
        val directionCount = (if (hasLeft) 1 else 0) +
            (if (hasRight) 1 else 0) +
            (if (hasFront) 1 else 0) +
            (if (hasUturn) 1 else 0)
        val highlightDir: Char? = if (isRecommended) {
            if (validHighlight != null) {
                val dir = classifyAngle(validHighlight)
                when (dir) {
                    'L' -> hasLeft = true
                    'R' -> hasRight = true
                    'F' -> hasFront = true
                    'U' -> hasUturn = true
                }
                dir
            } else if (directionCount == 1) {
                // 单方向车道无歧义，直接点亮唯一方向
                when {
                    hasFront -> 'F'
                    hasLeft -> 'L'
                    hasRight -> 'R'
                    hasUturn -> 'U'
                    else -> null
                }
            } else {
                // 复合车道未给显式 highlightAngle 时，仅当当前转向动作方向确属该车道可选方向才高亮；
                // 无法匹配动作或动作未知时回落全暗图标，绝不按固定优先级盲猜相反方向误导驾驶。
                val preferred = preferredDirectionForManeuver(maneuverType)
                val matchesPreferred = when (preferred) {
                    'L' -> hasLeft
                    'R' -> hasRight
                    'F' -> hasFront
                    'U' -> hasUturn
                    else -> false
                }
                if (matchesPreferred) preferred else null
            }
        } else {
            null
        }

        // 领克 08 原厂高德表无四向 (L+R+F+U) 切图：优先降级为包含高亮方向的合法三向组合
        if (hasLeft && hasRight && hasFront && hasUturn) {
            if (highlightDir == 'U') {
                hasRight = false // 降级为 左+直+掉头 (49/73)
            } else {
                hasUturn = false // 降级为 左+右+直 (7/36/37/38)
            }
        }

        val brightLeft = highlightDir == 'L' && hasLeft
        val brightRight = highlightDir == 'R' && hasRight
        val brightFront = highlightDir == 'F' && hasFront
        val brightUturn = highlightDir == 'U' && hasUturn

        val key = buildLaneKey(hasLeft, brightLeft, hasRight, brightRight, hasFront, brightFront, hasUturn, brightUturn)
        LANE_ICON_TABLE[key]?.let { return it }

        val dimKey = buildLaneKey(hasLeft, false, hasRight, false, hasFront, false, hasUturn, false)
        return LANE_ICON_TABLE[dimKey] ?: if (isRecommended) 15 else 0
    }

    /**
     * 将一整组 `0x5204` 车道按槽位索引映射为领克 08 原厂白名单车道图标 ID 列表：
     * - 同组同时出现 `Preferred (2)` 与 `Good (1)` 时，仅高亮 `Preferred (2)` 及带显式高亮角的车道，
     *   避免把次优可通行车道误标成亮白色；若全组无 `Preferred (2)`，则 `Good (1)` 正常标亮；
     * - 若整组无任何有效方向角度，返回空列表隐藏车道；
     * - 若组内已有有效方向车道，但个别槽位无角度（典型如高德 CarPlay 5 车道中的可变车道），
     *   按该槽位是否推荐区分领克原厂高亮可变车道 (`62`) 与暗色可变车道 (`55`) 原位占位，严格保证总车道数与左右槽位不错位。
     */
    fun mapLaneGroupIconIds(
        lanes: List<CarPlayLaneInfo>,
        maneuverType: Int = -1,
    ): List<Int> {
        if (lanes.isEmpty()) return emptyList()
        val sorted = lanes.sortedBy { it.index }
        val hasPreferred = sorted.any { it.status == 2 }
        val treatGoodAsRecommended = !hasPreferred
        val raw = sorted.map { lane ->
            mapLaneIconId(
                lane = lane,
                maneuverType = maneuverType,
                treatGoodAsRecommended = treatGoodAsRecommended,
            )
        }
        if (raw.all { it < 0 }) return emptyList()
        return sorted.indices.map { i ->
            val id = raw[i]
            if (id >= 0) {
                id
            } else {
                val lane = sorted[i]
                val variableRecommended = lane.status == 2 || (lane.status == 1 && treatGoodAsRecommended)
                if (variableRecommended) LANE_ICON_VARIABLE else LANE_ICON_VARIABLE_DIM
            }
        }
    }

    private fun buildLaneKey(
        l: Boolean,
        lb: Boolean,
        r: Boolean,
        rb: Boolean,
        f: Boolean,
        fb: Boolean,
        u: Boolean,
        ub: Boolean,
    ): String = buildString(9) {
        append('0')
        append(if (l) '1' else '0')
        append(if (lb) '1' else '0')
        append(if (r) '1' else '0')
        append(if (rb) '1' else '0')
        append(if (f) '1' else '0')
        append(if (fb) '1' else '0')
        append(if (u) '1' else '0')
        append(if (ub) '1' else '0')
    }

    private fun normalizeSignedAngle(angleDeg: Int): Int {
        var a = angleDeg % 360
        if (a > 180) a -= 360
        if (a < -180) a += 360
        return a
    }

    /**
     * 对齐领克 `IPCPFormat.formatNaviDistance(int meters)`：
     * - `< 1000m` -> `(meters, 0 [m])`
     * - `1000m .. < 100km` -> `(round(km * 10), 1 [km×10])`
     * - `100km .. 9999km` -> `((meters / 1000) * 10, 1 [km×10])`
     * - `> 9999km` -> `(99990, 1 [km×10])`
     */
    fun formatNaviDistance(meters: Int): Pair<Int, Int> {
        val m = meters.coerceAtLeast(0)
        if (m < DISTANCE_1KM) return m to 0
        if (m < DISTANCE_100KM) {
            val km = m / DISTANCE_1KM
            val tenth = ((m % DISTANCE_1KM) / 100.0f).roundToInt()
            val encoded = when (tenth) {
                0 -> km * 10
                10 -> (km + 1) * 10
                else -> km * 10 + tenth
            }
            return encoded to 1
        }
        if (m > DISTANCE_9999KM) return 99_990 to 1
        return ((m / DISTANCE_1KM) * 10) to 1
    }

    /**
     * 对齐领克 `IPCPFormat.parseNaviExtraDisplay`：优先尊重 iPhone 传来的格式化距离串与单位（如 `"1.2"` + `KM`），
     * 若缺失或格式不可解析，则回退 [formatNaviDistance]。
     */
    fun formatDisplayDistanceOrFallback(
        displayString: String?,
        displayUnit: CarPlayDistanceUnit?,
        fallbackMeters: Int,
    ): Pair<Int, Int> {
        if (!displayString.isNullOrBlank() && displayUnit != null) {
            val normalized = normalizeLocalizedDecimal(displayString)
            if (normalized != null) {
                when (displayUnit) {
                    CarPlayDistanceUnit.METERS -> {
                        val v = normalized.toDoubleOrNull()?.roundToInt()
                        if (v != null && v >= 0) return v to 0
                    }
                    CarPlayDistanceUnit.YARDS -> {
                        val v = normalized.toDoubleOrNull()?.roundToInt()
                        if (v != null && v >= 0) return v to 2
                    }
                    CarPlayDistanceUnit.FEET -> {
                        val v = normalized.toDoubleOrNull()?.roundToInt()
                        if (v != null && v >= 0) return v to 4
                    }
                    CarPlayDistanceUnit.KM -> {
                        val parts = normalized.split('.')
                        val twoDecimals = parts.size > 1 && parts[1].length > 1
                        val scale = if (twoDecimals) 2 else 1
                        val encoded = encodeFixedDecimal(normalized, scale)
                        if (encoded != null && encoded >= 0) {
                            return encoded to if (twoDecimals) 5 else 1
                        }
                    }
                    CarPlayDistanceUnit.MILES -> {
                        val encoded = encodeFixedDecimal(normalized, 2)
                        if (encoded != null && encoded >= 0) return encoded to 3
                    }
                }
            }
        }
        return formatNaviDistance(fallbackMeters)
    }

    private fun normalizeLocalizedDecimal(raw: String): String? {
        val cleaned = raw.trim().replace(" ", "").replace("\u00A0", "")
        if (cleaned.isEmpty()) return null
        val lastDot = cleaned.lastIndexOf('.')
        val lastComma = cleaned.lastIndexOf(',')
        val normalized = when {
            lastDot >= 0 && lastComma >= 0 -> {
                if (lastComma < lastDot) cleaned.replace(",", "") else cleaned.replace(".", "").replace(',', '.')
            }
            lastComma >= 0 -> {
                // 单逗号：3 位尾数视为千位分隔符，否则视为欧式小数点
                val after = cleaned.substring(lastComma + 1)
                if (after.length == 3 && cleaned.substring(0, lastComma).all { it.isDigit() }) {
                    cleaned.replace(",", "")
                } else {
                    cleaned.replace(',', '.')
                }
            }
            else -> cleaned
        }
        return normalized.takeIf { it.toBigDecimalOrNull() != null }
    }

    private fun encodeFixedDecimal(decimalStr: String, scale: Int): Int? = runCatching {
        val bd = BigDecimal(decimalStr).setScale(scale, RoundingMode.FLOOR)
        var factor = 1
        repeat(scale) { factor *= 10 }
        bd.multiply(BigDecimal(factor)).toInt()
    }.getOrNull()

    /**
     * 对齐领克 `IPCPFormat.formatNaviETAString(int remainSeconds)`：生成 `"14:35 到达"` / `"明天08:10 到达"`。
     */
    fun formatNaviEtaString(
        remainSeconds: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        if (remainSeconds <= 0) return ""
        val targetMillis = nowMillis + remainSeconds.toLong() * 1_000L
        val todayStart = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val dayOffset = ((targetMillis - todayStart) / 86_400_000L).toInt()
        val dayPrefix = when (dayOffset) {
            0 -> ""
            1 -> "明天"
            2 -> "后天"
            else -> {
                val cal = Calendar.getInstance().apply { timeInMillis = targetMillis }
                when (cal.get(Calendar.DAY_OF_WEEK)) {
                    Calendar.SUNDAY -> "周日"
                    Calendar.MONDAY -> "周一"
                    Calendar.TUESDAY -> "周二"
                    Calendar.WEDNESDAY -> "周三"
                    Calendar.THURSDAY -> "周四"
                    Calendar.FRIDAY -> "周五"
                    Calendar.SATURDAY -> "周六"
                    else -> ""
                }
            }
        }
        val hhmm = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(targetMillis))
        return "$dayPrefix$hhmm 到达"
    }
}
