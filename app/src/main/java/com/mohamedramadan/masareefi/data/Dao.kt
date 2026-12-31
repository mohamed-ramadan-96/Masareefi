package com.mohamedramadan.masareefi.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MasareefiDao {

    // ---- Settings ----
    @Query("SELECT * FROM settings WHERE id = 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun getSettings(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: SettingsEntity)

    // ---- Bill templates ----
    @Query("SELECT * FROM bill_templates ORDER BY sortOrder, id")
    fun observeTemplates(): Flow<List<BillTemplateEntity>>

    @Query("SELECT * FROM bill_templates ORDER BY sortOrder, id")
    suspend fun getTemplates(): List<BillTemplateEntity>

    @Insert
    suspend fun insertTemplate(template: BillTemplateEntity): Long

    @Update
    suspend fun updateTemplate(template: BillTemplateEntity)

    @Delete
    suspend fun deleteTemplate(template: BillTemplateEntity)

    // ---- Months ----
    @Query("SELECT * FROM months WHERE monthKey = :key")
    fun observeMonth(key: String): Flow<MonthEntity?>

    @Query("SELECT * FROM months WHERE monthKey = :key")
    suspend fun getMonth(key: String): MonthEntity?

    @Query("SELECT * FROM months ORDER BY monthKey DESC")
    fun observeAllMonths(): Flow<List<MonthEntity>>

    @Query("SELECT MAX(monthKey) FROM months")
    suspend fun latestMonthKey(): String?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMonth(month: MonthEntity)

    @Query("UPDATE months SET monthlyAmountCents = :amount WHERE monthKey = :key")
    suspend fun updateMonthAmount(key: String, amount: Long)

    @Query("UPDATE months SET overrideAmountCents = :amount WHERE monthKey = :key")
    suspend fun updateMonthOverride(key: String, amount: Long?)

    // ---- Month bills ----
    @Query("SELECT * FROM month_bills WHERE monthKey = :key ORDER BY sortOrder, id")
    fun observeMonthBills(key: String): Flow<List<MonthBillEntity>>

    @Insert
    suspend fun insertMonthBill(bill: MonthBillEntity): Long

    @Insert
    suspend fun insertMonthBills(bills: List<MonthBillEntity>)

    @Update
    suspend fun updateMonthBill(bill: MonthBillEntity)

    @Query(
        "UPDATE month_bills SET name = :name, defaultAmountCents = :amount " +
            "WHERE monthKey = :key AND templateId = :templateId"
    )
    suspend fun updateMonthBillFromTemplate(
        key: String,
        templateId: Long,
        name: String,
        amount: Long
    )

    @Query("DELETE FROM month_bills WHERE monthKey = :key AND templateId = :templateId")
    suspend fun deleteMonthBillByTemplate(key: String, templateId: Long)

    @Query("SELECT * FROM month_bills ORDER BY monthKey DESC, sortOrder, id")
    fun observeAllMonthBills(): Flow<List<MonthBillEntity>>

    // ---- Bill payments (installments) ----
    @Query(
        "SELECT bill_payments.* FROM bill_payments " +
            "INNER JOIN month_bills ON month_bills.id = bill_payments.monthBillId " +
            "WHERE month_bills.monthKey = :key ORDER BY bill_payments.id"
    )
    fun observePayments(key: String): Flow<List<BillPaymentEntity>>

    @Query("SELECT * FROM bill_payments ORDER BY id")
    fun observeAllPayments(): Flow<List<BillPaymentEntity>>

    @Insert
    suspend fun insertPayment(payment: BillPaymentEntity): Long

    @Update
    suspend fun updatePayment(payment: BillPaymentEntity)

    @Delete
    suspend fun deletePayment(payment: BillPaymentEntity)

    @Query(
        "DELETE FROM bill_payments WHERE monthBillId IN " +
            "(SELECT id FROM month_bills WHERE monthKey = :key AND templateId = :templateId)"
    )
    suspend fun deletePaymentsByTemplate(key: String, templateId: Long)

    // ---- Variable expenses ----
    @Query("SELECT * FROM variable_expenses WHERE monthKey = :key ORDER BY id DESC")
    fun observeExpenses(key: String): Flow<List<VariableExpenseEntity>>

    @Query("SELECT * FROM variable_expenses ORDER BY id")
    fun observeAllExpenses(): Flow<List<VariableExpenseEntity>>

    @Insert
    suspend fun insertExpense(expense: VariableExpenseEntity): Long

    @Update
    suspend fun updateExpense(expense: VariableExpenseEntity)

    @Delete
    suspend fun deleteExpense(expense: VariableExpenseEntity)

    // ---- Flows (extra income / savings) ----
    @Query("SELECT * FROM flows WHERE monthKey = :key ORDER BY id")
    fun observeFlows(key: String): Flow<List<FlowEntity>>

    @Query("SELECT * FROM flows ORDER BY id")
    fun observeAllFlows(): Flow<List<FlowEntity>>

    @Insert
    suspend fun insertFlow(flow: FlowEntity): Long
}
