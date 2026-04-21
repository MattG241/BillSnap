package com.billsnap.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.billsnap.data.Bill
import com.billsnap.data.Categories
import com.billsnap.data.Recurrence
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BillEditScreen(
    vm: BillViewModel,
    billId: Long?,
    onBack: () -> Unit
) {
    val parsing by vm.parsing.collectAsStateWithLifecycle()
    val parsed by vm.lastParsed.collectAsStateWithLifecycle()
    val lastImagePath by vm.lastImagePath.collectAsStateWithLifecycle()
    val rawText by vm.lastRawText.collectAsStateWithLifecycle()
    val customCategories by vm.categories.collectAsStateWithLifecycle(initialValue = emptyList())

    var title by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var dueDateMillis by remember { mutableStateOf<Long?>(null) }
    var notes by remember { mutableStateOf("") }
    var imagePath by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    var recurrence by remember { mutableStateOf(Recurrence.NONE) }
    var reminderDays by remember { mutableStateOf(listOf(7, 3, 1, 0)) }
    var existing by remember { mutableStateOf<Bill?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var showRaw by remember { mutableStateOf(false) }

    LaunchedEffect(billId, parsed, lastImagePath) {
        if (initialized) return@LaunchedEffect
        if (billId != null && billId > 0) {
            val bill = vm.getById(billId)
            if (bill != null) {
                existing = bill
                title = bill.title
                amountInput = String.format("%.2f", bill.amountDollars)
                dueDateMillis = bill.dueDate
                notes = bill.notes.orEmpty()
                imagePath = bill.imagePath
                category = bill.category
                recurrence = bill.recurrence
                reminderDays = bill.reminderDays.ifEmpty { listOf(7, 3, 1, 0) }
                initialized = true
            }
        } else {
            parsed?.let {
                it.suggestedTitle?.let { t -> if (title.isBlank()) title = t }
                it.amountCents?.let { c -> if (amountInput.isBlank()) amountInput = String.format("%.2f", c / 100.0) }
                it.dueDate?.let { d -> if (dueDateMillis == null) dueDateMillis = d }
            }
            lastImagePath?.let { imagePath = it }
            if (parsed != null || lastImagePath != null) initialized = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (billId != null && billId > 0) "Edit bill" else "New bill") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    existing?.let {
                        IconButton(onClick = { vm.delete(it); onBack() }) {
                            Icon(Icons.Default.Delete, "Delete")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (parsing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Reading your bill…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            imagePath?.let { p ->
                val file = remember(p) { File(p) }
                if (file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = "Captured bill",
                        modifier = Modifier.fillMaxWidth().height(200.dp)
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Bill title (e.g. Electricity)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            OutlinedTextField(
                value = amountInput,
                onValueChange = { amountInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                label = { Text("Amount") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            DueDateField(dueDateMillis) { dueDateMillis = it }

            val categoryOptions = (Categories.DEFAULTS + customCategories).distinct()
            CategoryDropdown(
                selected = category,
                options = categoryOptions,
                onSelect = { category = it }
            )

            RecurrenceDropdown(recurrence) { recurrence = it }

            Text("Remind me before due", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(14, 7, 3, 1, 0).forEach { day ->
                    val selected = day in reminderDays
                    FilterChip(
                        selected = selected,
                        onClick = {
                            reminderDays = if (selected) reminderDays - day
                            else (reminderDays + day).sortedDescending()
                        },
                        label = {
                            Text(
                                when (day) {
                                    0 -> "On day"
                                    1 -> "1 day"
                                    else -> "${day} days"
                                }
                            )
                        }
                    )
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )

            rawText?.let { raw ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Raw scanned text",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { showRaw = !showRaw }) {
                                Icon(if (showRaw) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                            }
                        }
                        if (showRaw) {
                            Text(
                                raw,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Button(
                enabled = title.isNotBlank() && amountInput.toDoubleOrNull() != null && dueDateMillis != null,
                onClick = {
                    val cents = ((amountInput.toDoubleOrNull() ?: 0.0) * 100).toLong()
                    val bill = Bill(
                        id = existing?.id ?: 0L,
                        title = title.trim(),
                        amountCents = cents,
                        dueDate = dueDateMillis!!,
                        imagePath = imagePath,
                        notes = notes.takeIf { it.isNotBlank() },
                        category = category?.takeIf { it.isNotBlank() },
                        recurrence = recurrence,
                        reminderDaysCsv = reminderDays.sortedDescending().joinToString(","),
                        isPaid = existing?.isPaid ?: false,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                    )
                    vm.save(bill) {
                        vm.clearDraft()
                        onBack()
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("Save bill")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdown(
    selected: String?,
    options: List<String>,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("Category") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor()
        )
        androidx.compose.material3.ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("None") },
                onClick = { onSelect(null); expanded = false }
            )
            options.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt) },
                    onClick = { onSelect(opt); expanded = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurrenceDropdown(selected: Recurrence, onSelect: (Recurrence) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected.label,
            onValueChange = {},
            readOnly = true,
            label = { Text("Repeats") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor()
        )
        androidx.compose.material3.ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            Recurrence.entries.forEach { r ->
                DropdownMenuItem(
                    text = { Text(r.label) },
                    onClick = { onSelect(r); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun DueDateField(dueMillis: Long?, onPick: (Long) -> Unit) {
    val context = LocalContext.current
    val label = dueMillis?.let {
        DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
            .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate())
    } ?: "Pick due date"

    OutlinedButton(
        onClick = {
            val initial = dueMillis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
            } ?: LocalDate.now()
            DatePickerDialog(
                context,
                { _, y, m, d ->
                    val picked = LocalDate.of(y, m + 1, d)
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    onPick(picked)
                },
                initial.year, initial.monthValue - 1, initial.dayOfMonth
            ).show()
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Text(label)
        }
    }
}
