package com.mohamedramadan.masareefi

import com.mohamedramadan.masareefi.domain.BillState
import com.mohamedramadan.masareefi.domain.FlowState
import com.mohamedramadan.masareefi.domain.FlowType
import com.mohamedramadan.masareefi.domain.billRemainingCents
import com.mohamedramadan.masareefi.domain.centsToInputText
import com.mohamedramadan.masareefi.domain.effectiveMonthAmountCents
import com.mohamedramadan.masareefi.domain.isBillComplete
import com.mohamedramadan.masareefi.domain.formatMoney
import com.mohamedramadan.masareefi.domain.parseMoneyToCents
import com.mohamedramadan.masareefi.domain.periodOf
import com.mohamedramadan.masareefi.domain.savingsBalance
import com.mohamedramadan.masareefi.domain.summarizeMonth
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogicTest {

    // ---- Month period ----

    @Test
    fun `start day 1 means calendar month`() {
        assertEquals(YearMonth.of(2026, 12), periodOf(LocalDate.of(2026, 12, 1), 1))
        assertEquals(YearMonth.of(2026, 12), periodOf(LocalDate.of(2026, 12, 31), 1))
    }

    @Test
    fun `before start day belongs to previous period`() {
        // Start day 25: Dec 24 is still the November period, Dec 25 starts December's.
        assertEquals(YearMonth.of(2026, 11), periodOf(LocalDate.of(2026, 12, 24), 25))
        assertEquals(YearMonth.of(2026, 12), periodOf(LocalDate.of(2026, 12, 25), 25))
    }

    @Test
    fun `period crosses year boundary`() {
        assertEquals(YearMonth.of(2025, 12), periodOf(LocalDate.of(2026, 1, 10), 15))
        assertEquals(YearMonth.of(2026, 1), periodOf(LocalDate.of(2026, 1, 15), 15))
    }

    @Test
    fun `start day is clamped to 28`() {
        assertEquals(YearMonth.of(2026, 2), periodOf(LocalDate.of(2026, 2, 28), 31))
    }

    // ---- Per-month amount override ----

    @Test
    fun `override wins over the default monthly amount`() {
        // Salary 10,000, this month only 8,000 (leave).
        assertEquals(800_000L, effectiveMonthAmountCents(1_000_000, 800_000))
    }

    @Test
    fun `no override uses the default monthly amount`() {
        assertEquals(1_000_000L, effectiveMonthAmountCents(1_000_000, null))
    }

    @Test
    fun `changing the default does not overwrite an override`() {
        // Default raised to 12,000 later; the overridden month stays 8,000,
        // a normal month follows the new default.
        assertEquals(800_000L, effectiveMonthAmountCents(1_200_000, 800_000))
        assertEquals(1_200_000L, effectiveMonthAmountCents(1_200_000, null))
    }

    @Test
    fun `override feeds the summary remaining`() {
        val summary = summarizeMonth(
            monthlyAmountCents = effectiveMonthAmountCents(1_000_000, 800_000),
            bills = emptyList(),
            variableExpensesCents = listOf(100_000),
            flows = emptyList()
        )
        assertEquals(700_000L, summary.remainingCents)
    }

    // ---- Month summary ----

    @Test
    fun `summary with paid and unpaid bills`() {
        // Salary 10,000. Bills: 100 paid as 200, 50 unpaid. Variable: 300.
        val summary = summarizeMonth(
            monthlyAmountCents = 1_000_000,
            bills = listOf(
                BillState(defaultAmountCents = 10_000, paidCents = 20_000),
                BillState(defaultAmountCents = 5_000, paidCents = 0)
            ),
            variableExpensesCents = listOf(30_000),
            flows = emptyList()
        )
        assertEquals(950_000, summary.remainingCents) // 10000 - 200 - 300
        assertEquals(5_000, summary.unpaidBillsCents)
        assertEquals(945_000, summary.afterBillsCents)
        assertEquals(50_000, summary.spentCents) // 200 bills + 300 variable
    }

    @Test
    fun `monthly amount is the remaining before any spending`() {
        // Regression: a month that carries the monthly amount must show it as
        // the remaining balance, with nothing spent yet.
        val summary = summarizeMonth(
            monthlyAmountCents = 1_000_000,
            bills = emptyList(),
            variableExpensesCents = emptyList(),
            flows = emptyList()
        )
        assertEquals(1_000_000, summary.remainingCents)
        assertEquals(1_000_000, summary.afterBillsCents)
        assertEquals(0, summary.spentCents)
        assertEquals(0, summary.unpaidBillsCents)
    }

    @Test
    fun `bill paid in installments`() {
        // Bill of 1,000: paid 200 now, 800 still owed.
        assertEquals(80_000, billRemainingCents(100_000, 20_000))
        assertEquals(false, isBillComplete(100_000, 20_000))
        // Another 200, then 600: complete.
        assertEquals(60_000, billRemainingCents(100_000, 40_000))
        assertEquals(0, billRemainingCents(100_000, 100_000))
        assertEquals(true, isBillComplete(100_000, 100_000))
    }

    @Test
    fun `overpaying a bill completes it and remaining never goes negative`() {
        assertEquals(0, billRemainingCents(10_000, 20_000))
        assertEquals(true, isBillComplete(10_000, 20_000))
        val summary = summarizeMonth(
            monthlyAmountCents = 100_000,
            bills = listOf(BillState(defaultAmountCents = 10_000, paidCents = 20_000)),
            variableExpensesCents = emptyList(),
            flows = emptyList()
        )
        assertEquals(80_000, summary.remainingCents)
        assertEquals(0, summary.unpaidBillsCents)
        assertEquals(80_000, summary.afterBillsCents)
    }

    @Test
    fun `partially paid bill counts only the rest as unpaid`() {
        // Salary 10,000. Bill 1,000 paid 200 so far; bill 500 untouched.
        val summary = summarizeMonth(
            monthlyAmountCents = 1_000_000,
            bills = listOf(
                BillState(defaultAmountCents = 100_000, paidCents = 20_000),
                BillState(defaultAmountCents = 50_000, paidCents = 0)
            ),
            variableExpensesCents = emptyList(),
            flows = emptyList()
        )
        assertEquals(980_000, summary.remainingCents) // 10000 - 200
        assertEquals(130_000, summary.unpaidBillsCents) // 800 + 500
        assertEquals(850_000, summary.afterBillsCents)
    }

    @Test
    fun `flows affect remaining as specified`() {
        val summary = summarizeMonth(
            monthlyAmountCents = 1_000_000,
            bills = emptyList(),
            variableExpensesCents = emptyList(),
            flows = listOf(
                FlowState(FlowType.EXTRA_INCOME_MONTH, 50_000),       // +500
                FlowState(FlowType.EXTRA_INCOME_SAVINGS, 70_000),     // ignored here
                FlowState(FlowType.TO_SAVINGS, 100_000),              // -1000
                FlowState(FlowType.FROM_SAVINGS_TO_MONTH, 20_000),    // +200
                FlowState(FlowType.FROM_SAVINGS_OUT, 30_000)          // ignored here
            )
        )
        assertEquals(970_000, summary.remainingCents)
    }

    @Test
    fun `zero amount bill is complete with nothing owed`() {
        assertEquals(true, isBillComplete(0, 0))
        assertEquals(0, billRemainingCents(0, 0))
    }

    // ---- Savings ----

    @Test
    fun `savings balance accumulates and withdrawals subtract`() {
        val balance = savingsBalance(
            listOf(
                FlowState(FlowType.TO_SAVINGS, 100_000),
                FlowState(FlowType.EXTRA_INCOME_SAVINGS, 50_000),
                FlowState(FlowType.FROM_SAVINGS_TO_MONTH, 20_000),
                FlowState(FlowType.FROM_SAVINGS_OUT, 30_000),
                FlowState(FlowType.EXTRA_INCOME_MONTH, 999_999) // ignored
            )
        )
        assertEquals(100_000, balance)
    }

    // ---- Money parsing / formatting ----

    @Test
    fun `parse plain and fractional amounts`() {
        assertEquals(1_000_000L, parseMoneyToCents("10000"))
        assertEquals(125_050L, parseMoneyToCents("1250.50"))
        assertEquals(125_050L, parseMoneyToCents("1250,50"))
        assertEquals(1_000_000L, parseMoneyToCents("10,000"))
        assertEquals(50L, parseMoneyToCents("0.5"))
    }

    @Test
    fun `parse arabic digits`() {
        assertEquals(1_000_000L, parseMoneyToCents("١٠٠٠٠"))
        assertEquals(12_550L, parseMoneyToCents("١٢٥٫٥"))
    }

    @Test
    fun `parse rejects invalid input`() {
        assertNull(parseMoneyToCents(""))
        assertNull(parseMoneyToCents("abc"))
        assertNull(parseMoneyToCents("-100"))
        assertNull(parseMoneyToCents("."))
    }

    @Test
    fun `parse rounds to nearest qirsh`() {
        assertEquals(101L, parseMoneyToCents("1.005"))
        assertEquals(100L, parseMoneyToCents("1.004"))
    }

    @Test
    fun `format money`() {
        assertEquals("10,000 جنيه", formatMoney(1_000_000))
        assertEquals("1,250.5 جنيه", formatMoney(125_050))
        assertEquals("0 جنيه", formatMoney(0))
        assertEquals("-500 جنيه", formatMoney(-50_000))
    }

    @Test
    fun `cents to input text round trips`() {
        assertEquals("100", centsToInputText(10_000))
        assertEquals("1250.5", centsToInputText(125_050))
        assertEquals("0.05", centsToInputText(5))
        assertEquals(125_050L, parseMoneyToCents(centsToInputText(125_050)))
    }
}
