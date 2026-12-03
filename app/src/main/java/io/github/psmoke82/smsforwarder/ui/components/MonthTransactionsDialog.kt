package io.github.psmoke82.smsforwarder.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog
import io.github.psmoke82.smsforwarder.domain.parser.MerchantExtractor
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TransactionSortKey { DATE, AMOUNT }

private data class TransactionRow(
    val log: ForwardLog,
    val dateLabel: String,
    val merchant: String
)

/**
 * Popup listing each payment summed into one month: "MM/dd - merchant - amount", newest first.
 * Tapping the 날짜 or 금액 header sorts by that column and toggles the direction;
 * tapping a row shows the full original message under it, with a button that leaves the payment
 * out of the totals (or counts it again). Excluded rows stay listed, struck through.
 */
@Composable
fun MonthTransactionsDialog(
    title: String,
    subtitle: String,
    loadTransactions: suspend () -> List<ForwardLog>,
    onToggleExcluded: (log: ForwardLog, onDone: () -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.KOREA) }
    var rows by remember { mutableStateOf<List<TransactionRow>?>(null) }
    var sortKey by remember { mutableStateOf(TransactionSortKey.DATE) }
    var ascending by remember { mutableStateOf(false) }
    val expandedIds = remember { mutableStateMapOf<Long, Boolean>() }
    val listState = rememberLazyListState()
    var reloadCount by remember { mutableIntStateOf(0) }

    // A keyed LazyColumn keeps the previously first row in view after re-sorting; jump to the top instead.
    LaunchedEffect(sortKey, ascending) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(reloadCount) {
        val dateFormat = SimpleDateFormat("MM/dd", Locale.KOREA)
        rows = loadTransactions().map { log ->
            TransactionRow(
                log = log,
                dateLabel = dateFormat.format(Date(log.timestamp)),
                merchant = MerchantExtractor.extract(log.rawBody)
            )
        }
    }

    fun onHeaderClick(key: TransactionSortKey) {
        if (sortKey == key) {
            ascending = !ascending
        } else {
            sortKey = key
            ascending = false
        }
    }

    val sortedRows = remember(rows, sortKey, ascending) {
        val comparator = when (sortKey) {
            TransactionSortKey.DATE ->
                if (ascending) compareBy<TransactionRow> { it.log.timestamp }
                else compareByDescending { it.log.timestamp }
            // Same amounts keep newest first so the order stays stable between taps.
            TransactionSortKey.AMOUNT ->
                (if (ascending) compareBy<TransactionRow> { it.log.extractedAmountKRW }
                else compareByDescending { it.log.extractedAmountKRW })
                    .thenByDescending { it.log.timestamp }
        }
        rows?.sortedWith(comparator)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            val current = sortedRows
            when {
                current == null -> Box(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }

                current.isEmpty() -> Text(
                    "이 기간의 결제 기록이 없습니다.\n\n실행 기록을 지웠거나, 보관 한도(최근 20,000건)를 넘은 기록은 표시되지 않습니다.",
                    style = MaterialTheme.typography.bodyMedium
                )

                else -> Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SortHeader(
                            label = "날짜",
                            active = sortKey == TransactionSortKey.DATE,
                            ascending = ascending,
                            modifier = Modifier.width(56.dp),
                            onClick = { onHeaderClick(TransactionSortKey.DATE) }
                        )
                        Text(
                            "내역",
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SortHeader(
                            label = "금액",
                            active = sortKey == TransactionSortKey.AMOUNT,
                            ascending = ascending,
                            modifier = Modifier.width(96.dp),
                            alignEnd = true,
                            onClick = { onHeaderClick(TransactionSortKey.AMOUNT) }
                        )
                    }
                    HorizontalDivider()
                    LazyColumn(state = listState, modifier = Modifier.heightIn(max = 420.dp)) {
                        items(current, key = { it.log.id }) { row ->
                            val expanded = expandedIds[row.log.id] == true
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedIds[row.log.id] = !expanded }
                                    .padding(vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        row.dateLabel,
                                        modifier = Modifier.width(56.dp),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            row.merchant,
                                            modifier = Modifier.weight(1f, fill = false),
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                            color = if (row.log.isExcludedFromSum) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (row.log.isExcludedFromSum) {
                                            SumExcludedBadge(modifier = Modifier.padding(start = 4.dp))
                                        }
                                    }
                                    Text(
                                        "${numberFormat.format(row.log.extractedAmountKRW)}원",
                                        modifier = Modifier.width(96.dp),
                                        textAlign = TextAlign.End,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            textDecoration = if (row.log.isExcludedFromSum) TextDecoration.LineThrough else null
                                        ),
                                        color = when {
                                            row.log.isExcludedFromSum -> MaterialTheme.colorScheme.outline
                                            row.log.extractedAmountKRW < 0 -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                                if (expanded) {
                                    Text(
                                        row.log.rawBody.trim(),
                                        modifier = Modifier.padding(start = 56.dp, top = 4.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (row.log.isDuplicate) {
                                        Text(
                                            "같은 알림이 다시 들어와 자동으로 합산에서 제외된 기록입니다.",
                                            modifier = Modifier.padding(start = 56.dp, top = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    TextButton(
                                        onClick = { onToggleExcluded(row.log) { reloadCount++ } },
                                        modifier = Modifier.padding(start = 48.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            if (row.log.isExcludedFromSum) "합산 제외 취소 (다시 합산)" else "합산에서 제외",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val excludedCount = current.count { it.log.isExcludedFromSum }
                        Text(
                            if (excludedCount > 0) "${current.size}건 (제외 ${excludedCount}건)" else "${current.size}건",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "목록 합계 ${numberFormat.format(current.filterNot { it.log.isExcludedFromSum }.sumOf { it.log.extractedAmountKRW })}원",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
private fun SortHeader(
    label: String,
    active: Boolean,
    ascending: Boolean,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    onClick: () -> Unit
) {
    val arrow = when {
        !active -> ""
        ascending -> " ▲"
        else -> " ▼"
    }
    Text(
        text = label + arrow,
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    )
}
