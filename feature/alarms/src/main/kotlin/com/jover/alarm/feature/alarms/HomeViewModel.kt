package com.jover.alarm.feature.alarms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jover.alarm.core.alarm.AlarmEngine
import com.jover.alarm.core.schedule.Alarm
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmPlan
import com.jover.alarm.core.schedule.AlarmGroup
import com.jover.alarm.core.schedule.GroupEdit
import com.jover.alarm.core.schedule.SeriesPreview
import com.jover.alarm.core.schedule.SeriesResult
import com.jover.alarm.core.schedule.UndoResult
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface SeriesStatus {
    data object Idle : SeriesStatus
    data object Saving : SeriesStatus
    data object Stale : SeriesStatus
    data class Saved(val result: SeriesResult) : SeriesStatus
}

data class HomeState(
    val plans: List<AlarmPlan>,
    val access: AlarmAccess,
    val fullScreen: Boolean,
    val now: Instant,
    val probeDenied: Boolean = false,
    val groups: List<AlarmGroup> = emptyList(),
    val seriesStatus: SeriesStatus = SeriesStatus.Idle,
    val undoProblem: UndoResult.Problem? = null,
) {
    val alarms = plans.filterNot { it.alarm.id == AlarmEngine.PROBE }
    val ungrouped = alarms.filter { it.alarm.groupId == null }
    val probe = plans.firstOrNull { it.alarm.id == AlarmEngine.PROBE }?.event
    val next = if (access != AlarmAccess.Ready) null else plans
        .filter { it.nextAt?.isAfter(now) == true }
        .minByOrNull { checkNotNull(it.nextAt) }

    val blocked = access == AlarmAccess.ExactAlarmsDisabled ||
        (access == AlarmAccess.NotificationsDisabled && (probeDenied || plans.any { it.nextAt != null }))
}

private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru"))
private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

internal fun AlarmPlan.scheduleLabel(now: Instant, zone: ZoneId): String {
    if (alarm.days.isNotEmpty()) return alarm.days.summary()
    val date = (nextAt ?: pausedAt)?.atZone(zone)?.toLocalDate() ?: alarm.date
    val today = now.atZone(zone).toLocalDate()
    return if (date != null && date > today.plusDays(1)) "Один раз · ${date.format(shortDate)}"
    else "Один раз"
}

// Probes and snoozes can start between wall-clock minutes.
internal fun nextRefreshMillis(now: Long, plans: List<AlarmPlan>): Long {
    val minute = 60_000L
    val wallTick = minute - now % minute
    val next = plans.mapNotNull { it.event?.at }.filter { it > now }.minOrNull() ?: return wallTick
    return minOf(wallTick, (next - now - 1) % minute + 1)
}

internal fun nextDetail(now: Instant, at: Instant, zone: ZoneId): String {
    val today = now.atZone(zone).toLocalDate()
    val next = at.atZone(zone).toLocalDate()
    val day = when (next) {
        today -> "Сегодня"
        today.plusDays(1) -> "Завтра"
        else -> next.format(dateFormat).replaceFirstChar { it.titlecase() }
    }
    val minutes = (Duration.between(now, at).toMillis() + 59_999) / 60_000
    val remaining = buildList {
        if (minutes >= 1440) add("${minutes / 1440} д")
        if (minutes / 60 % 24 > 0) add("${minutes / 60 % 24} ч")
        if (minutes % 60 > 0) add("${minutes % 60} мин")
    }.joinToString(" ")
    return "$day · через $remaining"
}

sealed interface HomeAction {
    data class CreateSeries(val preview: SeriesPreview) : HomeAction
    data object ResetSeries : HomeAction
    data class SaveGroup(val edit: GroupEdit) : HomeAction
    data class UndoSkip(val groupId: String, val batch: Long) : HomeAction
    data class UndoEdit(val saved: AlarmPlan, val previous: AlarmPlan?) : HomeAction
    data object DismissUndoProblem : HomeAction
    data class DeleteGroup(val id: String) : HomeAction
    data class Save(val alarm: Alarm) : HomeAction
    data class Toggle(val id: String, val enabled: Boolean) : HomeAction
    data class Delete(val id: String) : HomeAction
    data object StartProbe : HomeAction
    data object CancelProbe : HomeAction
    data class MoveProbe(val at: Long) : HomeAction
}

class HomeViewModel(private val engine: AlarmEngine) : ViewModel() {
    private val repository = engine.repository
    private val access = MutableStateFlow(engine.access())
    private val fullScreen = MutableStateFlow(engine.canShowFullScreen())
    private val seriesStatus = MutableStateFlow<SeriesStatus>(SeriesStatus.Idle)
    private val undoProblem = MutableStateFlow<UndoResult.Problem?>(null)
    private val probeDenied = MutableStateFlow(false)

    // Sample time together with each new schedule so it never inherits an old tick.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val schedule = combine(repository.plans, engine.timeChanges) { plans, _ -> plans }
        .transformLatest { plans ->
            while (true) {
                val now = System.currentTimeMillis()
                emit(plans to Instant.ofEpochMilli(now))
                delay(nextRefreshMillis(now, plans))
            }
        }

    private val base = combine(schedule, repository.groups, access, fullScreen, probeDenied) { (plans, now), groups, access, full, denied ->
        HomeState(plans, access, full, now, denied, groups)
    }
    val home = combine(base, seriesStatus, undoProblem) { screen, status, problem ->
        screen.copy(seriesStatus = status, undoProblem = problem)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun refresh(deniedProbe: Boolean = false) {
        fullScreen.value = engine.canShowFullScreen()
        access.value = engine.access()
        probeDenied.value = access.value == AlarmAccess.NotificationsDisabled && (deniedProbe || probeDenied.value)
        update { engine.restore() }
    }

    fun handle(action: HomeAction) = update {
        when (action) {
            is HomeAction.CreateSeries -> {
                if (seriesStatus.value == SeriesStatus.Saving) return@update access.value
                seriesStatus.value = SeriesStatus.Saving
                val result = repository.createSeries(action.preview, AlarmEngine.PROBE)
                seriesStatus.value = result?.let(SeriesStatus::Saved) ?: SeriesStatus.Stale
                result?.access ?: access.value
            }
            HomeAction.ResetSeries -> {
                seriesStatus.value = SeriesStatus.Idle
                access.value
            }
            is HomeAction.SaveGroup -> repository.saveGroup(action.edit)
            is HomeAction.UndoSkip -> handleUndo(repository.undoSkip(action.groupId, action.batch))
            is HomeAction.UndoEdit -> handleUndo(repository.undoEdit(action.saved, action.previous))
            HomeAction.DismissUndoProblem -> {
                undoProblem.value = null
                access.value
            }
            is HomeAction.DeleteGroup -> repository.deleteGroup(action.id)
            is HomeAction.Save -> repository.save(action.alarm)
            is HomeAction.Toggle -> repository.setEnabled(action.id, action.enabled)
            is HomeAction.Delete -> {
                repository.delete(action.id)
                AlarmAccess.Ready
            }
            HomeAction.StartProbe -> engine.schedule()
            HomeAction.CancelProbe -> {
                engine.cancel()
                AlarmAccess.Ready
            }
            is HomeAction.MoveProbe -> engine.moveLater(action.at)
        }
    }

    private fun handleUndo(result: UndoResult): AlarmAccess = when (result) {
        is UndoResult.Applied -> result.access
        is UndoResult.Problem -> {
            undoProblem.value = result
            access.value
        }
    }

    private fun update(operation: suspend () -> AlarmAccess) {
        viewModelScope.launch {
            val result = operation()
            access.value = if (result == AlarmAccess.Ready) engine.access() else result
        }
    }
}
