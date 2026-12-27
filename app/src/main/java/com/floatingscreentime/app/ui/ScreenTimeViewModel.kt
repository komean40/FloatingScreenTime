package com.floatingscreentime.app.ui
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.floatingscreentime.app.FloatingScreenTimeApplication
import com.floatingscreentime.app.core.MonthNavigation
import com.floatingscreentime.app.data.WidgetSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenTimeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FloatingScreenTimeApplication
    private var currentMonth = YearMonth.now()
    val month = MutableStateFlow(currentMonth)
    val availableMonths = app.repository.observeAvailableMonths().onEach { allowed ->
        val now = YearMonth.now()
        if (month.value == currentMonth && now != currentMonth) month.value = now
        month.value = MonthNavigation.selection(month.value, now, allowed)
        currentMonth = now
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), listOf(currentMonth))
    val summaries = month.flatMapLatest { app.repository.observeRange(it.atDay(1), it.atEndOfMonth()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val settings = app.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WidgetSettings())
    val status = app.repository.status
    fun resetMonthToNow() { currentMonth = YearMonth.now(); month.value = currentMonth }
    fun moveMonth(direction: Int) { MonthNavigation.neighbor(month.value, availableMonths.value, direction)?.let { month.value = it } }
    fun setEnabled(value: Boolean) { viewModelScope.launch { app.settings.setEnabled(value) } }
    fun setLocked(value: Boolean) { viewModelScope.launch { app.settings.setMovementLocked(value) } }
    fun clearAll() { viewModelScope.launch { app.repository.clearAll(); resetMonthToNow() } }
}
