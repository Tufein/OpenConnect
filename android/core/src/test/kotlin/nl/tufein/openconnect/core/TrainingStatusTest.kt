package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.20.0 (C5): the training status from the load and the move of the VO2max estimate, one test per cell of the table. */
class TrainingStatusTest {
    private val monday = LocalDate.parse("2026-05-04")

    /** Six weeks of load: 100 each, except the week before this one ([previousWeek]) and this one (100 times [ratio]). */
    private fun load(status: LoadStatus, ratio: Double, previousWeek: Double = 100.0): TrainingLoad {
        val weeks = (0 until 6).map { monday.plusWeeks(it.toLong()) to 100.0 }.toMutableList()
        weeks[4] = weeks[4].first to previousWeek
        weeks[5] = weeks[5].first to 100.0 * ratio
        return TrainingLoad(weeks, acute = 100.0 * ratio, chronicWeekly = 100.0, ratio = ratio, status = status)
    }

    private fun vo2(vararg values: Double) = Vo2Summary(
        current = values.last(),
        estimates = values.mapIndexed { i, v -> Vo2Estimate("r$i", LocalDate.parse("2026-04-01").plusDays(i * 6L), v) },
    )

    private val rising = vo2(44.0, 44.5, 46.0, 46.5)
    private val flat = vo2(45.0, 45.4, 45.2, 45.6)
    private val falling = vo2(47.0, 46.5, 45.0, 44.5)

    private fun state(load: TrainingLoad, vo2: Vo2Summary?) = assertNotNull(TrainingStatusCalculator.compute(load, vo2)).state

    @Test
    fun `steady load with rising fitness is productive`() = assertEquals(TrainingState.PRODUCTIVE, state(load(LoadStatus.STEADY, 1.0), rising))

    @Test
    fun `heavy load with rising fitness is productive too`() = assertEquals(TrainingState.PRODUCTIVE, state(load(LoadStatus.HEAVY, 1.4), rising))

    @Test
    fun `steady load with flat fitness is maintaining`() = assertEquals(TrainingState.MAINTAINING, state(load(LoadStatus.STEADY, 1.0), flat))

    @Test
    fun `heavy load with flat fitness is maintaining`() = assertEquals(TrainingState.MAINTAINING, state(load(LoadStatus.HEAVY, 1.4), flat))

    @Test
    fun `steady load with falling fitness is unproductive`() = assertEquals(TrainingState.UNPRODUCTIVE, state(load(LoadStatus.STEADY, 1.0), falling))

    @Test
    fun `heavy load with falling fitness is overreaching`() = assertEquals(TrainingState.OVERREACHING, state(load(LoadStatus.HEAVY, 1.4), falling))

    @Test
    fun `a big jump in load is overreaching whatever the fitness does`() {
        for (v in listOf(rising, flat, falling, null)) assertEquals(TrainingState.OVERREACHING, state(load(LoadStatus.OVERREACHING, 1.8), v))
    }

    @Test
    fun `a light week is recovery while fitness holds or rises`() {
        for (v in listOf(rising, flat, null)) assertEquals(TrainingState.RECOVERY, state(load(LoadStatus.LIGHT, 0.5), v))
    }

    @Test
    fun `a light week after a light week with falling fitness is detraining`() =
        assertEquals(TrainingState.DETRAINING, state(load(LoadStatus.LIGHT, 0.5, previousWeek = 60.0), falling))

    @Test
    fun `one light week after a normal one with falling fitness is still recovery`() =
        assertEquals(TrainingState.RECOVERY, state(load(LoadStatus.LIGHT, 0.5, previousWeek = 100.0), falling))

    @Test
    fun `without a VO2max the trend is unknown and the load alone decides`() {
        val status = assertNotNull(TrainingStatusCalculator.compute(load(LoadStatus.STEADY, 1.0), null))
        assertEquals(Vo2Trend.UNKNOWN, status.trend)
        assertNull(status.vo2Change)
        assertEquals(TrainingState.MAINTAINING, status.state)
    }

    @Test
    fun `fewer than four estimates is too few to call a trend`() {
        assertNull(TrainingStatusCalculator.vo2Change(vo2(40.0, 50.0, 55.0)))
        assertEquals(Vo2Trend.UNKNOWN, TrainingStatusCalculator.trend(TrainingStatusCalculator.vo2Change(vo2(40.0, 50.0))))
    }

    @Test
    fun `the change is the newer half against the older half and a step of one counts`() {
        assertEquals(2.0, assertNotNull(TrainingStatusCalculator.vo2Change(rising)), 1e-9) // (46.0 + 46.5)/2 - (44.0 + 44.5)/2
        assertEquals(Vo2Trend.UP, TrainingStatusCalculator.trend(1.0))
        assertEquals(Vo2Trend.FLAT, TrainingStatusCalculator.trend(0.99))
        assertEquals(Vo2Trend.FLAT, TrainingStatusCalculator.trend(-0.99))
        assertEquals(Vo2Trend.DOWN, TrainingStatusCalculator.trend(-1.0))
    }

    @Test
    fun `an odd number of estimates leaves the middle one out`() {
        assertEquals(2.0, assertNotNull(TrainingStatusCalculator.vo2Change(vo2(44.0, 45.0, 99.0, 46.0, 47.0))), 1e-9) // 46.5 - 44.5
    }

    @Test
    fun `the status carries what it was decided from and no load means no status`() {
        val status = assertNotNull(TrainingStatusCalculator.compute(load(LoadStatus.HEAVY, 1.4), rising))
        assertEquals(LoadStatus.HEAVY, status.load)
        assertEquals(1.4, status.loadRatio, 1e-9)
        assertEquals(Vo2Trend.UP, status.trend)
        assertNull(TrainingStatusCalculator.compute(null, rising))
    }
}
