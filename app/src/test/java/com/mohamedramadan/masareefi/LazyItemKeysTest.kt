package com.mohamedramadan.masareefi

import com.mohamedramadan.masareefi.domain.formatMoney
import com.mohamedramadan.masareefi.domain.parseMoneyToCents
import com.mohamedramadan.masareefi.ui.billItemKey
import com.mohamedramadan.masareefi.ui.expenseItemKey
import com.mohamedramadan.masareefi.ui.flowItemKey
import com.mohamedramadan.masareefi.ui.monthItemKey
import com.mohamedramadan.masareefi.ui.templateItemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression for the 0.2.9 crash loop: bills and variable expenses share
 * the month tab's LazyColumn, and both used their raw autoincrement id as
 * the item key. On a fresh database the first bill and the first expense
 * are both id=1, Compose throws on the duplicate key, and because the
 * rows persist it crashed on every launch. Keys are namespaced by type.
 */
class LazyItemKeysTest {

    @Test
    fun `bill and expense with same id get different keys`() {
        assertTrue(billItemKey(1) != expenseItemKey(1))
    }

    @Test
    fun `keys are unique across every row type sharing a list`() {
        val keys = listOf(
            expenseItemKey(1), billItemKey(1), flowItemKey(1),
            templateItemKey(1), monthItemKey("2026-12")
        )
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `keys are stable and distinct within a type`() {
        assertEquals(expenseItemKey(7), expenseItemKey(7))
        assertTrue(expenseItemKey(7) != expenseItemKey(8))
        assertTrue(billItemKey(7) != billItemKey(8))
    }

    @Test
    fun `absurdly large typed amount is rejected not wrapped`() {
        assertNull(parseMoneyToCents("99999999999999999999999999"))
        assertNull(parseMoneyToCents("9223372036854775807"))
    }

    @Test
    fun `formatMoney survives Long MIN_VALUE`() {
        // Must not throw or produce a double negative.
        val text = formatMoney(Long.MIN_VALUE)
        assertTrue(text.startsWith("-"))
        assertTrue(!text.startsWith("--"))
    }
}
