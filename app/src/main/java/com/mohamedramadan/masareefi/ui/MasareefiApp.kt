package com.mohamedramadan.masareefi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mohamedramadan.masareefi.data.BillPaymentEntity
import com.mohamedramadan.masareefi.data.BillTemplateEntity
import com.mohamedramadan.masareefi.data.FlowEntity
import com.mohamedramadan.masareefi.data.MonthBillEntity
import com.mohamedramadan.masareefi.data.VariableExpenseEntity
import com.mohamedramadan.masareefi.domain.BillState
import com.mohamedramadan.masareefi.domain.FlowState
import com.mohamedramadan.masareefi.domain.FlowType
import com.mohamedramadan.masareefi.domain.MonthSummary
import com.mohamedramadan.masareefi.domain.billRemainingCents
import com.mohamedramadan.masareefi.domain.centsToInputText
import com.mohamedramadan.masareefi.domain.effectiveMonthAmountCents
import com.mohamedramadan.masareefi.domain.formatDateArabic
import com.mohamedramadan.masareefi.domain.formatMoney
import com.mohamedramadan.masareefi.domain.formatTime12h
import com.mohamedramadan.masareefi.domain.isBillComplete
import com.mohamedramadan.masareefi.domain.parseMoneyToCents
import com.mohamedramadan.masareefi.domain.parseMonthKey
import com.mohamedramadan.masareefi.domain.periodLabel
import com.mohamedramadan.masareefi.domain.savingsBalance
import com.mohamedramadan.masareefi.domain.summarizeMonth
import java.time.YearMonth

private enum class Tab(val label: String) {
    MONTH("الشهر"),
    HISTORY("السجل"),
    SAVINGS("التحويشة"),
    SETTINGS("الإعدادات")
}

/** True while amounts are hidden behind the eye toggle. Starts hidden. */
val LocalAmountsHidden = compositionLocalOf { true }

/**
 * LazyColumn item keys, namespaced by row type. Bills and expenses share
 * the month tab's LazyColumn but live in different tables, so their
 * autoincrement ids collide (first bill id=1, first expense id=1) and
 * Compose crashes on the duplicate key — on every launch, since the rows
 * persist. The prefix keeps every key in a list unique.
 */
internal fun expenseItemKey(id: Long): String = "expense-$id"
internal fun billItemKey(id: Long): String = "bill-$id"
internal fun monthItemKey(monthKey: String): String = "month-$monthKey"
internal fun flowItemKey(id: Long): String = "flow-$id"
internal fun templateItemKey(id: Long): String = "template-$id"

/**
 * Every displayed amount goes through here: masked while the eye is
 * closed, so no list/summary/dialog leaks a number. Typing fields keep
 * their raw text (that is the user's own action).
 */
@Composable
fun moneyText(cents: Long): String =
    if (LocalAmountsHidden.current) "•••• جنيه" else formatMoney(cents)

/** Eye toggle for hiding/showing every amount. 48dp tap target. */
@Composable
private fun AmountsEyeButton(amountsHidden: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, modifier = Modifier.size(48.dp)) {
        Icon(
            if (amountsHidden) Icons.Filled.VisibilityOff
            else Icons.Filled.Visibility,
            contentDescription = if (amountsHidden) {
                "إظهار المبالغ"
            } else {
                "إخفاء المبالغ"
            }
        )
    }
}

@Composable
fun MasareefiApp(viewModel: MainViewModel) {
    var tab by remember { mutableStateOf(Tab.MONTH) }
    // Amounts start hidden on every app open; the eye reveals them.
    var amountsHidden by remember { mutableStateOf(true) }

    // Returning from recents after a month rollover: jump to the new month
    // (unless browsing an old one) and hide amounts again.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPeriodOnResume { amountsHidden = true }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    CompositionLocalProvider(LocalAmountsHidden provides amountsHidden) {
    Scaffold(
        topBar = {
            // Edge-to-edge: keep the header below the status bar.
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "مصاريفي",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                // On the month tab the eye lives beside the remaining
                // amount in the summary card; other tabs keep it here.
                if (tab != Tab.MONTH) {
                    AmountsEyeButton(amountsHidden) {
                        amountsHidden = !amountsHidden
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == Tab.MONTH,
                    onClick = { tab = Tab.MONTH },
                    icon = { Icon(Icons.Filled.CalendarMonth, contentDescription = null) },
                    label = { Text(Tab.MONTH.label) }
                )
                NavigationBarItem(
                    selected = tab == Tab.HISTORY,
                    onClick = { tab = Tab.HISTORY },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    label = { Text(Tab.HISTORY.label) }
                )
                NavigationBarItem(
                    selected = tab == Tab.SAVINGS,
                    onClick = { tab = Tab.SAVINGS },
                    icon = { Icon(Icons.Filled.Savings, contentDescription = null) },
                    label = { Text(Tab.SAVINGS.label) }
                )
                NavigationBarItem(
                    selected = tab == Tab.SETTINGS,
                    onClick = { tab = Tab.SETTINGS },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text(Tab.SETTINGS.label) }
                )
            }
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (tab) {
                Tab.MONTH -> MonthTab(
                    viewModel,
                    goToSettings = { tab = Tab.SETTINGS },
                    amountsHidden = amountsHidden,
                    onToggleAmounts = { amountsHidden = !amountsHidden }
                )
                Tab.HISTORY -> HistoryTab(viewModel, openMonth = { period ->
                    viewModel.selectPeriod(period)
                    tab = Tab.MONTH
                })
                Tab.SAVINGS -> SavingsTab(viewModel)
                Tab.SETTINGS -> SettingsTab(viewModel)
            }
            LaunchUpdateCheck()
        }
    }
    }
}

private fun MonthData.summary(): MonthSummary = summarizeMonth(
    monthlyAmountCents = month?.let {
        effectiveMonthAmountCents(it.monthlyAmountCents, it.overrideAmountCents)
    } ?: 0,
    bills = bills.map { BillState(it.defaultAmountCents, paidCents(it)) },
    variableExpensesCents = expenses.map { it.amountCents },
    flows = flows.map { FlowState(it.type, it.amountCents) }
)

// ---------------------------------------------------------------- Month tab

/** Flat cards: shadows on every list card cost frames while scrolling. */
@Composable
private fun flatCardElevation(): CardElevation =
    CardDefaults.cardElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)


@Composable
private fun MonthTab(
    viewModel: MainViewModel,
    goToSettings: () -> Unit,
    amountsHidden: Boolean,
    onToggleAmounts: () -> Unit
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()
    val currentPeriod by viewModel.currentPeriod.collectAsStateWithLifecycle()
    val selectedPeriod by viewModel.selectedPeriod.collectAsStateWithLifecycle()
    val data by viewModel.monthData.collectAsStateWithLifecycle()

    val period = selectedPeriod
    if (period == null || currentPeriod == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("بيحمّل…")
        }
        return
    }
    val isCurrentMonth = period == currentPeriod
    val summary = remember(data) { data.summary() }

    var billForPayment by remember { mutableStateOf<MonthBillEntity?>(null) }
    var billForPaymentsList by remember { mutableStateOf<MonthBillEntity?>(null) }
    var showAddExpense by remember { mutableStateOf(false) }
    var expenseToEdit by remember { mutableStateOf<VariableExpenseEntity?>(null) }
    var showAddIncome by remember { mutableStateOf(false) }
    var showEditMonthAmount by remember { mutableStateOf(false) }

    val isEmptySetup = (settings?.monthlyAmountCents ?: 0) == 0L &&
        templates.isEmpty() && data.bills.isEmpty() && data.expenses.isEmpty()

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Month navigation
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { viewModel.selectPeriod(period.minusMonths(1)) }) {
                    Text("الشهر اللي فات")
                }
                Text(
                    periodLabel(period),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { viewModel.selectPeriod(period.plusMonths(1)) },
                    enabled = !isCurrentMonth
                ) {
                    Text("الشهر الجاي")
                }
            }
            if (!isCurrentMonth) {
                Text(
                    "ده شهر فات، تقدر تعدل فيه لو حاجة اتسجلت غلط.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (isEmptySetup && isCurrentMonth) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            Icons.Filled.AccountBalanceWallet,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            "أهلًا بيك في مصاريفي",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text("حط المبلغ الشهري وفواتيرك الثابتة من الإعدادات، وكل شهر هيتجهز لوحده.")
                        Button(onClick = goToSettings) { Text("روح للإعدادات") }
                    }
                }
            }
        }

        // Summary
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer
                )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("المتبقي الحالي", style = MaterialTheme.typography.labelLarge)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            moneyText(summary.remainingCents),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (summary.remainingCents < 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                        AmountsEyeButton(amountsHidden, onToggleAmounts)
                    }
                    SummaryRow(
                        if (data.month?.overrideAmountCents != null) {
                            "مبلغ الشهر ده"
                        } else {
                            "المبلغ الشهري"
                        },
                        data.month?.let {
                            effectiveMonthAmountCents(
                                it.monthlyAmountCents, it.overrideAmountCents
                            )
                        } ?: 0,
                        onClick = { showEditMonthAmount = true }
                    )
                    data.month?.takeIf { it.overrideAmountCents != null }?.let { month ->
                        Text(
                            "معدّل للشهر ده بس — الافتراضي " +
                                moneyText(month.monthlyAmountCents),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    HorizontalDivider()
                    SummaryRow("لسه فواتير ما اتدفعتش", summary.unpaidBillsCents)
                    SummaryRow("هيتبقى بعد دفعها", summary.afterBillsCents, bold = true)
                }
            }
        }

        // Variable expenses
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SectionTitle("مصاريف متغيرة")
                TextButton(onClick = { showAddExpense = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("ضيف مصروف")
                }
            }
        }
        // Transfers to savings (and back / extra income) stay visible here
        // so the month page explains where the money went.
        val monthFlows = data.flows.filter {
            it.type == FlowType.TO_SAVINGS ||
                it.type == FlowType.FROM_SAVINGS_TO_MONTH ||
                it.type == FlowType.EXTRA_INCOME_MONTH
        }
        if (data.expenses.isEmpty() && monthFlows.isEmpty()) {
            item { EmptyHint("لسه مفيش مصاريف متغيرة الشهر ده.") }
        }
        items(data.expenses, key = { expenseItemKey(it.id) }, contentType = { "expense" }) { expense ->
            Card(elevation = flatCardElevation()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(expense.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(moneyText(expense.amountCents), fontWeight = FontWeight.Bold)
                    IconButton(onClick = { expenseToEdit = expense }) {
                        Icon(Icons.Filled.Edit, contentDescription = "تعديل")
                    }
                    IconButton(onClick = { viewModel.deleteExpense(expense) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف")
                    }
                }
            }
        }

        items(monthFlows, key = { flowItemKey(it.id) }, contentType = { "flow" }) { flow ->
            Card(elevation = flatCardElevation()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.Savings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.size(10.dp))
                    Text(
                        when (flow.type) {
                            FlowType.TO_SAVINGS -> "راح للتحويشة"
                            FlowType.FROM_SAVINGS_TO_MONTH -> "رجع من التحويشة"
                            else -> "دخل إضافي"
                        },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    val incoming = flow.type != FlowType.TO_SAVINGS
                    Text(
                        (if (incoming) "+ " else "− ") + moneyText(flow.amountCents),
                        fontWeight = FontWeight.Bold,
                        color = if (incoming) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Fixed bills (payable in installments)
        item { SectionTitle("الفواتير الثابتة") }
        if (data.bills.isEmpty()) {
            item { EmptyHint("مفيش فواتير ثابتة. ضيفها من الإعدادات.") }
        }
        items(data.bills, key = { billItemKey(it.id) }, contentType = { "bill" }) { bill ->
            BillCard(
                bill = bill,
                paidCents = data.paidCents(bill),
                payments = data.paymentsByBill[bill.id] ?: emptyList(),
                onAddPayment = { billForPayment = bill },
                onShowPayments = { billForPaymentsList = bill }
            )
        }

        if (isCurrentMonth) {
            item {
                OutlinedButton(
                    onClick = { showAddIncome = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("دخل إضافي")
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    billForPayment?.let { bill ->
        val paid = data.paidCents(bill)
        PaymentDialog(
            bill = bill,
            paidCents = paid,
            onDismiss = { billForPayment = null },
            onConfirm = { cents ->
                viewModel.addPayment(bill, cents)
                billForPayment = null
                context.confirmSaved()
            }
        )
    }
    billForPaymentsList?.let { bill ->
        // Re-read the bill from current data so the list stays fresh.
        val fresh = data.bills.firstOrNull { it.id == bill.id } ?: bill
        PaymentsListDialog(
            bill = fresh,
            payments = data.paymentsByBill[fresh.id] ?: emptyList(),
            onDismiss = { billForPaymentsList = null },
            onAddPayment = {
                billForPaymentsList = null
                billForPayment = fresh
            },
            onEditPayment = { payment, cents ->
                viewModel.editPayment(payment, cents)
                context.confirmSaved()
            },
            onDeletePayment = { payment -> viewModel.deletePayment(payment) }
        )
    }
    if (showAddExpense) {
        NameAmountDialog(
            title = "مصروف متغير",
            confirmLabel = "ضيف",
            onDismiss = { showAddExpense = false },
            onConfirm = { name, cents ->
                viewModel.addExpense(period, name, cents)
                showAddExpense = false
                context.confirmSaved()
            }
        )
    }
    expenseToEdit?.let { expense ->
        NameAmountDialog(
            title = "تعديل مصروف",
            confirmLabel = "احفظ",
            initialName = expense.name,
            initialCents = expense.amountCents,
            onDismiss = { expenseToEdit = null },
            onConfirm = { name, cents ->
                viewModel.editExpense(expense, name, cents)
                expenseToEdit = null
                context.confirmSaved()
            }
        )
    }
    if (showEditMonthAmount) {
        MonthAmountDialog(
            period = period,
            effectiveCents = data.month?.let {
                effectiveMonthAmountCents(it.monthlyAmountCents, it.overrideAmountCents)
            } ?: (settings?.monthlyAmountCents ?: 0),
            defaultCents = data.month?.monthlyAmountCents
                ?: (settings?.monthlyAmountCents ?: 0),
            hasOverride = data.month?.overrideAmountCents != null,
            onDismiss = { showEditMonthAmount = false },
            onConfirm = { cents ->
                viewModel.setMonthAmountOverride(period, cents)
                showEditMonthAmount = false
                context.confirmSaved()
            },
            onClearOverride = {
                viewModel.setMonthAmountOverride(period, null)
                showEditMonthAmount = false
                context.confirmSaved()
            }
        )
    }
    if (showAddIncome) {
        ChoiceAmountDialog(
            title = "دخل إضافي",
            confirmLabel = "ضيف",
            choices = listOf("رصيد الشهر", "التحويشة"),
            onDismiss = { showAddIncome = false },
            onConfirm = { cents, choice ->
                viewModel.addFlow(
                    period,
                    if (choice == 0) FlowType.EXTRA_INCOME_MONTH
                    else FlowType.EXTRA_INCOME_SAVINGS,
                    cents
                )
                showAddIncome = false
                context.confirmSaved()
            }
        )
    }
}

@Composable
private fun BillCard(
    bill: MonthBillEntity,
    paidCents: Long,
    payments: List<BillPaymentEntity>,
    onAddPayment: () -> Unit,
    onShowPayments: () -> Unit
) {
    val remaining = billRemainingCents(bill.defaultAmountCents, paidCents)
    val complete = isBillComplete(bill.defaultAmountCents, paidCents)
    val state = when {
        complete -> ToggleableState.On
        paidCents > 0 -> ToggleableState.Indeterminate
        else -> ToggleableState.Off
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onShowPayments() },
        elevation = flatCardElevation()
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TriStateCheckbox(
                    state = state,
                    onClick = { if (complete) onShowPayments() else onAddPayment() }
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        bill.name,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (complete) TextDecoration.LineThrough else null
                    )
                    Text(
                        when {
                            complete && paidCents > bill.defaultAmountCents ->
                                "مكتملة — دفعت ${moneyText(paidCents)} " +
                                    "والقيمة ${moneyText(bill.defaultAmountCents)}"
                            complete -> "مكتملة — ${moneyText(paidCents)}"
                            paidCents > 0 ->
                                "اتدفع ${moneyText(paidCents)} من " +
                                    "${moneyText(bill.defaultAmountCents)} • " +
                                    "فاضل ${moneyText(remaining)}"
                            else -> moneyText(bill.defaultAmountCents)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // When it was paid (latest payment), date and 12-hour
                    // time. Old payments have no stamp and show nothing.
                    payments.mapNotNull { it.paidAtMillis }.maxOrNull()?.let { paidAt ->
                        Text(
                            (if (complete) "اتدفعت يوم " else "آخر دفعة يوم ") +
                                "${formatDateArabic(paidAt)}، " +
                                "الساعة ${formatTime12h(paidAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (paidCents > 0) {
                    TextButton(onClick = onShowPayments) { Text("الدفعات") }
                }
                if (!complete) {
                    TextButton(onClick = onAddPayment) { Text("دفعة") }
                }
            }
            if (paidCents > 0 && !complete && bill.defaultAmountCents > 0) {
                LinearProgressIndicator(
                    progress = {
                        (paidCents.toFloat() / bill.defaultAmountCents.toFloat())
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    cents: Long,
    bold: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val rowModifier = if (onClick != null) {
        Modifier.fillMaxWidth().clickable { onClick() }
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        rowModifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (onClick != null) {
                Spacer(Modifier.size(6.dp))
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = "تعديل",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Text(
            moneyText(cents),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (cents < 0) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// -------------------------------------------------------------- History tab

@Composable
private fun HistoryTab(viewModel: MainViewModel, openMonth: (YearMonth) -> Unit) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val currentPeriod by viewModel.currentPeriod.collectAsStateWithLifecycle()

    val paymentsByBill = remember(history) { history.payments.groupBy { it.monthBillId } }
    val billsByMonth = remember(history) { history.bills.groupBy { it.monthKey } }
    val expensesByMonth = remember(history) { history.expenses.groupBy { it.monthKey } }
    val flowsByMonth = remember(history) { history.flows.groupBy { it.monthKey } }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Text(
                "سجل الشهور",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        if (history.months.isEmpty()) {
            item { EmptyHint("لسه مفيش شهور متسجلة.") }
        }
        items(history.months, key = { monthItemKey(it.monthKey) }, contentType = { "month" }) { month ->
            val period = parseMonthKey(month.monthKey)
            val bills = billsByMonth[month.monthKey] ?: emptyList()
            val expenses = expensesByMonth[month.monthKey] ?: emptyList()
            val flows = flowsByMonth[month.monthKey] ?: emptyList()
            val summary = summarizeMonth(
                monthlyAmountCents = effectiveMonthAmountCents(
                    month.monthlyAmountCents, month.overrideAmountCents
                ),
                bills = bills.map { bill ->
                    BillState(
                        bill.defaultAmountCents,
                        paymentsByBill[bill.id]?.sumOf { it.amountCents } ?: 0L
                    )
                },
                variableExpensesCents = expenses.map { it.amountCents },
                flows = flows.map { FlowState(it.type, it.amountCents) }
            )
            val toSavings = flows
                .filter { it.type == FlowType.TO_SAVINGS }
                .sumOf { it.amountCents }
            val isCurrent = period == currentPeriod

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openMonth(period) },
                elevation = flatCardElevation(),
                colors = if (isCurrent) {
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                } else {
                    CardDefaults.cardColors()
                }
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            periodLabel(period) + if (isCurrent) " (الشهر الحالي)" else "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "صرفت ${moneyText(summary.spentCents)}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        (if (month.overrideAmountCents != null) {
                            "مبلغ الشهر معدّل • "
                        } else {
                            ""
                        }) +
                        "المتبقي: ${moneyText(summary.remainingCents)}" +
                            if (summary.unpaidBillsCents > 0) {
                                " • لسه فواتير: ${moneyText(summary.unpaidBillsCents)}"
                            } else {
                                ""
                            } +
                            if (toSavings > 0) {
                                " • للتحويشة: ${moneyText(toSavings)}"
                            } else {
                                ""
                            },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// -------------------------------------------------------------- Savings tab

@Composable
private fun SavingsTab(viewModel: MainViewModel) {
    val context = LocalContext.current
    val allFlows by viewModel.allFlows.collectAsStateWithLifecycle()
    val currentPeriod by viewModel.currentPeriod.collectAsStateWithLifecycle()
    val currentData by viewModel.currentMonthData.collectAsStateWithLifecycle()

    val balance = remember(allFlows) {
        savingsBalance(allFlows.map { FlowState(it.type, it.amountCents) })
    }
    val monthRemaining = remember(currentData) { currentData.summary().remainingCents }
    val savingsFlows = remember(allFlows) {
        allFlows.filter { it.type != FlowType.EXTRA_INCOME_MONTH }.reversed()
    }

    var showTransfer by remember { mutableStateOf(false) }
    var showWithdraw by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Text(
                "التحويشة",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("رصيد التحويشة", style = MaterialTheme.typography.labelLarge)
                    Text(
                        moneyText(balance),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "المتبقي في الشهر الحالي: ${moneyText(monthRemaining)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { showTransfer = true },
                    enabled = monthRemaining > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("حوّل من الشهر") }
                OutlinedButton(
                    onClick = { showWithdraw = true },
                    enabled = balance > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("اسحب") }
            }
            if (monthRemaining <= 0) {
                Text(
                    "مفيش متبقي في الشهر الحالي يتحوّل دلوقتي.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { SectionTitle("حركات التحويشة") }
        if (savingsFlows.isEmpty()) {
            item { EmptyHint("لسه مفيش حركات. حوّل من متبقي الشهر أو ضيف دخل إضافي للتحويشة.") }
        }
        items(savingsFlows, key = { flowItemKey(it.id) }, contentType = { "flow" }) { flow ->
            Card(elevation = flatCardElevation()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(flowLabel(flow.type), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            periodLabel(parseMonthKey(flow.monthKey)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val incoming = flow.type == FlowType.TO_SAVINGS ||
                        flow.type == FlowType.EXTRA_INCOME_SAVINGS
                    Text(
                        (if (incoming) "+ " else "− ") + moneyText(flow.amountCents),
                        fontWeight = FontWeight.Bold,
                        color = if (incoming) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    val period = currentPeriod
    if (showTransfer && period != null) {
        AmountDialog(
            title = "تحويل للتحويشة",
            confirmLabel = "حوّل",
            hint = "هيتخصم من متبقي الشهر الحالي (${moneyText(monthRemaining)}).",
            maxCents = monthRemaining,
            maxError = "المبلغ أكبر من متبقي الشهر.",
            onDismiss = { showTransfer = false },
            onConfirm = { cents ->
                viewModel.addFlow(period, FlowType.TO_SAVINGS, cents)
                showTransfer = false
                context.confirmSaved()
            }
        )
    }
    if (showWithdraw && period != null) {
        ChoiceAmountDialog(
            title = "سحب من التحويشة",
            confirmLabel = "اسحب",
            choices = listOf("يرجع لرصيد الشهر", "يخرج بره الحساب"),
            maxCents = balance,
            maxError = "المبلغ أكبر من رصيد التحويشة.",
            onDismiss = { showWithdraw = false },
            onConfirm = { cents, choice ->
                viewModel.addFlow(
                    period,
                    if (choice == 0) FlowType.FROM_SAVINGS_TO_MONTH
                    else FlowType.FROM_SAVINGS_OUT,
                    cents
                )
                showWithdraw = false
                context.confirmSaved()
            }
        )
    }
}

private fun flowLabel(type: FlowType): String = when (type) {
    FlowType.TO_SAVINGS -> "تحويل من الشهر"
    FlowType.EXTRA_INCOME_SAVINGS -> "دخل إضافي"
    FlowType.FROM_SAVINGS_TO_MONTH -> "سحب رجع للشهر"
    FlowType.FROM_SAVINGS_OUT -> "سحب بره الحساب"
    FlowType.EXTRA_INCOME_MONTH -> "دخل إضافي للشهر"
}

// ------------------------------------------------------------- Settings tab

@Composable
private fun SettingsTab(viewModel: MainViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val templates by viewModel.templates.collectAsStateWithLifecycle()

    var showAddBill by remember { mutableStateOf(false) }
    var billToEdit by remember { mutableStateOf<BillTemplateEntity?>(null) }
    var billToDelete by remember { mutableStateOf<BillTemplateEntity?>(null) }
    var showBills by remember { mutableStateOf(false) }

    if (showBills) {
        BillsScreen(
            templates = templates,
            onBack = { showBills = false },
            onAdd = { showAddBill = true },
            onEdit = { billToEdit = it },
            onDelete = { billToDelete = it }
        )
    } else {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            item {
                Text(
                    "الإعدادات",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            item { BackupCard(onRestored = { viewModel.refreshPeriods() }) }
            item {
                // Monthly amount
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = flatCardElevation()
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionTitle("المبلغ الشهري")
                        Text(
                            "المرتب أو المبلغ اللي بيجيلك كل شهر، وبيتكرر لوحده.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        var amountText by remember(settings?.monthlyAmountCents) {
                            mutableStateOf(
                                settings?.monthlyAmountCents?.takeIf { it > 0 }
                                    ?.let { centsToInputText(it) } ?: ""
                            )
                        }
                        var amountError by remember { mutableStateOf<String?>(null) }
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = { amountText = it; amountError = null },
                            visualTransformation = if (LocalAmountsHidden.current) {
                                PasswordVisualTransformation()
                            } else {
                                VisualTransformation.None
                            },
                            label = { Text("المبلغ بالجنيه") },
                            singleLine = true,
                            isError = amountError != null,
                            supportingText = amountError?.let { { Text(it) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                val cents = parseMoneyToCents(amountText)
                                if (cents == null) {
                                    amountError = "اكتب مبلغ صح."
                                } else {
                                    viewModel.setMonthlyAmount(cents)
                                    context.confirmSaved()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("احفظ المبلغ الشهري") }
                    }
                }
            }
            item {
                // Month start day
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = flatCardElevation()
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionTitle("يوم بداية الشهر")
                        Text(
                            "الشهر بيبدأ من اليوم ده. الافتراضي يوم 1.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        var menuOpen by remember { mutableStateOf(false) }
                        Box(Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { menuOpen = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("يوم ${settings?.monthStartDay ?: 1} من الشهر")
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                modifier = Modifier.heightIn(max = 320.dp)
                            ) {
                                (1..28).forEach { day ->
                                    DropdownMenuItem(
                                        text = { Text("يوم $day") },
                                        onClick = {
                                            menuOpen = false
                                            viewModel.setMonthStartDay(day)
                                            context.confirmSaved()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                // The bills themselves live on their own screen, so this tab stays short.
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = flatCardElevation()
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showBills = true }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "الفواتير الثابتة",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                when (templates.size) {
                                    0 -> "لسه مفيش فواتير ثابتة. ضيف أول فاتورة."
                                    1 -> "فاتورة واحدة — ضيف وعدّل من هنا"
                                    2 -> "فاتورتين — ضيف وعدّل من هنا"
                                    in 3..10 -> "${templates.size} فواتير — ضيف وعدّل من هنا"
                                    else -> "${templates.size} فاتورة — ضيف وعدّل من هنا"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { showBills = true }) { Text("افتح") }
                    }
                }
            }

            item { LockSettingsCard() }
            item { UpdateCard() }
            item {
                Text(
                    "بياناتك على موبايلك، والنسخ الاحتياطي على حسابك انت بس.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showAddBill) {
        NameAmountDialog(
            title = "فاتورة ثابتة جديدة",
            confirmLabel = "ضيف",
            allowZero = true,
            onDismiss = { showAddBill = false },
            onConfirm = { name, cents ->
                viewModel.addTemplate(name, cents)
                showAddBill = false
                context.confirmSaved()
            }
        )
    }
    billToEdit?.let { template ->
        NameAmountDialog(
            title = "تعديل فاتورة ثابتة",
            confirmLabel = "احفظ",
            initialName = template.name,
            initialCents = template.defaultAmountCents,
            allowZero = true,
            onDismiss = { billToEdit = null },
            onConfirm = { name, cents ->
                viewModel.editTemplate(template, name, cents)
                billToEdit = null
                context.confirmSaved()
            }
        )
    }
    billToDelete?.let { template ->
        AlertDialog(
            onDismissRequest = { billToDelete = null },
            title = { Text("حذف فاتورة؟") },
            text = {
                Text(
                    "«${template.name}» هتتحذف من الفواتير الثابتة ومن الشهر الحالي " +
                        "بدفعاتها. الشهور اللي فاتت مش هتتأثر."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteTemplate(template)
                    billToDelete = null
                }) { Text("احذف") }
            },
            dismissButton = {
                TextButton(onClick = { billToDelete = null }) { Text("إلغاء") }
            }
        )
    }
}

// --------------------------------------------------------- Fixed bills tab

/**
 * The fixed bills, on their own screen so the settings tab stays short.
 * The bill logic is unchanged: editing a bill follows into the current month
 * only, and past months keep what they were given.
 */
@Composable
private fun BillsScreen(
    templates: List<BillTemplateEntity>,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (BillTemplateEntity) -> Unit,
    onDelete: (BillTemplateEntity) -> Unit
) {
    // Back returns to settings instead of closing the app.
    BackHandler(onBack = onBack)

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "الفواتير الثابتة",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onBack) { Text("رجوع") }
            }
        }
        item {
            Text(
                "الفواتير اللي بتتكرر كل شهر. تعديل الفاتورة بيمشي على الشهر الحالي، " +
                    "والشهور اللي فاتت بتفضل زي ما هي.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("ضيف فاتورة")
            }
        }
        if (templates.isEmpty()) {
            item { EmptyHint("لسه مفيش فواتير ثابتة. ضيف أول فاتورة.") }
        }
        items(templates, key = { templateItemKey(it.id) }, contentType = { "template" }) { template ->
            Card(elevation = flatCardElevation()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(template.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(moneyText(template.defaultAmountCents), fontWeight = FontWeight.Bold)
                    IconButton(onClick = { onEdit(template) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "تعديل")
                    }
                    IconButton(onClick = { onDelete(template) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف")
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ------------------------------------------------------------------ Dialogs

/**
 * Edit the starting amount for ONE month (e.g. salary cut by leave)
 * without touching the recurring amount in settings.
 */
@Composable
private fun MonthAmountDialog(
    period: YearMonth,
    effectiveCents: Long,
    defaultCents: Long,
    hasOverride: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
    onClearOverride: () -> Unit
) {
    var amountText by remember(period, effectiveCents) {
        mutableStateOf(centsToInputText(effectiveCents))
    }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل مبلغ الشهر ده") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "المبلغ اللي هيبتدي بيه ${periodLabel(period)} بس، " +
                        "لو المرتب قل الشهر ده مثلًا بسبب إجازات. " +
                        "المبلغ الشهري الافتراضي في الإعدادات " +
                        "(${moneyText(defaultCents)}) مش هيتغير، " +
                        "وباقي الشهور مش هتتأثر."
                )
                AmountField(amountText, { amountText = it; error = null }, error)
                if (hasOverride) {
                    TextButton(onClick = onClearOverride) {
                        Text("رجوع للافتراضي (${moneyText(defaultCents)})")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = parseMoneyToCents(amountText)
                if (cents == null) {
                    error = "اكتب مبلغ صح."
                } else {
                    onConfirm(cents)
                }
            }) { Text("احفظ للشهر ده") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

/** Add one installment toward a bill; prefilled with what remains. */
@Composable
private fun PaymentDialog(
    bill: MonthBillEntity,
    paidCents: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val remaining = billRemainingCents(bill.defaultAmountCents, paidCents)
    var amountText by remember(bill.id, paidCents) {
        mutableStateOf(if (remaining > 0) centsToInputText(remaining) else "")
    }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("دفعة من «${bill.name}»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        paidCents == 0L ->
                            "قيمة الفاتورة ${moneyText(bill.defaultAmountCents)}. " +
                                "ادفعها كلها أو جزء منها، والباقي يفضل باين."
                        remaining > 0 ->
                            "اتدفع ${moneyText(paidCents)} من " +
                                "${moneyText(bill.defaultAmountCents)}، " +
                                "وفاضل ${moneyText(remaining)}."
                        else ->
                            "الفاتورة مكتملة (${moneyText(paidCents)}). " +
                                "تقدر تضيف دفعة زيادة لو دفعت أكتر."
                    }
                )
                AmountField(amountText, { amountText = it; error = null }, error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = parseMoneyToCents(amountText)
                if (cents == null || cents == 0L) {
                    error = "اكتب مبلغ أكبر من صفر."
                } else {
                    onConfirm(cents)
                }
            }) { Text("سجّل الدفعة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

/** The installments of one bill, with edit/delete for mistakes. */
@Composable
private fun PaymentsListDialog(
    bill: MonthBillEntity,
    payments: List<BillPaymentEntity>,
    onDismiss: () -> Unit,
    onAddPayment: () -> Unit,
    onEditPayment: (BillPaymentEntity, Long) -> Unit,
    onDeletePayment: (BillPaymentEntity) -> Unit
) {
    val paidCents = payments.sumOf { it.amountCents }
    val remaining = billRemainingCents(bill.defaultAmountCents, paidCents)
    var paymentToEdit by remember { mutableStateOf<BillPaymentEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("دفعات «${bill.name}»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "القيمة ${moneyText(bill.defaultAmountCents)} • " +
                        "اتدفع ${moneyText(paidCents)}" +
                        if (remaining > 0) " • فاضل ${moneyText(remaining)}" else " • مكتملة"
                )
                if (payments.isEmpty()) {
                    Text(
                        "لسه مفيش دفعات.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                payments.forEachIndexed { index, payment ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "دفعة ${index + 1}",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                payment.paidAtMillis?.let { paidAt ->
                                    "${formatDateArabic(paidAt)}، " +
                                        "الساعة ${formatTime12h(paidAt)}"
                                } ?: "وقت الدفع مش متسجل",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            moneyText(payment.amountCents),
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { paymentToEdit = payment }) {
                            Icon(Icons.Filled.Edit, contentDescription = "تعديل الدفعة")
                        }
                        IconButton(onClick = { onDeletePayment(payment) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "حذف الدفعة")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAddPayment) { Text("ضيف دفعة") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )

    paymentToEdit?.let { payment ->
        var amountText by remember(payment.id) {
            mutableStateOf(centsToInputText(payment.amountCents))
        }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { paymentToEdit = null },
            title = { Text("تعديل الدفعة") },
            text = {
                AmountField(amountText, { amountText = it; error = null }, error)
            },
            confirmButton = {
                TextButton(onClick = {
                    val cents = parseMoneyToCents(amountText)
                    if (cents == null || cents == 0L) {
                        error = "اكتب مبلغ أكبر من صفر."
                    } else {
                        onEditPayment(payment, cents)
                        paymentToEdit = null
                    }
                }) { Text("احفظ") }
            },
            dismissButton = {
                TextButton(onClick = { paymentToEdit = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun NameAmountDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    initialCents: Long? = null,
    allowZero: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String, Long) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var amountText by remember {
        mutableStateOf(initialCents?.let { centsToInputText(it) } ?: "")
    }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("الاسم") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                AmountField(amountText, { amountText = it; error = null }, error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = parseMoneyToCents(amountText)
                when {
                    name.isBlank() -> error = "اكتب الاسم."
                    cents == null -> error = "اكتب مبلغ صح."
                    cents == 0L && !allowZero -> error = "المبلغ لازم يكون أكبر من صفر."
                    else -> onConfirm(name.trim(), cents)
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun AmountDialog(
    title: String,
    confirmLabel: String,
    hint: String? = null,
    maxCents: Long? = null,
    maxError: String = "المبلغ أكبر من المتاح.",
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hint != null) Text(hint)
                AmountField(amountText, { amountText = it; error = null }, error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = parseMoneyToCents(amountText)
                when {
                    cents == null || cents == 0L -> error = "اكتب مبلغ أكبر من صفر."
                    maxCents != null && cents > maxCents -> error = maxError
                    else -> onConfirm(cents)
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun ChoiceAmountDialog(
    title: String,
    confirmLabel: String,
    choices: List<String>,
    maxCents: Long? = null,
    maxError: String = "المبلغ أكبر من المتاح.",
    onDismiss: () -> Unit,
    onConfirm: (Long, Int) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var choice by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(amountText, { amountText = it; error = null }, error)
                Text("يروح فين؟", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEachIndexed { index, label ->
                        FilterChip(
                            selected = choice == index,
                            onClick = { choice = index },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = parseMoneyToCents(amountText)
                when {
                    cents == null || cents == 0L -> error = "اكتب مبلغ أكبر من صفر."
                    maxCents != null && cents > maxCents -> error = maxError
                    else -> onConfirm(cents, choice)
                }
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun AmountField(
    value: String,
    onValueChange: (String) -> Unit,
    error: String?
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("المبلغ بالجنيه") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}
