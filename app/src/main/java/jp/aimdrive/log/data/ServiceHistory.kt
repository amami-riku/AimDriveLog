package jp.aimdrive.log.data

import java.util.Calendar

/** 整備履歴の一覧の1件(整備記録か給油記録) */
sealed interface ServiceRecord {
    val id: Long
    val date: Long
    val odo: Int?
    /** 項目名(「給油」か、整備記録の項目名) */
    val item: String

    data class Service(val record: Maintenance) : ServiceRecord {
        override val id get() = record.id
        override val date get() = record.date
        override val odo get() = record.odo
        override val item get() = record.item
    }

    data class Refuel(val record: Fuel) : ServiceRecord {
        override val id get() = record.id
        override val date get() = record.date
        override val odo get() = record.odo
        override val item get() = ServiceHistory.FUEL
    }
}

object ServiceHistory {
    const val FUEL = "給油"

    /** 絞り込みに使う項目名 */
    val items: List<String> = listOf(FUEL) + MaintenanceItems.all

    /** 整備記録と給油記録を1つにまとめ、新しい順に並べる。同じ日は ODO が大きい順(ODO なしは後ろ)。 */
    fun merge(maintenance: List<Maintenance>, fuel: List<Fuel>): List<ServiceRecord> =
        (maintenance.map { ServiceRecord.Service(it) } + fuel.map { ServiceRecord.Refuel(it) })
            .sortedWith(
                compareByDescending<ServiceRecord> { it.date }
                    .thenByDescending { it.odo ?: -1 }
                    .thenByDescending { it.id }
            )

    /** 項目と年で絞り込む。null はその条件で絞り込まない。 */
    fun filter(records: List<ServiceRecord>, item: String?, year: Int?): List<ServiceRecord> =
        records.filter { (item == null || it.item == item) && (year == null || yearOf(it.date) == year) }

    /** 記録がある年(新しい順) */
    fun years(records: List<ServiceRecord>): List<Int> = records.map { yearOf(it.date) }.distinct().sortedDescending()

    private fun yearOf(t: Long): Int = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.YEAR)
}
