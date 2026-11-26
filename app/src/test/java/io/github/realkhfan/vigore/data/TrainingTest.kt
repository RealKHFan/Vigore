package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainingTest {
    @Test fun platesPerSide() {
        val plates = TrainingSettings.PLATES
        assertEquals(Plates.Load(listOf(20.0, 2.5), 0.0), Plates.load(65.0, 20.0, plates))
        assertEquals(Plates.Load(listOf(25.0, 25.0, 25.0, 10.0, 1.25), 0.0), Plates.load(192.5, 20.0, plates))
        assertEquals(Plates.Load(emptyList(), 0.0), Plates.load(20.0, 20.0, plates)) // the bar alone
        assertEquals(Plates.Load(emptyList(), 0.0), Plates.load(15.0, 20.0, plates))
        // 61 kg can't be made with 1.25 as the smallest plate: 60 is the nearest below.
        assertEquals(Plates.Load(listOf(20.0), 1.0), Plates.load(61.0, 20.0, plates))
        assertEquals(Plates.Load(listOf(10.0, 10.0), 0.0), Plates.load(60.0, 20.0, listOf(10.0))) // only tens
    }

    @Test fun warmUpsFromTheWorkingWeight() {
        assertEquals(listOf(40.0 to 8, 60.0 to 5, 80.0 to 3), WarmUps.sets(100.0, 2.5, 20.0))
        assertEquals(listOf(30.0 to 8, 47.5 to 5, 62.5 to 3), WarmUps.sets(80.0, 2.5, 20.0)) // rounded down to 2.5
        assertEquals(listOf(20.0 to 8, 27.5 to 3), WarmUps.sets(35.0, 2.5, 20.0)) // the empty bar at least, no repeats
        assertEquals(emptyList<Pair<Double, Int>>(), WarmUps.sets(20.0, 2.5, 20.0)) // nothing lighter than the bar
        assertEquals(listOf(4.0 to 8, 6.0 to 5, 8.0 to 3), WarmUps.sets(10.0, 1.0, 0.0)) // dumbbells, no bar
        assertEquals(listOf(2.0 to 8), WarmUps.sets(7.5, 2.0, 0.0, listOf(2.0, 7.5))) // only dumbbells you have
        assertEquals(listOf(2.0 to 8, 5.0 to 5, 7.5 to 3), WarmUps.sets(10.0, 2.0, 0.0, listOf(2.0, 5.0, 7.5, 10.0)))
        assertEquals(emptyList<Pair<Double, Int>>(), WarmUps.sets(2.0, 2.0, 0.0, listOf(2.0, 7.5))) // nothing lighter
    }

    private val library = listOf(
        Exercise("fed:Barbell_Squat", "Barbell Squat", "barbell", listOf("quadriceps")),
        Exercise("fed:Front_Squat", "Front Barbell Squat", "barbell", listOf("quadriceps")),
        Exercise("fed:Squat_Jumps", "Jump Squat", "body only", listOf("quadriceps")),
        Exercise("fed:Bench", "Barbell Bench Press - Medium Grip", "barbell", listOf("chest")),
    )

    @Test fun searchFindsAllWordsAndPutsYourExercisesFirst() {
        assertEquals(listOf("Barbell Squat", "Front Barbell Squat"), Exercises.search(library, "squat barbell", null, emptyMap()).map { it.name })
        assertEquals(listOf("Barbell Squat", "Front Barbell Squat", "Jump Squat"), Exercises.search(library, "squat", MuscleGroup.LEGS, emptyMap()).map { it.name })
        assertEquals("Jump Squat", Exercises.search(library, "squat", null, mapOf("fed:Squat_Jumps" to 4)).first().name)
        assertEquals(listOf("Barbell Bench Press - Medium Grip"), Exercises.search(library, "", MuscleGroup.CHEST, emptyMap()).map { it.name })
        assertEquals(4, Exercises.search(library, "  ", null, emptyMap()).size)
    }

    @Test fun setsReadShort() {
        assertEquals("80 × 8", setText(WorkoutSet(workout = 1, exercise = "x", name = "x", pos = 0, n = 0, kg = 80.0, reps = 8)))
        assertEquals("82.5 × 6 @2", setText(WorkoutSet(workout = 1, exercise = "x", name = "x", pos = 0, n = 0, kg = 82.5, reps = 6, rir = 2)))
        assertEquals("– × –", setText(WorkoutSet(workout = 1, exercise = "x", name = "x", pos = 0, n = 0)))
        assertEquals(120.0, epley(100.0, 5, 1), 1e-9) // 6 reps' worth
    }
}
