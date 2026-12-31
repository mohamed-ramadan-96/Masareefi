package com.mohamedramadan.masareefi.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * Pure logic, no Android dependencies, so it is unit-testable on the JVM.
 * All money is stored and computed as integer cents (قروش) for exactness.
 */

/** The budget period a date belongs to, given the month start day (1..28). */
fun periodOf(date: LocalDate, startDay: Int): YearMonth {
    val day = startDay.coerceIn(1, 28)
    val ym = YearMonth.from(date)
    return if (date.dayOfMonth >= day) ym else ym.minusMonths(1)
}

fun monthKey(period: YearMonth): String = period.toString() // "2026-12"

fun parseMonthKey(key: String): YearMonth = YearMonth.parse(key)

private val ARABIC_MONTHS = listOf(
    "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
    "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
)

fun periodLabel(period: YearMonth): String =
    "${ARABIC_MONTHS[period.monthValue - 1]} ${period.year}"

/** Kinds of money movement that are neither bills nor variable expenses. */
enum class FlowType {
    /** Extra income added to the month balance. */
    EXTRA_INCOME_MONTH,

    /** Extra income sent straight to savings (does not touch the month). */
    EXTRA_INCOME_SAVINGS,

    /** Transferred from the month balance into savings. */
    TO_SAVINGS,

    /** Withdrawn from savings back into the current month balance. */
    FROM_SAVINGS_TO_MONTH,

    /** Withdrawn from savings out of the account entirely. */
    FROM_SAVINGS_OUT
}

/**
 * A bill in a month: its expected (default) amount and the total actually
 * paid so far across all installments. The paid total may exceed the
 * default (e.g. expected 100, paid 200).
 */
/** A month's starting amount: its own override when set, else the default snapshot. */
fun effectiveMonthAmountCents(monthlyAmountCents: Long, overrideAmountCents: Long?): Long =
    overrideAmountCents ?: monthlyAmountCents

data class BillState(
    val defaultAmountCents: Long,
    val paidCents: Long
)

/** What is still owed on a bill; never negative, even if overpaid. */
fun billRemainingCents(defaultAmountCents: Long, paidCents: Long): Long =
    maxOf(0L, defaultAmountCents - paidCents)

/** A bill is complete once installments cover (or exceed) its amount. */
fun isBillComplete(defaultAmountCents: Long, paidCents: Long): Boolean =
    paidCents >= defaultAmountCents

data class FlowState(
    val type: FlowType,
    val amountCents: Long
)

data class MonthSummary(
    /** What is left right now. */
    val remainingCents: Long,
    /** Sum of what is still owed on bills (default minus paid, min 0 each). */
    val unpaidBillsCents: Long,
    /** What will be left after paying the remaining bill amounts. */
    val afterBillsCents: Long,
    val paidBillsCents: Long,
    val variableExpensesCents: Long
) {
    /** Total spent in the month: bill installments + variable expenses. */
    val spentCents: Long get() = paidBillsCents + variableExpensesCents
}

fun summarizeMonth(
    monthlyAmountCents: Long,
    bills: List<BillState>,
    variableExpensesCents: List<Long>,
    flows: List<FlowState>
): MonthSummary {
    val paidBills = bills.sumOf { it.paidCents }
    val unpaidBills = bills.sumOf { billRemainingCents(it.defaultAmountCents, it.paidCents) }
    val variable = variableExpensesCents.sum()

    var remaining = monthlyAmountCents - paidBills - variable
    for (flow in flows) {
        when (flow.type) {
            FlowType.EXTRA_INCOME_MONTH,
            FlowType.FROM_SAVINGS_TO_MONTH -> remaining += flow.amountCents

            FlowType.TO_SAVINGS -> remaining -= flow.amountCents

            // These never touch the month balance.
            FlowType.EXTRA_INCOME_SAVINGS,
            FlowType.FROM_SAVINGS_OUT -> Unit
        }
    }

    return MonthSummary(
        remainingCents = remaining,
        unpaidBillsCents = unpaidBills,
        afterBillsCents = remaining - unpaidBills,
        paidBillsCents = paidBills,
        variableExpensesCents = variable
    )
}

/** Accumulated savings balance across all months. */
fun savingsBalance(flows: List<FlowState>): Long {
    var balance = 0L
    for (flow in flows) {
        when (flow.type) {
            FlowType.TO_SAVINGS,
            FlowType.EXTRA_INCOME_SAVINGS -> balance += flow.amountCents

            FlowType.FROM_SAVINGS_TO_MONTH,
            FlowType.FROM_SAVINGS_OUT -> balance -= flow.amountCents

            FlowType.EXTRA_INCOME_MONTH -> Unit
        }
    }
    return balance
}

/**
 * Parses a user-typed amount into cents. Accepts western and Arabic-Indic
 * digits, "." or "," as decimal separator, and grouping separators.
 * Returns null for empty/invalid/negative input.
 */
fun parseMoneyToCents(input: String): Long? {
    val normalized = buildString {
        for (ch in input.trim()) {
            when {
                ch in '0'..'9' -> append(ch)
                ch in '٠'..'٩' -> append('0' + (ch - '٠'))
                ch in '۰'..'۹' -> append('0' + (ch - '۰'))
                ch == '.' || ch == '٫' -> append('.')
                ch == ',' || ch == '٬' -> append(',') // decided below
                ch == ' ' || ch == ' ' -> Unit
                else -> return null
            }
        }
    }
    if (normalized.isEmpty()) return null

    // A comma is a decimal separator only when there is no dot and it is
    // followed by 1-2 digits at the end; otherwise it is grouping.
    val cleaned = when {
        normalized.contains('.') -> normalized.replace(",", "")
        normalized.contains(',') -> {
            val parts = normalized.split(',')
            if (parts.size == 2 && parts[1].length in 1..2) {
                parts[0] + "." + parts[1]
            } else {
                normalized.replace(",", "")
            }
        }
        else -> normalized
    }
    if (cleaned == "." || cleaned.isEmpty()) return null

    val value = try {
        BigDecimal(cleaned)
    } catch (e: NumberFormatException) {
        return null
    }
    if (value.signum() < 0) return null
    // toLongExact, not toLong: an absurdly long typed amount must be
    // rejected, not silently wrapped into a wrong (even negative) value.
    return try {
        value.setScale(2, RoundingMode.HALF_UP)
            .movePointRight(2)
            .longValueExact()
    } catch (e: ArithmeticException) {
        null
    }
}

/** Plain editable text for an amount, e.g. 125050 -> "1250.50", 10000 -> "100". */
fun centsToInputText(cents: Long): String {
    val negative = cents < 0
    val abs = kotlin.math.abs(cents)
    val pounds = abs / 100
    val rest = (abs % 100).toInt()
    val body = if (rest == 0) {
        pounds.toString()
    } else {
        "$pounds.${rest.toString().padStart(2, '0').trimEnd('0')}"
    }
    return if (negative) "-$body" else body
}

/**
 * Display format, e.g. 1000000 -> "10,000 جنيه", 125050 -> "1,250.5 جنيه".
 * Hand-rolled integer formatting: this runs for every amount on screen,
 * and BigDecimal + DecimalFormat per call was needless allocation.
 */
fun formatMoney(cents: Long): String {
    val negative = cents < 0
    // Long.MIN_VALUE has no positive counterpart; clamp instead of wrapping.
    val abs = if (cents == Long.MIN_VALUE) Long.MAX_VALUE
        else if (negative) -cents else cents
    val pounds = abs / 100
    val rest = (abs % 100).toInt()
    val grouped = pounds.toString().reversed().chunked(3)
        .joinToString(",").reversed()
    val fraction = when {
        rest == 0 -> ""
        rest % 10 == 0 -> ".${rest / 10}"
        else -> ".${rest.toString().padStart(2, '0')}"
    }
    return (if (negative) "-" else "") + grouped + fraction + " جنيه"
}
