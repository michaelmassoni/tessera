package io.github.michaelmassoni.tessera.health.engine

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What was left at [since] (epoch ms): doses taken from then on come off it (docs/health.md, Stock). */
@Serializable
data class Stock(
    val amount: Double,
    val since: Long,
    val unit: DoseUnit = DoseUnit.Capsule,
)

/** What's left of a medication now. */
data class Supply(
    val left: Double,
    val unit: DoseUnit,
    /** The days from today it covers, or null when that's more than a year, or can't be told. */
    val days: Int? = null,
    /** The doses it covers, of one taken as needed. */
    val doses: Int? = null,
    /** Doses are now in a unit that can't be taken off [unit], so it no longer goes down. */
    val mismatched: Boolean = false,
) {
    fun low(threshold: Int): Boolean = left <= 0 || (days ?: doses ?: Int.MAX_VALUE) <= threshold
}

private val DoseUnit.micrograms: Double?
    get() =
        when (this) {
            DoseUnit.Gram -> 1_000_000.0
            DoseUnit.Milligram -> 1_000.0
            DoseUnit.Microgram -> 1.0
            else -> null
        }

/** [amount] of this unit in [other], or null when one can't be turned into the other. */
fun DoseUnit.convert(
    amount: Double,
    other: DoseUnit,
): Double? {
    if (this == other) return amount
    return amount * (micrograms ?: return null) / (other.micrograms ?: return null)
}

/** The units stock can be counted in when a dose is in this one: a tub of 500 g covers doses in mg. */
fun DoseUnit.stockUnits(form: DoseForm): List<DoseUnit> = (listOf(this) + form.units.filter { convert(1.0, it) != null }).distinct()

/** What's left of [medication], or null when its stock isn't tracked. */
fun MedicationData.supply(
    medication: Medication,
    today: LocalDate,
): Supply? {
    val stock = medication.stock ?: return null
    val taken =
        logs
            .filter { it.medicationId == medication.id && it.status == DoseStatus.Taken && it.at >= stock.since }
            .sumOf { it.unit.convert(it.amount, stock.unit) ?: 0.0 }
    // Thirds and tenths don't add up exactly.
    val left = (stock.amount - taken).let { if (it < ROUNDING) 0.0 else it }
    val times = medication.plan.times
    val supply = Supply(left, stock.unit)
    if (times.any { it.unit.convert(it.amount, stock.unit) == null }) return supply.copy(mismatched = true)
    if (medication.asNeeded) {
        val dose = times.firstOrNull()?.let { it.unit.convert(it.amount, stock.unit) } ?: return supply
        return supply.copy(doses = ((left + ROUNDING) / dose).toInt())
    }
    return supply.copy(days = days(medication, today, left, stock.unit))
}

private fun MedicationData.days(
    medication: Medication,
    today: LocalDate,
    left: Double,
    unit: DoseUnit,
): Int? {
    var rest = left
    for (ahead in 0..STOCK_DAYS) {
        val date = today.plusDays(ahead.toLong())
        val times =
            when {
                ahead == 0 -> doses(medication, today).filter { it.log == null }.map { it.time }
                medication.scheduled(date) -> medication.planOn(date.toEpochDay()).times
                else -> emptyList()
            }
        rest -= times.sumOf { it.unit.convert(it.amount, unit) ?: 0.0 }
        if (rest < -ROUNDING) return ahead
    }
    return null
}

/** Adds [amount], in the stock's own unit, to what's left. */
fun MedicationData.refill(
    id: String,
    amount: Double,
    now: Long,
    today: LocalDate,
): MedicationData {
    val medication = medication(id) ?: return this
    val stock = medication.stock ?: return this
    val left = supply(medication, today)?.left ?: return this
    // Kept from when it was first set, so an answer taken back still returns to it. More taken than there was: from none.
    val refilled = if (left > 0) stock.copy(amount = stock.amount + amount) else Stock(amount, now, stock.unit)
    return save(medication.copy(stock = refilled))
}

/** The medications being taken that will run out soon: [MedicationData.lowDays] days, or that many doses taken as needed. */
fun MedicationData.runningLow(today: LocalDate): List<Pair<Medication, Supply>> =
    medications
        .filter { it.current(today) }
        .mapNotNull { medication -> supply(medication, today)?.takeIf { it.low(lowDays) }?.let { medication to it } }

/** Records a dose of an as-needed medication, taken at [at]. One a minute: a double tap can't record two. */
fun MedicationData.take(
    id: String,
    at: LocalDateTime,
    zone: ZoneId,
): MedicationData {
    val medication = medication(id) ?: return this
    val dose = medication.plan.times.firstOrNull() ?: return this
    val minutes = at.hour * 60 + at.minute
    val time = DoseLog.AS_NEEDED + minutes
    val day = at.toLocalDate().toEpochDay()
    if (logs.any { it.medicationId == id && it.day == day && it.timeId == time }) return this
    val zoned = at.atZone(zone)
    return copy(
        logs =
            logs +
                DoseLog(
                    medicationId = id,
                    day = day,
                    timeId = time,
                    status = DoseStatus.Taken,
                    at = zoned.toInstant().toEpochMilli(),
                    offset = zoned.offset.totalSeconds,
                    amount = dose.amount,
                    unit = dose.unit,
                    minutes = minutes,
                ),
    )
}

/** The last dose taken of [medication]. */
fun MedicationData.lastTaken(medication: Medication): DoseLog? =
    logs.filter { it.medicationId == medication.id && it.status == DoseStatus.Taken }.maxByOrNull { it.at }

private const val STOCK_DAYS = 365
private const val ROUNDING = 1e-6
