package io.github.psmoke82.smsforwarder.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import io.github.psmoke82.smsforwarder.domain.parser.MerchantExtractor
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Held messages (kept back while forwarding was off), oldest first, all checked by default.
 * Rows show two short lines (time·filter, amount·merchant); tapping one expands the full text.
 * Unchecked ones are settled as "not sent" when the user confirms; amounts stay summed either way.
 */
@Composable
fun HeldMessagesDialog(
    held: List<ForwardLog>,
    onSend: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf(held.map { it.id }.toSet()) }
    var known by remember { mutableStateOf(held.map { it.id }.toSet()) }
    // A message that arrives while the dialog is open joins checked, like the rest.
    LaunchedEffect(held) {
        val ids = held.map { it.id }.toSet()
        selected = (selected intersect ids) + (ids - known)
        known = ids
    }
    var expanded by remember { mutableStateOf(emptySet<Long>()) }
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.KOREA) }
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.KOREA) }
    val count = selected.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("보류된 문자 ${held.size}건", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "체크한 문자만 받은 순서대로 보냅니다. 내용과 합계는 받은 시점 그대로이고, 체크를 풀어도 합계에서 빠지지 않습니다. 항목을 누르면 보낼 문자 전체가 보입니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.padding(top = 8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(held, key = { it.id }) { log ->
                        val checked = log.id in selected
                        val isExpanded = log.id in expanded
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expanded = if (isExpanded) expanded - log.id else expanded + log.id
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    selected = if (on) selected + log.id else selected - log.id
                                }
                            )
                            Spacer(Modifier.width(4.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.weight(1f).padding(top = 4.dp)
                            ) {
                                Text(
                                    "${timeFormat.format(Date(log.timestamp))} · ${log.filterName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    summaryLine(log, numberFormat),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isExpanded) {
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                    ) {
                                        Text(
                                            log.parsedMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (isExpanded) "접기" else "전체 문자 보기",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 12.dp).size(20.dp)
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(selected) }) {
                Text(if (count == 0) "모두 보내지 않기" else "선택 ${count}건 보내기")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("나중에") }
        }
    )
}

/** Amount and merchant when an amount was read, otherwise the first line of the message to send. */
private fun summaryLine(log: ForwardLog, numberFormat: NumberFormat): String {
    if (log.extractedAmountKRW != 0L) {
        val merchant = MerchantExtractor.extract(log.rawBody)
        val amount = "${numberFormat.format(log.extractedAmountKRW)}원"
        return if (merchant.isNotBlank()) "$amount · $merchant" else amount
    }
    return log.parsedMessage.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: log.parsedMessage
}
