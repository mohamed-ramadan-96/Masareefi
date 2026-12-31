package com.mohamedramadan.masareefi.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mohamedramadan.masareefi.data.BillPaymentEntity
import com.mohamedramadan.masareefi.data.BillTemplateEntity
import com.mohamedramadan.masareefi.data.FlowEntity
import com.mohamedramadan.masareefi.data.MonthBillEntity
import com.mohamedramadan.masareefi.data.MonthEntity
import com.mohamedramadan.masareefi.data.Repository
import com.mohamedramadan.masareefi.data.SettingsEntity
import com.mohamedramadan.masareefi.data.VariableExpenseEntity
import com.mohamedramadan.masareefi.domain.FlowType
import com.mohamedramadan.masareefi.domain.monthKey
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MonthData(
    val period: YearMonth? = null,
    val month: MonthEntity? = null,
    val bills: List<MonthBillEntity> = emptyList(),
    val payments: List<BillPaymentEntity> = emptyList(),
    val expenses: List<VariableExpenseEntity> = emptyList(),
    val flows: List<FlowEntity> = emptyList()
) {
    /**
     * Installments grouped by bill id, computed once per emission.
     * (A getter here re-grouped every payment on every recomposition,
     * once per bill card — a real source of scroll jank.)
     */
    val paymentsByBill: Map<Long, List<BillPaymentEntity>> =
        payments.groupBy { it.monthBillId }

    fun paidCents(bill: MonthBillEntity): Long =
        paymentsByBill[bill.id]?.sumOf { it.amountCents } ?: 0L
}

/** Everything needed to render the history tab, across all months. */
data class HistoryData(
    val months: List<MonthEntity> = emptyList(),
    val bills: List<MonthBillEntity> = emptyList(),
    val payments: List<BillPaymentEntity> = emptyList(),
    val expenses: List<VariableExpenseEntity> = emptyList(),
    val flows: List<FlowEntity> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = Repository(application)

    val settings: StateFlow<SettingsEntity?> = repo.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val templates: StateFlow<List<BillTemplateEntity>> = repo.observeTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allFlows: StateFlow<List<FlowEntity>> = repo.observeAllFlows()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val history: StateFlow<HistoryData> = combine(
        repo.observeAllMonths(),
        repo.observeAllMonthBills(),
        repo.observeAllPayments(),
        repo.observeAllExpenses(),
        repo.observeAllFlows()
    ) { months, bills, payments, expenses, flows ->
        HistoryData(months, bills, payments, expenses, flows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryData())

    private val _currentPeriod = MutableStateFlow<YearMonth?>(null)
    val currentPeriod: StateFlow<YearMonth?> = _currentPeriod

    private val _selectedPeriod = MutableStateFlow<YearMonth?>(null)
    val selectedPeriod: StateFlow<YearMonth?> = _selectedPeriod

    val monthData: StateFlow<MonthData> = _selectedPeriod
        .filterNotNull()
        .flatMapLatest { period -> observeMonth(period) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonthData())

    /** Summary of the current month, needed on the savings tab. */
    val currentMonthData: StateFlow<MonthData> = _currentPeriod
        .filterNotNull()
        .flatMapLatest { period -> observeMonth(period) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonthData())

    private fun observeMonth(period: YearMonth) = run {
        val key = monthKey(period)
        combine(
            repo.observeMonth(key),
            repo.observeMonthBills(key),
            repo.observePayments(key),
            repo.observeExpenses(key),
            repo.observeFlows(key)
        ) { month, bills, payments, expenses, flows ->
            MonthData(period, month, bills, payments, expenses, flows)
        }
    }

    init {
        refreshPeriods()
    }

    /** Re-reads the current period; also used after a backup restore. */
    fun refreshPeriods() {
        viewModelScope.launch {
            val current = repo.ensureMonthsUpToCurrent()
            _currentPeriod.value = current
            _selectedPeriod.value = current
        }
    }

    fun selectPeriod(period: YearMonth) {
        _selectedPeriod.value = period
    }

    fun setMonthlyAmount(cents: Long) = viewModelScope.launch {
        repo.setMonthlyAmount(cents)
        // The amount applies to the current month, so bring that month on
        // screen: saving it while a past month is open otherwise looks like
        // nothing happened.
        val current = repo.ensureMonthsUpToCurrent()
        _currentPeriod.value = current
        _selectedPeriod.value = current
    }

    fun setMonthAmountOverride(period: YearMonth, cents: Long?) = viewModelScope.launch {
        repo.setMonthAmountOverride(period, cents)
    }

    fun setMonthStartDay(day: Int) = viewModelScope.launch {
        repo.setMonthStartDay(day)
        val current = repo.ensureMonthsUpToCurrent()
        _currentPeriod.value = current
        _selectedPeriod.value = current
    }

    fun addTemplate(name: String, amountCents: Long) = viewModelScope.launch {
        repo.addTemplate(name, amountCents)
    }

    fun editTemplate(template: BillTemplateEntity, name: String, amountCents: Long) =
        viewModelScope.launch { repo.editTemplate(template, name, amountCents) }

    fun deleteTemplate(template: BillTemplateEntity) = viewModelScope.launch {
        repo.deleteTemplate(template)
    }

    fun addPayment(bill: MonthBillEntity, amountCents: Long) = viewModelScope.launch {
        repo.addPayment(bill, amountCents)
    }

    fun editPayment(payment: BillPaymentEntity, amountCents: Long) = viewModelScope.launch {
        repo.editPayment(payment, amountCents)
    }

    fun deletePayment(payment: BillPaymentEntity) = viewModelScope.launch {
        repo.deletePayment(payment)
    }

    fun addExpense(period: YearMonth, name: String, amountCents: Long) = viewModelScope.launch {
        repo.addExpense(monthKey(period), name, amountCents)
    }

    fun editExpense(expense: VariableExpenseEntity, name: String, amountCents: Long) =
        viewModelScope.launch { repo.editExpense(expense, name, amountCents) }

    fun deleteExpense(expense: VariableExpenseEntity) = viewModelScope.launch {
        repo.deleteExpense(expense)
    }

    fun addFlow(period: YearMonth, type: FlowType, amountCents: Long) = viewModelScope.launch {
        repo.addFlow(monthKey(period), type, amountCents)
    }
}
