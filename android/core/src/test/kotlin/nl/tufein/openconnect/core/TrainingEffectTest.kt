// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.Formats
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * v1.65.0 (B2): the Training Effect a Garmin watch works out for an activity (aerobic and anaerobic, 0.0 to 5.0), its
 * exercise load, and the effort and feel the person answers on the watch afterwards, read from the FIT session, kept through the database,
 * the backup and a merge, and put into Garmin's words.
 */
class TrainingEffectTest {
    private val run = TestData.activity(start = Instant.parse("2026-11-29T07:30:00Z"))
    private val withEffect = run.copy(aerobicEffect = 3.2, anaerobicEffect = 1.1, perceivedEffort = 7, feel = 75, trainingLoad = 144.0)

    @Test
    fun `Garmin's words follow the value`() {
        val levels = listOf(0.0, 0.9, 1.0, 1.9, 2.0, 2.9, 3.0, 3.9, 4.0, 4.9, 5.0).map { TrainingEffects.level(it) }
        assertEquals(
            listOf(
                EffectLevel.NONE, EffectLevel.NONE, EffectLevel.MINOR, EffectLevel.MINOR, EffectLevel.MAINTAINING, EffectLevel.MAINTAINING,
                EffectLevel.IMPROVING, EffectLevel.IMPROVING, EffectLevel.HIGHLY_IMPROVING, EffectLevel.HIGHLY_IMPROVING, EffectLevel.OVERREACHING,
            ),
            levels,
        )
        assertEquals(
            listOf(
                EffortLevel.VERY_LIGHT, EffortLevel.LIGHT, EffortLevel.LIGHT, EffortLevel.MODERATE, EffortLevel.MODERATE, EffortLevel.MODERATE,
                EffortLevel.HARD, EffortLevel.HARD, EffortLevel.VERY_HARD, EffortLevel.MAXIMUM,
            ),
            (1..10).map { TrainingEffects.effortLevel(it) },
        )
        assertEquals(
            listOf(FeelLevel.VERY_WEAK, FeelLevel.WEAK, FeelLevel.NORMAL, FeelLevel.STRONG, FeelLevel.VERY_STRONG),
            listOf(0, 25, 50, 75, 100).map { TrainingEffects.feelLevel(it) },
        )
    }

    @Test
    fun `the FIT values are tenths and times ten, and what the watch cannot say is no value`() {
        assertEquals(3.2, TrainingEffects.fromFit(32))
        assertEquals(0.0, TrainingEffects.fromFit(0), "no benefit is a value")
        assertEquals(5.0, TrainingEffects.fromFit(50))
        assertNull(TrainingEffects.fromFit(51))
        assertNull(TrainingEffects.fromFit(null))

        assertEquals(7, TrainingEffects.effortFromFit(70))
        assertEquals(7, TrainingEffects.effortFromFit(65), "half a step rounds up")
        assertEquals(1, TrainingEffects.effortFromFit(5))
        assertNull(TrainingEffects.effortFromFit(0), "not answered")
        assertNull(TrainingEffects.effortFromFit(101))

        assertEquals(0, TrainingEffects.feelFromFit(0), "very weak is an answer")
        assertEquals(100, TrainingEffects.feelFromFit(100))
        assertNull(TrainingEffects.feelFromFit(101))

        assertEquals(144.0, TrainingEffects.loadFromFit(144L * 65_536), "the load has scale 65536")
        assertEquals(87.5, TrainingEffects.loadFromFit(5_734_400))
        assertEquals(0.0, TrainingEffects.loadFromFit(0))
        assertNull(TrainingEffects.loadFromFit(-65_536), "a negative load is no value")
        assertNull(TrainingEffects.loadFromFit(0x7FFF_FFFFL), "the largest sint32 is far above any real load")
        assertEquals(144L * 65_536, TrainingEffects.loadToFit(144.0))
        assertNull(TrainingEffects.loadToFit(Double.NaN))
    }

    @Test
    fun `a FIT file keeps them both ways, and a file without them has none`() {
        val back = Formats.import(Formats.export(withEffect, "fit").bytes, "run.fit")
        assertEquals(
            listOf<Any?>(3.2, 1.1, 7, 75, 144.0),
            listOf(back.aerobicEffect, back.anaerobicEffect, back.perceivedEffort, back.feel, back.trainingLoad),
        )

        val plain = Formats.import(Formats.export(run, "fit").bytes, "run.fit")
        assertEquals(
            listOf<Any?>(null, null, null, null, null),
            listOf(plain.aerobicEffect, plain.anaerobicEffect, plain.perceivedEffort, plain.feel, plain.trainingLoad),
        )
        assertEquals(
            listOf(plain.durationS, plain.distanceM, plain.avgHr, plain.maxHr, plain.calories),
            listOf(back.durationS, back.distanceM, back.avgHr, back.maxHr, back.calories),
            "the rest of the session reads the same with them",
        )
    }

    @Test
    fun `a backup keeps them, an older backup has none, and impossible values are dropped`() {
        val repo = InMemoryRepository().apply { upsertActivity(withEffect) }
        val restored = InMemoryRepository()
        Backup.restore(Backup.write(repo, Instant.parse("2026-11-30T12:00:00Z")), restored)
        val back = restored.getActivity(withEffect.id)!!
        assertEquals(
            listOf<Any?>(3.2, 1.1, 7, 75, 144.0),
            listOf(back.aerobicEffect, back.anaerobicEffect, back.perceivedEffort, back.feel, back.trainingLoad),
        )

        val json = Backup.writePart(listOf(run), emptyList(), emptyList(), Instant.parse("2026-11-30T12:00:00Z"))
        for (key in listOf("aerobicEffect", "anaerobicEffect", "perceivedEffort", "feel", "trainingLoad")) {
            assertEquals(false, json.contains("\"$key\""), "an activity without them writes no $key, like a backup from before v1.65.0")
        }

        val odd = repo.apply { upsertActivity(withEffect.copy(aerobicEffect = 7.5, perceivedEffort = 12, feel = -1, trainingLoad = -3.0)) }
        val oddBack = InMemoryRepository()
        Backup.restore(Backup.write(odd, Instant.parse("2026-11-30T12:00:00Z")), oddBack)
        val a = oddBack.getActivity(withEffect.id)!!
        assertEquals(listOf<Any?>(null, 1.1, null, null, null), listOf(a.aerobicEffect, a.anaerobicEffect, a.perceivedEffort, a.feel, a.trainingLoad))
    }

    @Test
    fun `merging two recordings of one run keeps what either had`() {
        val fromWatch = run.copy(id = "watch:1", aerobicEffect = 3.2, anaerobicEffect = 1.1, trainingLoad = 144.0)
        val fromPhone = run.copy(id = "import:1", perceivedEffort = 6, feel = 50)
        val merged = ActivityMerge.fill(fromPhone, fromWatch)
        assertEquals(
            listOf<Any?>(3.2, 1.1, 6, 50, 144.0),
            listOf(merged.aerobicEffect, merged.anaerobicEffect, merged.perceivedEffort, merged.feel, merged.trainingLoad),
        )
        assertEquals(4.0, ActivityMerge.fill(fromWatch.copy(aerobicEffect = 4.0), fromWatch).aerobicEffect, "the kept one's own value wins")
    }
}
