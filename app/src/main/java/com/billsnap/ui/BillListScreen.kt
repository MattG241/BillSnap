package com.billsnap.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.billsnap.data.Bill
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BillListScreen(
    vm: BillViewModel,
    onScanBill: () -> Unit,
    onManualAdd: () -> Unit,
    onOpen: (Long) -> Unit,
    onSettings: () -> Unit,
    onExport: () -> Unit
) {
    val allBills by vm.bills.collectAsStateWithLifecycle(initialValue = emptyList())
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var showAddSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()

    val bills = remember(allBills, query, selectedCategory) {
        allBills.filter { b ->
            (query.isBlank() || b.title.contains(query, ignoreCase = true) ||
                (b.notes?.contains(query, ignoreCase = true) ?: false)) &&
                (selectedCategory == null || b.category == selectedCategory)
        }
    }
    val categories by derivedStateOf { allBills.mapNotNull { it.category }.distinct() }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("BillSnap", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onExport) {
                        Icon(Icons.Default.Download, "Export")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, "Settings")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddSheet = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Add bill") }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (allBills.isNotEmpty()) {
                SummaryCard(allBills, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search bills…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
                if (categories.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("All") }
                        )
                        categories.forEach { c ->
                            FilterChip(
                                selected = selectedCategory == c,
                                onClick = { selectedCategory = if (selectedCategory == c) null else c },
                                label = { Text(c) }
                            )
                        }
                    }
                }
            }

            if (allBills.isEmpty()) {
                EmptyState()
            } else {
                val grouped = groupByStatus(bills)
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    grouped.forEach { (label, group) ->
                        item { SectionHeader(label) }
                        items(group, key = { it.id }) { bill ->
                            SwipeableBillRow(
                                bill = bill,
                                onClick = { onOpen(bill.id) },
                                onMarkPaid = {
                                    vm.markPaid(bill)
                                    scope.launch {
                                        val result = snackbarHost.showSnackbar(
                                            message = "Marked paid: ${bill.title}",
                                            actionLabel = "Undo"
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            vm.undoPaid(bill.copy(isPaid = false))
                                        }
                                    }
                                },
                                onDelete = {
                                    vm.delete(bill)
                                    scope.launch {
                                        val result = snackbarHost.showSnackbar(
                                            message = "Deleted: ${bill.title}",
                                            actionLabel = "Undo"
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            vm.save(bill.copy(id = 0L))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = sheetState
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Add a bill", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                AddSheetItem(
                    icon = Icons.Default.PhotoCamera,
                    title = "Scan a bill",
                    subtitle = "Take a photo and we'll extract details",
                    onClick = { showAddSheet = false; onScanBill() }
                )
                AddSheetItem(
                    icon = Icons.Default.Edit,
                    title = "Enter manually",
                    subtitle = "Fill in the details yourself",
                    onClick = { showAddSheet = false; onManualAdd() }
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun AddSheetItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun SummaryCard(bills: List<Bill>, modifier: Modifier = Modifier) {
    val today = LocalDate.now()
    val monthStart = today.withDayOfMonth(1)
    val monthEnd = monthStart.plusMonths(1).minusDays(1)

    val thisMonth = bills.filter {
        val d = toLocalDate(it)
        !d.isBefore(monthStart) && !d.isAfter(monthEnd)
    }
    val due = thisMonth.filter { !it.isPaid }.sumOf { it.amountDollars }
    val paid = thisMonth.filter { it.isPaid }.sumOf { it.amountDollars }
    val overdue = bills.filter { !it.isPaid && toLocalDate(it).isBefore(today) }
        .sumOf { it.amountDollars }
    val fmt = NumberFormat.getCurrencyInstance(Locale.getDefault())

    Card(
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(2.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                DateTimeFormatter.ofPattern("MMMM yyyy").format(today),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                fmt.format(due),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text("due this month", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Spacer(Modifier.height(8.dp))
            Row {
                StatPill(label = "Paid", value = fmt.format(paid), color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp))
                if (overdue > 0) {
                    StatPill(label = "Overdue", value = fmt.format(overdue), color = Color(0xFFD1242F))
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, color: Color) {
    Row(
        Modifier
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = color)
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.labelLarge, color = color, fontWeight = FontWeight.Bold)
    }
}

private fun groupByStatus(bills: List<Bill>): List<Pair<String, List<Bill>>> {
    val today = LocalDate.now()
    val unpaid = bills.filter { !it.isPaid }
    val paid = bills.filter { it.isPaid }
    val overdue = unpaid.filter { toLocalDate(it).isBefore(today) }
    val soon = unpaid.filter {
        val d = toLocalDate(it); !d.isBefore(today) && ChronoUnit.DAYS.between(today, d) <= 7
    }
    val later = unpaid.filter {
        val d = toLocalDate(it); ChronoUnit.DAYS.between(today, d) > 7
    }
    val result = mutableListOf<Pair<String, List<Bill>>>()
    if (overdue.isNotEmpty()) result += "Overdue" to overdue
    if (soon.isNotEmpty()) result += "Due soon" to soon
    if (later.isNotEmpty()) result += "Later" to later
    if (paid.isNotEmpty()) result += "Paid" to paid
    return result
}

private fun toLocalDate(b: Bill): LocalDate =
    Instant.ofEpochMilli(b.dueDate).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun EmptyState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.Receipt, null, modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("No bills yet", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text("Tap Add bill to scan your first one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(
        label.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableBillRow(
    bill: Bill,
    onClick: () -> Unit,
    onMarkPaid: () -> Unit,
    onDelete: () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> { if (!bill.isPaid) onMarkPaid(); true }
                SwipeToDismissBoxValue.EndToStart -> { onDelete(); true }
                else -> false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val align = when (dismissState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                else -> Alignment.Center
            }
            val color = when (dismissState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.secondary
                SwipeToDismissBoxValue.EndToStart -> Color(0xFFD1242F)
                else -> Color.Transparent
            }
            val icon = when (dismissState.dismissDirection) {
                SwipeToDismissBoxValue.StartToEnd -> Icons.Default.Check
                SwipeToDismissBoxValue.EndToStart -> Icons.Default.Delete
                else -> null
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(color, RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp),
                contentAlignment = align
            ) {
                icon?.let { Icon(it, null, tint = Color.White) }
            }
        }
    ) {
        BillCard(bill = bill, onClick = onClick, onMarkPaid = onMarkPaid)
    }
}

@Composable
private fun BillCard(bill: Bill, onClick: () -> Unit, onMarkPaid: () -> Unit) {
    val today = LocalDate.now()
    val due = toLocalDate(bill)
    val days = ChronoUnit.DAYS.between(today, due)
    val money = NumberFormat.getCurrencyInstance(Locale.getDefault()).format(bill.amountDollars)
    val dueStr = DateTimeFormatter.ofPattern("EEE, MMM d").format(due)

    val accent = when {
        bill.isPaid -> MaterialTheme.colorScheme.secondary
        days < 0 -> Color(0xFFD1242F)
        days <= 1 -> Color(0xFFBF8700)
        days <= 7 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(accent.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Receipt, null, tint = accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(bill.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (bill.recurrence != com.billsnap.data.Recurrence.NONE) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.Autorenew, null,
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    text = buildString {
                        append(
                            when {
                                bill.isPaid -> "Paid"
                                days < 0 -> "Overdue by ${-days}d • $dueStr"
                                days == 0L -> "Due today • $dueStr"
                                days == 1L -> "Due tomorrow • $dueStr"
                                else -> "In ${days}d • $dueStr"
                            }
                        )
                        bill.category?.let { append(" • $it") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(money, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (!bill.isPaid) {
                    IconButton(onClick = onMarkPaid) {
                        Icon(Icons.Default.Check, "Mark paid", tint = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }
    }
}
