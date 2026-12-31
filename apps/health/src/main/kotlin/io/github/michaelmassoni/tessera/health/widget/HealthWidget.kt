package io.github.michaelmassoni.tessera.health.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.wrapContentHeight
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.michaelmassoni.tessera.health.MainActivity
import io.github.michaelmassoni.tessera.health.R
import io.github.michaelmassoni.tessera.health.data.Connect
import io.github.michaelmassoni.tessera.health.engine.DoseKey
import io.github.michaelmassoni.tessera.health.engine.DoseStatus
import io.github.michaelmassoni.tessera.health.engine.HealthData
import io.github.michaelmassoni.tessera.health.engine.MedicationData
import io.github.michaelmassoni.tessera.health.engine.StepsSeen
import io.github.michaelmassoni.tessera.health.engine.Widget
import io.github.michaelmassoni.tessera.health.engine.WidgetDose
import io.github.michaelmassoni.tessera.health.engine.WidgetHabit
import io.github.michaelmassoni.tessera.health.engine.WidgetModel
import io.github.michaelmassoni.tessera.health.engine.WidgetSteps
import io.github.michaelmassoni.tessera.health.healthStore
import io.github.michaelmassoni.tessera.health.medicationStore
import io.github.michaelmassoni.tessera.health.ui.timeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Today's steps against the goal and today's habits to tick off (docs/health.md, Widget). */
class HealthWidget(
    /** For the settings page, which draws it over and over: today's steps aren't read again. */
    private val preview: Boolean = false,
) : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        val store = context.healthStore
        // Glance calls this on the main thread: the files and Health Connect are read off it.
        val (data, seen, medications) =
            withContext(Dispatchers.IO) {
                if (!preview) readSteps(context)
                Triple(store.current(), store.stepsSeen(), context.medicationStore.current())
            }
        // The session outlives this call, and an update alone sends what it last drew: the count that [draw] keeps in the
        // widget's state makes it read again. The stores aren't collected, as a change would then be sent twice.
        provideContent {
            val state = currentState<Preferences>()
            val settings = HealthWidgetSettings.from(state)
            val model =
                remember(state) {
                    Widget
                        .model(
                            store.data.value ?: data,
                            LocalDate.now(),
                            null,
                            store.seen.value ?: seen,
                        ).copy(doses = Widget.doses(context.medicationStore.data.value ?: medications, LocalDateTime.now()))
                        .shown(settings.showSteps, settings.list, settings.hideDoneHabits, settings.hideTakenDoses)
                }
            GlanceTheme { Content(context, model, settings.showHeading) }
        }
    }

    @Composable
    private fun Content(
        context: Context,
        model: WidgetModel,
        heading: Boolean,
    ) {
        val openApp = actionStartActivity(open(context))
        Column(
            GlanceModifier
                .fillMaxSize()
                .cornerRadius(28.dp)
                .background(GlanceTheme.colors.widgetBackground)
                .clickable(openApp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (heading) {
                Text(
                    context.getString(R.string.today),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Medium),
                    modifier = GlanceModifier.padding(bottom = 4.dp),
                )
            }
            model.steps?.let { Steps(context, it) }
            if (model.habits.isEmpty() && model.doses.isEmpty()) {
                Text(
                    context.getString(if (model.allDone) R.string.widget_all_done else R.string.no_habits_today),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 8.dp).clickable(openApp),
                )
            } else {
                // Only as tall as its rows, so the space under them is the background (which opens the app).
                LazyColumn(GlanceModifier.fillMaxWidth().wrapContentHeight()) {
                    items(model.doses, itemId = { it.key.hashCode().toLong() }) { dose -> DoseRow(context, dose) }
                    items(model.habits, itemId = { it.id.hashCode().toLong() }) { habit -> HabitRow(context, habit) }
                }
            }
        }
    }

    @Composable
    private fun Steps(
        context: Context,
        steps: WidgetSteps,
    ) {
        val format = NumberFormat.getIntegerInstance()
        val count = steps.steps
        val (text, description, action) =
            if (count == null) {
                // Health can't read in the background and hasn't read today: open it, which asks for that.
                val text = context.getString(R.string.widget_steps_update)
                Triple(text, text, actionStartActivity(open(context).putExtra(MainActivity.EXTRA_ASK_BACKGROUND, true)))
            } else {
                Triple(
                    context.getString(R.string.widget_steps, format.format(count), format.format(steps.goal)),
                    context.getString(R.string.widget_steps_description, format.format(count), format.format(steps.goal)),
                    actionStartActivity(open(context)),
                )
            }
        Column(
            GlanceModifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clickable(action)
                .semantics { contentDescription = description },
        ) {
            Text(text, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp))
            Spacer(GlanceModifier.height(4.dp))
            LinearProgressIndicator(
                progress = steps.fraction,
                modifier = GlanceModifier.fillMaxWidth().height(6.dp),
                color = GlanceTheme.colors.primary,
                backgroundColor = GlanceTheme.colors.secondaryContainer,
            )
            Spacer(GlanceModifier.height(4.dp))
        }
    }

    @Composable
    private fun DoseRow(
        context: Context,
        dose: WidgetDose,
    ) {
        val label = dose.name + " · " + (dose.time?.let(::timeText) ?: context.getString(R.string.any_time))
        val state = context.getString(if (dose.taken) R.string.dose_taken else R.string.dose_not_taken)
        CheckBox(
            checked = dose.taken,
            onCheckedChange = actionRunCallback<TickDose>(actionParametersOf(DOSE to dose.key.toString(), TAKEN to !dose.taken)),
            text = label,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth().semantics { contentDescription = "$label, $state" },
        )
    }

    @Composable
    private fun HabitRow(
        context: Context,
        habit: WidgetHabit,
    ) {
        val label =
            when {
                habit.target > 1 -> context.getString(R.string.habit_count, habit.name, habit.count, habit.target)
                habit.week != null -> context.getString(R.string.habit_count, habit.name, habit.week.first, habit.week.second)
                else -> habit.name
            }
        val state = context.getString(if (habit.done) R.string.done_today else R.string.not_done_today)
        // The checkbox's own text, so the whole row is one touch target.
        CheckBox(
            checked = habit.done,
            onCheckedChange = actionRunCallback<TickHabit>(actionParametersOf(HABIT to habit.id, DELTA to habit.tickDelta)),
            text = label,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth().semantics { contentDescription = "$label, $state" },
        )
    }

    companion object {
        val HABIT = ActionParameters.Key<String>("habit")
        val DELTA = ActionParameters.Key<Int>("delta")
        val DOSE = ActionParameters.Key<String>("dose")
        val TAKEN = ActionParameters.Key<Boolean>("taken")

        private fun open(context: Context) =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Reads today's steps where Health may read in the background, then redraws placed widgets; does nothing when there are none. */
        suspend fun refresh(context: Context) {
            if (GlanceAppWidgetManager(context).getGlanceIds(HealthWidget::class.java).isEmpty()) return
            withContext(Dispatchers.IO) { readSteps(context) }
            draw(context)
        }

        /** The habits and medications last drawn, so that nothing is drawn twice. */
        private var drawn: Pair<HealthData, MedicationData>? = null

        private val DRAWS = intPreferencesKey("draws")

        /** Has each placed widget read the stores again, in one update. */
        private suspend fun draw(context: Context) =
            GlanceAppWidgetManager(context).getGlanceIds(HealthWidget::class.java).forEach { id ->
                updateAppWidgetState(context, id) { it[DRAWS] = (it[DRAWS] ?: 0) + 1 }
                HealthWidget().update(context, id)
            }

        /**
         * Redraws placed widgets after a tick or an edit, once: a tick does it at once, and the application, which
         * sees the same change a little later, finds it drawn. Steps aren't read again for it.
         */
        suspend fun redraw(context: Context) {
            val now = withContext(Dispatchers.IO) { context.healthStore.current() to context.medicationStore.current() }
            synchronized(this) {
                val last = drawn
                if (last != null && last.first === now.first && last.second === now.second) return
                drawn = now
            }
            draw(context)
        }

        /** Saves today's total when Health Connect lets the widget read it; the widget shows it at its next update. */
        private suspend fun readSteps(context: Context) {
            val connect = Connect(context)
            if (!connect.readsInBackground()) return
            val steps = connect.stepsToday() ?: return
            context.healthStore.saveStepsSeen(StepsSeen(LocalDate.now().toEpochDay(), steps))
        }
    }
}

/** Ticks a habit from the widget, as Today's chip does. */
class TickHabit : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val id = parameters[HealthWidget.HABIT] ?: return
        val delta = parameters[HealthWidget.DELTA] ?: return
        withContext(Dispatchers.IO) { context.healthStore.update { it.checkIn(id, LocalDate.now(), delta) } }
        HealthWidget.redraw(context)
    }
}

/** Ticks a dose from the widget, or takes that back. The application brings reminders up to date. */
class TickDose : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val key = parameters[HealthWidget.DOSE]?.let(DoseKey::parse) ?: return
        val status = if (parameters[HealthWidget.TAKEN] == true) DoseStatus.Taken else null
        withContext(Dispatchers.IO) {
            context.medicationStore.update { it.answer(listOf(key), status, LocalDateTime.now(), ZoneId.systemDefault()) }
        }
        HealthWidget.redraw(context)
    }
}

class HealthWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HealthWidget()
}
