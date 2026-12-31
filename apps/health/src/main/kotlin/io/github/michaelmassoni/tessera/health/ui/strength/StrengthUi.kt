package io.github.michaelmassoni.tessera.health.ui.strength

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.engine.WeightUnit
import io.github.michaelmassoni.tessera.health.engine.strength.ActiveSession
import io.github.michaelmassoni.tessera.health.engine.strength.Exercise
import io.github.michaelmassoni.tessera.health.engine.strength.ExerciseKind
import io.github.michaelmassoni.tessera.health.engine.strength.Library
import io.github.michaelmassoni.tessera.health.engine.strength.Record
import io.github.michaelmassoni.tessera.health.engine.strength.RecordType
import io.github.michaelmassoni.tessera.health.engine.strength.Routine
import io.github.michaelmassoni.tessera.health.engine.strength.Session
import io.github.michaelmassoni.tessera.health.engine.strength.SetType
import io.github.michaelmassoni.tessera.health.engine.strength.StrengthData
import io.github.michaelmassoni.tessera.health.engine.strength.Weights
import io.github.michaelmassoni.tessera.health.engine.strength.WorkSet
import io.github.michaelmassoni.tessera.health.ui.clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What the strength screens show. */
data class StrengthState(
    val data: StrengthData = StrengthData(),
    val library: Library = Library(emptyList()),
) {
    val unit: WeightUnit get() = data.settings.unit
}

/** What the strength screens ask for. */
interface StrengthActions {
    /** Changes routines, the workout in progress or settings; saved in the background. */
    fun update(change: (StrengthData) -> StrengthData)

    /** Starts [session] as the workout in progress (asking for notifications for the rest timer). */
    fun start(session: ActiveSession)

    /**
     * Keeps [session] in the history (replacing one with its id), ends the workout in progress if
     * it was that one, saves [routine] if given, and writes the workout to Health Connect.
     */
    fun save(
        session: Session,
        routine: Routine?,
    )

    /** Takes [session] out of the history, and its session out of Health Connect. */
    fun delete(session: Session)

    fun now(): Long = System.currentTimeMillis()
}

private val photos = LruCache<String, Bitmap>(64)

/** An exercise's photo from the bundled library, cached; null when it has none. Blocking. */
internal fun loadPhoto(
    context: Context,
    id: String,
): Bitmap? =
    photos.get(id) ?: runCatching {
        context.assets.open("exercises/$id.webp").use { BitmapFactory.decodeStream(it) }
    }.getOrNull()?.also { photos.put(id, it) }

/** The exercise's photo from the library, round, or its equipment's icon. */
@Composable
fun ExercisePhoto(
    exercise: Exercise,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current || Build.FINGERPRINT == "robolectric"
    val photo by produceState<ImageBitmap?>(
        // Previews and screenshot tests (Robolectric) read it at once, so screenshots are the same every time.
        initialValue = if (inspection && exercise.image) loadPhoto(context, exercise.id)?.asImageBitmap() else null,
        exercise.id,
    ) {
        if (exercise.image && value == null) value = withContext(Dispatchers.IO) { loadPhoto(context, exercise.id)?.asImageBitmap() }
    }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        val image = photo
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Icon(
                painterResource(R.drawable.ic_fitness_center),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size / 2),
            )
        }
    }
}

@Composable
fun unitName(unit: WeightUnit): String = stringResource(if (unit == WeightUnit.Pounds) R.string.unit_lb else R.string.unit_kg)

/** "60 kg". */
@Composable
fun weightText(
    kg: Double,
    unit: WeightUnit,
): String = stringResource(R.string.weight_value, Weights.text(kg, unit), unitName(unit))

/** "1 h 14 min", "3 min 26 s", "21 s": spaced as the rest of Health writes durations. */
@Composable
fun durationText(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    val h = seconds / 3600
    val m = seconds / 60 % 60
    return when {
        h > 0 && m == 0L -> stringResource(R.string.duration_hours, h)
        h > 0 -> stringResource(R.string.duration_h_min, h, m)
        m > 0 && seconds % 60 == 0L -> stringResource(R.string.duration_minutes, m)
        m > 0 -> stringResource(R.string.duration_min_s, m, seconds % 60)
        else -> stringResource(R.string.duration_s, seconds)
    }
}

/** A set as the Previous column shows it: "50 kg × 12", "× 10", "1:30", "5 km · 25:00". */
@Composable
fun setText(
    set: WorkSet,
    kind: ExerciseKind,
    unit: WeightUnit,
): String =
    when {
        kind.weight && set.kg != null -> stringResource(R.string.set_weight_reps, weightText(set.kg, unit), set.reps ?: 0)
        kind.reps -> stringResource(R.string.set_reps, set.reps ?: 0)
        kind.distance -> stringResource(R.string.set_distance_time, Weights.number(set.km ?: 0.0), clock((set.seconds ?: 0) * 1000L))
        else -> clock((set.seconds ?: 0) * 1000L)
    }

@Composable
fun setTypeLetter(type: SetType): String? =
    when (type) {
        SetType.Normal -> null
        SetType.Warmup -> stringResource(R.string.set_warmup_letter)
        SetType.Drop -> stringResource(R.string.set_drop_letter)
        SetType.Failure -> stringResource(R.string.set_failure_letter)
    }

@Composable
fun setTypeName(type: SetType): String =
    stringResource(
        when (type) {
            SetType.Normal -> R.string.set_normal
            SetType.Warmup -> R.string.set_warmup
            SetType.Drop -> R.string.set_drop
            SetType.Failure -> R.string.set_failure
        },
    )

@Composable
fun recordName(type: RecordType): String =
    stringResource(
        when (type) {
            RecordType.HeaviestWeight -> R.string.record_heaviest
            RecordType.OneRepMax -> R.string.record_1rm
            RecordType.SetVolume -> R.string.record_set_volume
            RecordType.SessionVolume -> R.string.record_session_volume
            RecordType.MostReps -> R.string.record_most_reps
            RecordType.SessionReps -> R.string.record_session_reps
            RecordType.LongestTime -> R.string.record_longest_time
            RecordType.LongestDistance -> R.string.record_longest_distance
            RecordType.BestPace -> R.string.record_best_pace
        },
    )

@Composable
fun recordValue(
    record: Record,
    unit: WeightUnit,
): String =
    when (record.type) {
        RecordType.HeaviestWeight, RecordType.OneRepMax, RecordType.SetVolume, RecordType.SessionVolume -> weightText(record.value, unit)
        RecordType.MostReps, RecordType.SessionReps -> record.value.roundToInt().let { pluralStringResource(R.plurals.reps_value, it, it) }
        RecordType.LongestTime -> clock((record.value * 1000).toLong())
        RecordType.LongestDistance -> stringResource(R.string.km_value, Weights.number(record.value))
        RecordType.BestPace -> stringResource(R.string.pace_value, clock((record.value * 1000).toLong()))
    }

/** "Heaviest weight · 60 kg". */
@Composable
fun recordText(
    record: Record,
    unit: WeightUnit,
): String = stringResource(R.string.record_line, recordName(record.type), recordValue(record, unit))

@Composable
fun equipmentName(equipment: String): String =
    stringResource(
        when (equipment) {
            "barbell" -> R.string.equipment_barbell
            "dumbbell" -> R.string.equipment_dumbbell
            "machine" -> R.string.equipment_machine
            "cable" -> R.string.equipment_cable
            "kettlebells" -> R.string.equipment_kettlebell
            "bands" -> R.string.equipment_band
            "body only" -> R.string.equipment_body
            "e-z curl bar" -> R.string.equipment_ez_bar
            "medicine ball" -> R.string.equipment_medicine_ball
            "exercise ball" -> R.string.equipment_exercise_ball
            "foam roll" -> R.string.equipment_foam_roll
            else -> R.string.equipment_other
        },
    )

@Composable
fun muscleName(muscle: String): String =
    stringResource(
        when (muscle) {
            "chest" -> R.string.muscle_chest
            "shoulders" -> R.string.muscle_shoulders
            "biceps" -> R.string.muscle_biceps
            "triceps" -> R.string.muscle_triceps
            "forearms" -> R.string.muscle_forearms
            "lats" -> R.string.muscle_lats
            "middle back" -> R.string.muscle_middle_back
            "lower back" -> R.string.muscle_lower_back
            "traps" -> R.string.muscle_traps
            "neck" -> R.string.muscle_neck
            "abdominals" -> R.string.muscle_abdominals
            "quadriceps" -> R.string.muscle_quadriceps
            "hamstrings" -> R.string.muscle_hamstrings
            "glutes" -> R.string.muscle_glutes
            "calves" -> R.string.muscle_calves
            "adductors" -> R.string.muscle_adductors
            "abductors" -> R.string.muscle_abductors
            else -> R.string.muscle_other
        },
    )

@Composable
fun kindName(kind: ExerciseKind): String =
    stringResource(
        when (kind) {
            ExerciseKind.Weight -> R.string.kind_weight
            ExerciseKind.Reps -> R.string.kind_reps
            ExerciseKind.Weighted -> R.string.kind_weighted
            ExerciseKind.Assisted -> R.string.kind_assisted
            ExerciseKind.Duration -> R.string.kind_duration
            ExerciseKind.Distance -> R.string.kind_distance
        },
    )

/** "Off", "1min 30s". */
@Composable
fun restText(seconds: Int): String = if (seconds <= 0) stringResource(R.string.rest_off) else durationText(seconds * 1000L)

/** The rest times offered: Off, 15 s steps to 2 min, then 30 s steps to 5 min. */
val REST_CHOICES: List<Int> = listOf(0) + (15..120 step 15) + (150..300 step 30)

/** A whole row that acts as one button. */
fun Modifier.clickableRow(onClick: () -> Unit): Modifier = clickable(onClick = onClick)

@Composable
fun pluralWorkouts(count: Int): String = pluralStringResource(R.plurals.workouts_count, count, count)
