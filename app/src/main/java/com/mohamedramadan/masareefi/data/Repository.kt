package com.mohamedramadan.masareefi.data

import android.content.Context
import com.mohamedramadan.masareefi.domain.FlowType
import com.mohamedramadan.masareefi.domain.monthKey
import com.mohamedramadan.masareefi.domain.parseMonthKey
import com.mohamedramadan.masareefi.domain.periodOf
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest

/**
 * Rebinds [block] to each new non-null instance, emitting nothing while
 * the instance is null (a restore swap in progress), so collectors keep
 * their last value and then receive the new instance's data in place.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <I, T> Flow<I?>.rebindLatest(block: (I) -> Flow<T>): Flow<T> =
    flatMapLatest { instance ->
        if (instance == null) emptyFlow() else block(instance)
    }

/**
 * Never holds a DAO: every read/write resolves the current Room instance
 * (waiting out a restore swap), and every observed flow rebinds when a
 * restore swaps the database. Holding the DAO across a restore was the
 * freeze bug — the old instance is closed, so writes failed silently.
 */
class Repository(context: Context) {

    private val appContext = context.applicationContext

    private suspend fun dao(): MasareefiDao =
        AppDatabase.awaitInstance(appContext).dao()

    private fun <T> observe(block: (MasareefiDao) -> Flow<T>): Flow<T> =
        AppDatabase.instanceFlow.rebindLatest { block(it.dao()) }

    fun observeSettings(): Flow<SettingsEntity?> = observe { it.observeSettings() }
    fun observeTemplates(): Flow<List<BillTemplateEntity>> = observe { it.observeTemplates() }
    fun observeMonth(key: String): Flow<MonthEntity?> = observe { it.observeMonth(key) }
    fun observeMonthBills(key: String): Flow<List<MonthBillEntity>> =
        observe { it.observeMonthBills(key) }
    fun observeExpenses(key: String): Flow<List<VariableExpenseEntity>> =
        observe { it.observeExpenses(key) }
    fun observeFlows(key: String): Flow<List<FlowEntity>> = observe { it.observeFlows(key) }
    fun observeAllFlows(): Flow<List<FlowEntity>> = observe { it.observeAllFlows() }
    fun observePayments(key: String): Flow<List<BillPaymentEntity>> =
        observe { it.observePayments(key) }
    fun observeAllMonths(): Flow<List<MonthEntity>> = observe { it.observeAllMonths() }
    fun observeAllMonthBills(): Flow<List<MonthBillEntity>> =
        observe { it.observeAllMonthBills() }
    fun observeAllPayments(): Flow<List<BillPaymentEntity>> =
        observe { it.observeAllPayments() }
    fun observeAllExpenses(): Flow<List<VariableExpenseEntity>> =
        observe { it.observeAllExpenses() }

    suspend fun settings(): SettingsEntity =
        dao().getSettings() ?: SettingsEntity().also { dao().upsertSettings(it) }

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
        val latestKey = dao().latestMonthKey()
        var period = if (latestKey == null) {
            current
        } else {
            minOf(parseMonthKey(latestKey).plusMonths(1), current)
        }
        // If the start day was changed, the current period may be earlier
        // than the latest stored month; just make sure it exists.
        if (dao().getMonth(monthKey(current)) == null && period.isAfter(current)) {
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
        if (dao().getMonth(key) != null) return
        dao().insertMonth(MonthEntity(key, settings.monthlyAmountCents))
        val templates = dao().getTemplates()
        if (templates.isNotEmpty()) {
            dao().insertMonthBills(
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
        dao().upsertSettings(settings.copy(monthlyAmountCents = cents))
        val current = ensureMonthsUpToCurrent()
        val key = monthKey(current)
        // The current month must always end up carrying the new amount: a
        // plain UPDATE would silently change nothing if the row were missing,
        // and the amount would then never appear on the month screen.
        if (dao().getMonth(key) == null) {
            dao().insertMonth(MonthEntity(key, cents))
        } else {
            dao().updateMonthAmount(key, cents)
        }
    }

    /**
     * Sets (or with null, clears) the starting amount for one specific
     * month only. The recurring amount and other months are untouched.
     */
    suspend fun setMonthAmountOverride(period: YearMonth, cents: Long?) {
        createMonthIfMissing(period, settings())
        dao().updateMonthOverride(monthKey(period), cents)
    }

    suspend fun setMonthStartDay(day: Int) {
        val settings = settings()
        dao().upsertSettings(settings.copy(monthStartDay = day.coerceIn(1, 28)))
        ensureMonthsUpToCurrent()
    }

    suspend fun addTemplate(name: String, amountCents: Long) {
        val templates = dao().getTemplates()
        val sortOrder = (templates.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val id = dao().insertTemplate(
            BillTemplateEntity(name = name, defaultAmountCents = amountCents, sortOrder = sortOrder)
        )
        // A bill added mid-month appears in the current month right away.
        val current = ensureMonthsUpToCurrent()
        dao().insertMonthBill(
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
        dao().updateTemplate(template.copy(name = name, defaultAmountCents = amountCents))
        val current = ensureMonthsUpToCurrent()
        // Current month follows the edit (a paid bill keeps its actual paid
        // amount); past months keep their snapshot.
        dao().updateMonthBillFromTemplate(monthKey(current), template.id, name, amountCents)
    }

    suspend fun deleteTemplate(template: BillTemplateEntity) {
        dao().deleteTemplate(template)
        val current = ensureMonthsUpToCurrent()
        dao().deletePaymentsByTemplate(monthKey(current), template.id)
        dao().deleteMonthBillByTemplate(monthKey(current), template.id)
    }

    // ---- Month actions ----

    /**
     * Adds one installment toward a bill, stamped with the current time so
     * the bill can show when it was paid. May exceed what remains.
     * Deleting the payment (unchecking) removes the stamp with it;
     * re-adding stamps the new time.
     */
    suspend fun addPayment(bill: MonthBillEntity, amountCents: Long) {
        dao().insertPayment(
            BillPaymentEntity(
                monthBillId = bill.id,
                amountCents = amountCents,
                paidAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun editPayment(payment: BillPaymentEntity, amountCents: Long) {
        dao().updatePayment(payment.copy(amountCents = amountCents))
    }

    suspend fun deletePayment(payment: BillPaymentEntity) = dao().deletePayment(payment)

    suspend fun addExpense(monthKey: String, name: String, amountCents: Long) {
        dao().insertExpense(VariableExpenseEntity(monthKey = monthKey, name = name, amountCents = amountCents))
    }

    suspend fun editExpense(expense: VariableExpenseEntity, name: String, amountCents: Long) {
        dao().updateExpense(expense.copy(name = name, amountCents = amountCents))
    }

    suspend fun deleteExpense(expense: VariableExpenseEntity) = dao().deleteExpense(expense)

    suspend fun addFlow(monthKey: String, type: FlowType, amountCents: Long) {
        dao().insertFlow(FlowEntity(monthKey = monthKey, type = type, amountCents = amountCents))
    }
}
