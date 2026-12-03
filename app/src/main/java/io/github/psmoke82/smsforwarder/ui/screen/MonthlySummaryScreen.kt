package io.github.psmoke82.smsforwarder.ui.screen

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.model.MonthlySummaryEntry
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import io.github.psmoke82.smsforwarder.ui.MainViewModel
import io.github.psmoke82.smsforwarder.ui.components.MonthTransactionsDialog
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class YearGroup(
    val yearLabel: String,
    val totalAmount: Long,
    val months: List<MonthlySummaryEntry>
)

private data class FilterGroup(
    val filterId: Long,
    val filterName: String,
    val totalAmount: Long,
    val years: List<YearGroup>
)

private fun buildFilterGroups(
    filters: List<Filter>,
    summaries: List<MonthlySummaryEntry>
): List<FilterGroup> {
    val yearFormat = SimpleDateFormat("yy", Locale.KOREA)
    val periodFormat = SimpleDateFormat("yy.MM", Locale.KOREA)

    // 1. Only include filters that have summation enabled AND are active
    val summationFilters = filters.filter { it.isSummationEnabled && it.isActive }

    return summationFilters.map { filter ->
        val dbSummaries = summaries.filter { it.filterId == filter.id }
        val nowCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val currentMonthlyCycleStart = SummationPeriodEngine.getMonthlyCycleStartTimestamp(nowCal, filter)
        val currentPeriodLabel = SummationPeriodEngine.getMonthlyPeriodLabel(filter)
        val currentYearLabel = SummationPeriodEngine.getYearlyPeriodLabel(filter)

        // Calculate earliest period to display
        val earliestDbTime = dbSummaries.minOfOrNull { it.periodStartTimestamp }
        val earliestFilterTime = filter.lastMonthlyResetTime.takeIf { it > 0 }
        val earliestTime = listOfNotNull(earliestDbTime, earliestFilterTime, currentMonthlyCycleStart).minOrNull() ?: currentMonthlyCycleStart

        val startCal = java.util.Calendar.getInstance().apply {
            timeInMillis = earliestTime
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }

        val currentCal = java.util.Calendar.getInstance().apply {
            timeInMillis = currentMonthlyCycleStart
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }

        val monthEntries = mutableListOf<MonthlySummaryEntry>()
        val addedLabels = mutableSetOf<String>()

        val iterCal = (startCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.DAY_OF_MONTH, 15) // Use mid-month to prevent overflow issues on month addition
        }
        val endThreshold = (currentCal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.DAY_OF_MONTH, 20)
        }

        while (iterCal.before(endThreshold) || (iterCal.get(java.util.Calendar.YEAR) == endThreshold.get(java.util.Calendar.YEAR) && iterCal.get(java.util.Calendar.MONTH) == endThreshold.get(java.util.Calendar.MONTH))) {
            val cycleStart = SummationPeriodEngine.getMonthlyCycleStartTimestamp(iterCal, filter)
            val label = periodFormat.format(Date(cycleStart))

            if (addedLabels.add(label)) {
                if (label == currentPeriodLabel) {
                    val existingDb = dbSummaries.firstOrNull { it.periodLabel == label }
                    monthEntries.add(
                        MonthlySummaryEntry(
                            id = existingDb?.id ?: 0L,
                            filterId = filter.id,
                            filterName = filter.name,
                            periodLabel = label,
                            periodStartTimestamp = cycleStart,
                            totalAmount = filter.monthlyTotal // 당해기간 실시간 집계 및 유저 수정값 반영
                        )
                    )
                } else {
                    val existingDb = dbSummaries.firstOrNull { it.periodLabel == label }
                    monthEntries.add(
                        MonthlySummaryEntry(
                            id = existingDb?.id ?: 0L,
                            filterId = filter.id,
                            filterName = filter.name,
                            periodLabel = label,
                            periodStartTimestamp = cycleStart,
                            totalAmount = existingDb?.totalAmount ?: 0L // 방안 B: 결제 없는 월은 0원 자동 채움
                        )
                    )
                }
            }

            if (iterCal.get(java.util.Calendar.YEAR) == endThreshold.get(java.util.Calendar.YEAR) && iterCal.get(java.util.Calendar.MONTH) == endThreshold.get(java.util.Calendar.MONTH)) {
                break
            }
            iterCal.add(java.util.Calendar.MONTH, 1)
        }

        // 혹시 순회에서 빠진 DB 스냅샷이 있다면 추가
        dbSummaries.forEach { dbEntry ->
            if (addedLabels.add(dbEntry.periodLabel)) {
                monthEntries.add(
                    if (dbEntry.periodLabel == currentPeriodLabel) {
                        dbEntry.copy(totalAmount = filter.monthlyTotal)
                    } else {
                        dbEntry
                    }
                )
            }
        }

        // 당해월이 포함되지 않았을 경우 강제 추가 보장
        if (addedLabels.add(currentPeriodLabel)) {
            monthEntries.add(
                MonthlySummaryEntry(
                    id = 0L,
                    filterId = filter.id,
                    filterName = filter.name,
                    periodLabel = currentPeriodLabel,
                    periodStartTimestamp = currentMonthlyCycleStart,
                    totalAmount = filter.monthlyTotal
                )
            )
        }

        val sortedEntries = monthEntries.sortedByDescending { it.periodStartTimestamp }

        val years = sortedEntries
            .groupBy { yearFormat.format(Date(it.periodStartTimestamp)) }
            .map { (yearLabel, groupMonthEntries) ->
                YearGroup(
                    yearLabel = yearLabel,
                    // The current year shows the filter's own yearlyTotal — the figure the
                    // user can edit and the one %ytot% forwards — rather than a sum of the
                    // rows below it. Earlier years have no stored counterpart (yearlyTotal
                    // only ever holds the running year), so those stay derived.
                    totalAmount = if (yearLabel == currentYearLabel) {
                        filter.yearlyTotal
                    } else {
                        groupMonthEntries.sumOf { it.totalAmount }
                    },
                    months = groupMonthEntries.sortedByDescending { it.periodStartTimestamp }
                )
            }
            .sortedByDescending { it.months.firstOrNull()?.periodStartTimestamp ?: 0L }

        FilterGroup(
            filterId = filter.id,
            filterName = filter.name,
            // Summed from the year rows, not the months, so the card header stays consistent
            // with the yearly figures shown directly beneath it.
            totalAmount = years.sumOf { it.totalAmount },
            years = years
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlySummaryScreen(
    viewModel: MainViewModel,
    onNavigateBack: () -> Unit,
    initialFilterId: Long = 0L
) {
    val context = LocalContext.current
    val summaries by viewModel.monthlySummaries.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val filterGroups = remember(filters, summaries) { buildFilterGroups(filters, summaries) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // "(집계중)" 배지는 오늘 날짜 기준 현재 달에 붙인다 — 각 행의 금액(buildFilterGroups)은
    // 여전히 이벤트(마지막 리셋 시각) 기준으로 채워지므로, 아직 이번 달 결제 문자가 안 온
    // 필터는 지난달 행이 실제 라이브 합계를 보여주되 굵게 표시되지는 않고, 이번 달 행은
    // 0원으로 굵게 표시된다.
    val currentPeriodLabelByFilterId = remember(filters) {
        val todayCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val periodFormat = SimpleDateFormat("yy.MM", Locale.KOREA)
        filters
            .filter { it.isSummationEnabled && it.isActive }
            .associate { filter ->
                val todayCycleStart = SummationPeriodEngine.getMonthlyCycleStartTimestamp(todayCal, filter)
                filter.id to periodFormat.format(Date(todayCycleStart))
            }
    }

    val expandedFilters = remember { mutableStateMapOf<Long, Boolean>() }
    val expandedYears = remember { mutableStateMapOf<String, Boolean>() }

    var summaryToDelete by remember { mutableStateOf<MonthlySummaryEntry?>(null) }
    var monthToEdit by remember { mutableStateOf<MonthlySummaryEntry?>(null) }
    var monthToShow by remember { mutableStateOf<MonthlySummaryEntry?>(null) }
    var filterGroupToDelete by remember { mutableStateOf<FilterGroup?>(null) }

    // Only this calendar year starts expanded; earlier years start collapsed.
    LaunchedEffect(filterGroups) {
        val thisYearLabel = SimpleDateFormat("yy", Locale.KOREA).format(Date())
        filterGroups.forEach { group ->
            if (!expandedFilters.containsKey(group.filterId)) {
                expandedFilters[group.filterId] = true
            }
            group.years.forEach { year ->
                val yearKey = "${group.filterId}-${year.yearLabel}"
                if (!expandedYears.containsKey(yearKey)) {
                    expandedYears[yearKey] = year.yearLabel == thisYearLabel
                }
            }
        }
    }

    // Scrolls to the widget-selected filter's card, if any, once the list is populated.
    LaunchedEffect(filterGroups, initialFilterId) {
        if (initialFilterId > 0) {
            val index = filterGroups.indexOfFirst { it.filterId == initialFilterId }
            if (index >= 0) {
                listState.animateScrollToItem(index)
            }
        }
    }

    // Dialog: payments summed into the tapped month
    monthToShow?.let { month ->
        val filter = filters.firstOrNull { it.id == month.filterId }
        if (filter == null) {
            monthToShow = null
        } else {
            val endExclusive = SummationPeriodEngine.getNextMonthlyCycleStart(month.periodStartTimestamp, filter)
            val rangeFormat = SimpleDateFormat("yy.MM.dd", Locale.KOREA)
            // Keyed by month so a different month never reuses the previous month's loaded rows.
            // Read the month's total from the live groups so it follows exclusions made in the popup.
            val liveTotal = filterGroups.firstOrNull { it.filterId == month.filterId }
                ?.years?.flatMap { it.months }
                ?.firstOrNull { it.periodLabel == month.periodLabel }
                ?.totalAmount ?: month.totalAmount
            key(month.filterId, month.periodLabel) {
                MonthTransactionsDialog(
                    title = "${filter.name} · ${month.periodLabel}",
                    subtitle = "${rangeFormat.format(Date(month.periodStartTimestamp))} ~ " +
                        "${rangeFormat.format(Date(endExclusive - 1))} · 합산 ${NumberFormat.getNumberInstance(Locale.KOREA).format(liveTotal)}원",
                    loadTransactions = { viewModel.loadMonthTransactions(filter, month) },
                    onToggleExcluded = { log, onDone ->
                        viewModel.setLogExcludedFromSum(log.id, !log.isExcludedFromSum) { message ->
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            onDone()
                        }
                    },
                    onDismiss = { monthToShow = null }
                )
            }
        }
    }

    // Dialog: set one month's total (current or past month)
    monthToEdit?.let { month ->
        var amountText by remember(month.filterId, month.periodLabel) {
            mutableStateOf(month.totalAmount.coerceAtLeast(0L).toString())
        }
        AlertDialog(
            onDismissRequest = { monthToEdit = null },
            title = { Text("${month.periodLabel} 합계 수정", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text(
                        "'${month.filterName}'의 ${month.periodLabel} 합계를 입력한 금액으로 바꿉니다. " +
                            "올해 합계도 바뀐 차이만큼 함께 조정됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.padding(top = 8.dp))
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { input -> amountText = input.filter { it.isDigit() }.take(13) },
                        label = { Text("합계 금액 (원)") },
                        singleLine = true,
                        visualTransformation = NumberCommaTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val newTotal = amountText.toLongOrNull() ?: 0L
                    monthToEdit = null
                    viewModel.setMonthTotal(month, newTotal) { message ->
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }) { Text("저장") }
            },
            dismissButton = {
                TextButton(onClick = { monthToEdit = null }) { Text("취소") }
            }
        )
    }

    // Dialog: Delete single monthly entry
    if (summaryToDelete != null) {
        val target = summaryToDelete!!
        AlertDialog(
            onDismissRequest = { summaryToDelete = null },
            title = { Text("월별 합산 내역 삭제", fontWeight = FontWeight.Bold) },
            text = {
                Text("'${target.filterName}'의 ${target.periodLabel} 합산 내역을 삭제하시겠습니까?\n삭제된 내역은 복구할 수 없습니다.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        summaryToDelete = null
                        viewModel.deleteMonthlySummary(target.filterId, target.periodLabel, target.id)
                        Toast.makeText(context, "${target.periodLabel} 내역이 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { summaryToDelete = null }) {
                    Text("취소")
                }
            }
        )
    }

    // Dialog: Delete all monthly entries for a filter
    if (filterGroupToDelete != null) {
        val target = filterGroupToDelete!!
        AlertDialog(
            onDismissRequest = { filterGroupToDelete = null },
            title = { Text("필터 합산 내역 전체 삭제", fontWeight = FontWeight.Bold) },
            text = {
                Text("'${target.filterName}'의 모든 월간 합산 내역을 삭제하시겠습니까?\n(필터 설정은 유지되며, 앞으로 수신되는 내역은 계속 합산됩니다.)")
            },
            confirmButton = {
                Button(
                    onClick = {
                        filterGroupToDelete = null
                        viewModel.deleteAllMonthlySummariesForFilter(target.filterId)
                        Toast.makeText(context, "'${target.filterName}'의 모든 합산 내역이 초기화되었습니다.", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("전체 삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { filterGroupToDelete = null }) {
                    Text("취소")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("월간 금액합산 확인") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (filterGroups.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "금액합산 기능이 켜진 필터가 없습니다.",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.padding(top = 4.dp))
                Text(
                    text = "필터 설정에서 '금액합산 기능'을 활성화해 보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filterGroups, key = { it.filterId }) { group ->
                    FilterGroupCard(
                        group = group,
                        currentPeriodLabel = currentPeriodLabelByFilterId[group.filterId],
                        isExpanded = expandedFilters[group.filterId] == true,
                        onToggle = {
                            expandedFilters[group.filterId] = expandedFilters[group.filterId] != true
                        },
                        expandedYears = expandedYears,
                        onToggleYear = { yearKey ->
                            expandedYears[yearKey] = expandedYears[yearKey] != true
                        },
                        onDeleteAllForFilter = {
                            filterGroupToDelete = group
                        },
                        onDeleteMonth = { monthEntry ->
                            summaryToDelete = monthEntry
                        },
                        onMonthClick = { monthEntry ->
                            monthToShow = monthEntry
                        },
                        onEditMonth = { monthEntry ->
                            monthToEdit = monthEntry
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterGroupCard(
    group: FilterGroup,
    currentPeriodLabel: String?,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    expandedYears: Map<String, Boolean>,
    onToggleYear: (String) -> Unit,
    onDeleteAllForFilter: () -> Unit,
    onDeleteMonth: (MonthlySummaryEntry) -> Unit,
    onMonthClick: (MonthlySummaryEntry) -> Unit,
    onEditMonth: (MonthlySummaryEntry) -> Unit
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.KOREA) }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.filterName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "누적 합계: ${numberFormat.format(group.totalAmount)}원",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onDeleteAllForFilter,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "전체 내역 삭제",
                            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    group.years.forEach { year ->
                        val yearKey = "${group.filterId}-${year.yearLabel}"
                        val isYearExpanded = expandedYears[yearKey] == true

                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleYear(yearKey) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${year.yearLabel}년",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${numberFormat.format(year.totalAmount)}원",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (isYearExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        AnimatedVisibility(visible = isYearExpanded) {
                            Column(modifier = Modifier.padding(top = 4.dp, start = 8.dp)) {
                                year.months.forEach { month ->
                                    val isCurrent = month.periodLabel == currentPeriodLabel

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onMonthClick(month) }
                                            .padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isCurrent) {
                                                "${month.periodLabel} (집계중)"
                                            } else {
                                                "${month.periodLabel} (집계완료)"
                                            },
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 13.5.sp,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                            ),
                                            color = if (isCurrent) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "${numberFormat.format(month.totalAmount)}원",
                                                style = MaterialTheme.typography.bodyMedium.copy(
                                                    fontSize = 13.5.sp,
                                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                                )
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            IconButton(
                                                onClick = { onEditMonth(month) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = "월별 합계 수정",
                                                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = { onDeleteMonth(month) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "월별 내역 삭제",
                                                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

