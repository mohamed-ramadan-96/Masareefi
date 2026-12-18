package com.mohamedramadan.masareefi.data

import com.mohamedramadan.masareefi.domain.FlowType
import com.mohamedramadan.masareefi.domain.monthKey
import com.mohamedramadan.masareefi.domain.parseMonthKey
import com.mohamedramadan.masareefi.domain.periodOf
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

class Repository(private val dao: MasareefiDao) {

    fun observeSettings(): Flow<SettingsEntity?> = dao.observeSettings()
    fun observeTemplates(): Flow<List<BillTemplateEntity>> = dao.observeTemplates()
    fun observeMonth(key: String): Flow<MonthEntity?> = dao.observeMonth(key)
    fun observeMonthBills(key: String): Flow<List<MonthBillEntity>> = dao.observeMonthBills(key)
    fun observeExpenses(key: String): Flow<List<VariableExpenseEntity>> = dao.observeExpenses(key)
    fun observeFlows(key: String): Flow<List<FlowEntity>> = dao.observeFlows(key)
    fun observeAllFlows(): Flow<List<FlowEntity>> = dao.observeAllFlows()
    fun observePayments(key: String): Flow<List<BillPaymentEntity>> = dao.observePayments(key)
    fun observeAllMonths(): Flow<List<MonthEntity>> = dao.observeAllMonths()
    fun observeAllMonthBills(): Flow<List<MonthBillEntity>> = dao.observeAllMonthBills()
    fun observeAllPayments(): Flow<List<BillPaymentEntity>> = dao.observeAllPayments()
    fun observeAllExpenses(): Flow<List<VariableExpenseEntity>> = dao.observeAllExpenses()

    suspend fun settings(): SettingsEntity =
        dao.getSettings() ?: SettingsEntity().also { dao.upsertSettings(it) }

    suspend fun currentPeriod(today: LocalDate = LocalDate.now()): YearMonth =
        periodOf(today, settings().monthStartDay)

    /**
     * Makes sure the current month exists (snapshotting the monthly amount
     * and the bill templates), filling any skipped months in between so a
     * month the app was never opened in still shows its bills unpaid.
     */
    suspend fun ensureMonthsUpToCurrent(today: LocalDate = LocalDate.now()): YearMonth {
        val settings = settings()
        val current = periodOf(today, settings.monthStartDay)
        val latestKey = dao.latestMonthKey()
        var period = if (latestKey == null) {
            current
        } else {
            minOf(parseMonthKey(latestKey).plusMonths(1), current)
        }
        // If the start day was changed, the current period may be earlier
        // than the latest stored month; just make sure it exists.
        if (dao.getMonth(monthKey(current)) == null && period.isAfter(current)) {
            period = current
        }
        while (!period.isAfter(current)) {
            createMonthIfMissing(period, settings)
            period = period.plusMonths(1)
        }
        return current
    }

    private suspend fun createMonthIfMissing(period: YearMonth, settings: SettingsEntity) {
        val key = monthKey(period)
        if (dao.getMonth(key) != null) return
        dao.insertMonth(MonthEntity(key, settings.monthlyAmountCents))
        val templates = dao.getTemplates()
        if (templates.isNotEmpty()) {
            dao.insertMonthBills(
                templates.map {
                    MonthBillEntity(
                        monthKey = key,
                        templateId = it.id,
                        name = it.name,
                        defaultAmountCents = it.defaultAmountCents,
                        sortOrder = it.sortOrder
                    )
                }
            )
        }
    }

    // ---- Settings changes: current month follows, past months untouched ----

    suspend fun setMonthlyAmount(cents: Long) {
        val settings = settings()
        dao.upsertSettings(settings.copy(monthlyAmountCents = cents))
        val current = ensureMonthsUpToCurrent()
        val key = monthKey(current)
        // The current month must always end up carrying the new amount: a
        // plain UPDATE would silently change nothing if the row were missing,
        // and the amount would then never appear on the month screen.
        if (dao.getMonth(key) == null) {
            dao.insertMonth(MonthEntity(key, cents))
        } else {
            dao.updateMonthAmount(key, cents)
        }
    }

    suspend fun setMonthStartDay(day: Int) {
        val settings = settings()
        dao.upsertSettings(settings.copy(monthStartDay = day.coerceIn(1, 28)))
        ensureMonthsUpToCurrent()
    }

    suspend fun addTemplate(name: String, amountCents: Long) {
        val templates = dao.getTemplates()
        val sortOrder = (templates.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val id = dao.insertTemplate(
            BillTemplateEntity(name = name, defaultAmountCents = amountCents, sortOrder = sortOrder)
        )
        // A bill added mid-month appears in the current month right away.
        val current = ensureMonthsUpToCurrent()
        dao.insertMonthBill(
            MonthBillEntity(
                monthKey = monthKey(current),
                templateId = id,
                name = name,
                defaultAmountCents = amountCents,
                sortOrder = sortOrder
            )
        )
    }

    suspend fun editTemplate(template: BillTemplateEntity, name: String, amountCents: Long) {
        dao.updateTemplate(template.copy(name = name, defaultAmountCents = amountCents))
        val current = ensureMonthsUpToCurrent()
        // Current month follows the edit (a paid bill keeps its actual paid
        // amount); past months keep their snapshot.
        dao.updateMonthBillFromTemplate(monthKey(current), template.id, name, amountCents)
    }

    suspend fun deleteTemplate(template: BillTemplateEntity) {
        dao.deleteTemplate(template)
        val current = ensureMonthsUpToCurrent()
        dao.deletePaymentsByTemplate(monthKey(current), template.id)
        dao.deleteMonthBillByTemplate(monthKey(current), template.id)
    }

    // ---- Month actions ----

    /** Adds one installment toward a bill. May exceed what remains. */
    suspend fun addPayment(bill: MonthBillEntity, amountCents: Long) {
        dao.insertPayment(BillPaymentEntity(monthBillId = bill.id, amountCents = amountCents))
    }

    suspend fun editPayment(payment: BillPaymentEntity, amountCents: Long) {
        dao.updatePayment(payment.copy(amountCents = amountCents))
    }

    suspend fun deletePayment(payment: BillPaymentEntity) = dao.deletePayment(payment)

    suspend fun addExpense(monthKey: String, name: String, amountCents: Long) {
        dao.insertExpense(VariableExpenseEntity(monthKey = monthKey, name = name, amountCents = amountCents))
    }

    suspend fun editExpense(expense: VariableExpenseEntity, name: String, amountCents: Long) {
        dao.updateExpense(expense.copy(name = name, amountCents = amountCents))
    }

    suspend fun deleteExpense(expense: VariableExpenseEntity) = dao.deleteExpense(expense)

    suspend fun addFlow(monthKey: String, type: FlowType, amountCents: Long) {
        dao.insertFlow(FlowEntity(monthKey = monthKey, type = type, amountCents = amountCents))
    }
}
