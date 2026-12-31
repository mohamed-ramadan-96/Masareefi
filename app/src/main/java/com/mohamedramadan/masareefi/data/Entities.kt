package com.mohamedramadan.masareefi.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mohamedramadan.masareefi.domain.FlowType

/** Single-row settings (id is always 1). */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    /** Fixed monthly amount (salary) in cents, repeated every month. */
    val monthlyAmountCents: Long = 0,
    /** Day the budget month starts, 1..28. */
    val monthStartDay: Int = 1
)

/** A fixed bill definition, repeated every month. Managed from settings. */
@Entity(tableName = "bill_templates")
data class BillTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val defaultAmountCents: Long,
    val sortOrder: Int = 0
)

/**
 * One budget month. The monthly amount is snapshotted when the month is
 * created so editing settings never rewrites past months.
 */
@Entity(tableName = "months")
data class MonthEntity(
    /** Period key, "yyyy-MM" of the period start. */
    @PrimaryKey val monthKey: String,
    val monthlyAmountCents: Long,
    /**
     * Starting amount for THIS month only (e.g. salary reduced by leave),
     * set from the month screen. Null = use [monthlyAmountCents]. Changing
     * the recurring amount in settings never touches this.
     */
    val overrideAmountCents: Long? = null
)

/**
 * A bill inside one specific month, snapshotted from its template.
 * What was actually paid is the sum of its [BillPaymentEntity] rows, so a
 * bill can be paid in installments (e.g. 200 now, 800 later) and the total
 * may exceed [defaultAmountCents] without changing the template.
 */
@Entity(
    tableName = "month_bills",
    indices = [Index("monthKey"), Index("templateId")]
)
data class MonthBillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val monthKey: String,
    val templateId: Long?,
    val name: String,
    val defaultAmountCents: Long,
    val sortOrder: Int = 0
)

/** One installment paid toward a [MonthBillEntity]. */
@Entity(tableName = "bill_payments", indices = [Index("monthBillId")])
data class BillPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val monthBillId: Long,
    val amountCents: Long,
    /**
     * When this payment was recorded (epoch millis), shown on the bill as
     * «اتدفعت يوم ... الساعة ...». Null for payments recorded before v3,
     * whose time was never stored.
     */
    val paidAtMillis: Long? = null
)

/** A variable expense during a month: name + amount only, by design. */
@Entity(tableName = "variable_expenses", indices = [Index("monthKey")])
data class VariableExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val monthKey: String,
    val name: String,
    val amountCents: Long
)

/** Extra income and savings movements. See [FlowType]. */
@Entity(tableName = "flows", indices = [Index("monthKey")])
data class FlowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val monthKey: String,
    val type: FlowType,
    val amountCents: Long
)
