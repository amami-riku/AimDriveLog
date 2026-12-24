package jp.aimdrive.log.data

import java.util.Calendar

/** 目安の距離(km)と期間(か月)。0 はその条件で判定しない。 */
data class ServiceLimit(val km: Int, val months: Int)

/** 目安を知らせる項目。item は整備記録の項目名(null は給油記録を見る)。 */
enum class ServiceKind(val label: String, val item: String?, val standard: ServiceLimit) {
    /** 給油は走行距離だけで判定する */
    FUEL("ガソリン", null, ServiceLimit(400, 0)),
    OIL("オイル", MaintenanceItems.OIL, ServiceLimit(5_000, 6)),
    TIRE("タイヤ", MaintenanceItems.TIRE, ServiceLimit(30_000, 48)),
    BATTERY("バッテリー", MaintenanceItems.BATTERY, ServiceLimit(50_000, 36)),
    ;

    val usesMonths: Boolean get() = this != FUEL
}

/** 前回の給油・交換の記録 */
data class ServiceLast(val date: Long, val odo: Int?)

/** 前回からの走行距離・期間と、目安に達したか */
data class ServiceStatus(
    val kind: ServiceKind,
    val limit: ServiceLimit,
    /** 前回の記録。null は記録なし(判定しない)。 */
    val last: ServiceLast?,
    /** 前回からの走行距離。前回の ODO がないときは null。 */
    val km: Int?,
    /** 前回から満何か月たったか */
    val months: Int?,
    val due: Boolean,
)

object ServiceGuide {
    val standards: Map<ServiceKind, ServiceLimit> = ServiceKind.entries.associateWith { it.standard }

    fun status(kind: ServiceKind, last: ServiceLast?, odo: Int, now: Long, limit: ServiceLimit): ServiceStatus {
        if (last == null) return ServiceStatus(kind, limit, null, null, null, false)
        val km = last.odo?.let { (odo - it).coerceAtLeast(0) }
        val months = monthsBetween(last.date, now)
        val due = (limit.km > 0 && km != null && km >= limit.km) ||
            (kind.usesMonths && limit.months > 0 && months >= limit.months)
        return ServiceStatus(kind, limit, last, km, months, due)
    }

    /** from から to までの満の月数(8/31 の6か月後は 2月末日) */
    fun monthsBetween(from: Long, to: Long): Int {
        if (to <= from) return 0
        val a = Calendar.getInstance().apply { timeInMillis = from }
        val b = Calendar.getInstance().apply { timeInMillis = to }
        val n = (b.get(Calendar.YEAR) - a.get(Calendar.YEAR)) * 12 + b.get(Calendar.MONTH) - a.get(Calendar.MONTH)
        a.add(Calendar.MONTH, n)
        return if (a.timeInMillis > to) n - 1 else n
    }
}
