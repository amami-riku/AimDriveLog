package jp.aimdrive.log.data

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

    /** 整備記録と給油記録を1つにまとめ、新しい順に並べる。同じ日は ODO が大きい順(ODO なしは後ろ)。item が null ならすべて。 */
    fun merge(maintenance: List<Maintenance>, fuel: List<Fuel>, item: String?): List<ServiceRecord> =
        (maintenance.map { ServiceRecord.Service(it) } + fuel.map { ServiceRecord.Refuel(it) })
            .filter { item == null || it.item == item }
            .sortedWith(
                compareByDescending<ServiceRecord> { it.date }
                    .thenByDescending { it.odo ?: -1 }
                    .thenByDescending { it.id }
            )
}
