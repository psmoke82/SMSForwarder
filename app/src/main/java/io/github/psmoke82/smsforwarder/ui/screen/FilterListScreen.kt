package io.github.psmoke82.smsforwarder.ui.screen

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.psmoke82.smsforwarder.data.repository.ExecutionMode
import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.findActivity
import io.github.psmoke82.smsforwarder.ui.MainViewModel
import io.github.psmoke82.smsforwarder.ui.components.FilterDetailDialog
import io.github.psmoke82.smsforwarder.ui.components.HeldMessagesDialog
import io.github.psmoke82.smsforwarder.utils.ContactUtils
import kotlinx.coroutines.delay
import io.github.psmoke82.smsforwarder.MainActivity
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import io.github.psmoke82.smsforwarder.ui.components.PermissionGuideDialog

class DragDropListState(
    val lazyListState: LazyListState,
    private val onMove: (Int, Int) -> Unit
) {
    var draggingItemIndex by mutableStateOf<Int?>(null)
        private set

    internal var draggingItemDraggedDelta by mutableFloatStateOf(0f)
        private set

    private val draggingItemLayoutInfo: LazyListItemInfo?
        get() = lazyListState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index == draggingItemIndex }

    internal val elementDisplacement: Float?
        get() = draggingItemIndex?.let {
            draggingItemDraggedDelta
        }

    fun onDragStart(filterId: Long, currentFilters: List<Filter>) {
        val filterIndex = currentFilters.indexOfFirst { it.id == filterId }
        if (filterIndex >= 0) {
            draggingItemIndex = filterIndex + 2 // Skip 2 header items (Service card, Header title)
            draggingItemDraggedDelta = 0f
        }
    }

    fun onDragInterrupted() {
        draggingItemIndex = null
        draggingItemDraggedDelta = 0f
    }

    fun onDrag(dragAmount: Offset) {
        draggingItemDraggedDelta += dragAmount.y

        val draggingInfo = draggingItemLayoutInfo ?: return
        val currentCenter = draggingInfo.offset + (draggingInfo.size / 2) + draggingItemDraggedDelta

        val targetItem = lazyListState.layoutInfo.visibleItemsInfo.find { item ->
            item.index >= 2 && // Skip header cards (0: Service card, 1: Header title)
                    currentCenter.toInt() in item.offset..(item.offset + item.size) &&
                    draggingInfo.index != item.index
        }

        if (targetItem != null) {
            val fromFilterIdx = draggingInfo.index - 2
            val toFilterIdx = targetItem.index - 2
            if (fromFilterIdx >= 0 && toFilterIdx >= 0) {
                // Adjust dragging delta so item stays perfectly anchored under finger
                draggingItemDraggedDelta += (draggingInfo.offset - targetItem.offset)
                draggingItemIndex = targetItem.index
                onMove(fromFilterIdx, toFilterIdx)
            }
        }
    }

    fun checkForOverScroll(): Float {
        val draggingInfo = draggingItemLayoutInfo ?: return 0f
        val startOffset = draggingInfo.offset + draggingItemDraggedDelta
        val endOffset = startOffset + draggingInfo.size

        return when {
            draggingItemDraggedDelta > 0 -> {
                (endOffset - (lazyListState.layoutInfo.viewportEndOffset - 100)).coerceAtLeast(0f)
            }
            draggingItemDraggedDelta < 0 -> {
                (startOffset - (lazyListState.layoutInfo.viewportStartOffset + 100)).coerceAtMost(0f)
            }
            else -> 0f
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterListScreen(
    viewModel: MainViewModel,
    onOpenDrawer: () -> Unit,
    onAddFilter: () -> Unit,
    onEditFilter: (Long) -> Unit,
    onNavigateToLogs: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val filters by viewModel.filters.collectAsState()
    val executionMode by viewModel.executionMode.collectAsState()
    val forwardingEnabled by viewModel.forwardingEnabled.collectAsState()
    val heldLogs by viewModel.heldLogs.collectAsState()
    var showHeldDialog by remember { mutableStateOf(false) }
    val isRoaming by viewModel.isRoaming.collectAsState()
    val holdWhileRoaming by viewModel.holdWhileRoaming.collectAsState()
    val openHeldRequest by viewModel.openHeldRequest.collectAsState()
    val roamingHold = holdWhileRoaming && isRoaming
    LaunchedEffect(openHeldRequest) {
        if (openHeldRequest) {
            showHeldDialog = true
            viewModel.consumeOpenHeld()
        }
    }
    val screenLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(screenLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) viewModel.refreshRoaming()
        }
        screenLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { screenLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var selectedDetailFilter by remember { mutableStateOf<Filter?>(null) }
    var filterToDelete by remember { mutableStateOf<Filter?>(null) }
    var showPermissionGuideDialog by remember { mutableStateOf(true) }

    var filterList by remember { mutableStateOf(filters) }

    val lazyListState = rememberLazyListState()

    val dragDropState = remember(lazyListState) {
        DragDropListState(
            lazyListState = lazyListState,
            onMove = { from, to ->
                if (from in filterList.indices && to in filterList.indices) {
                    val mutable = filterList.toMutableList()
                    val item = mutable.removeAt(from)
                    mutable.add(to, item)
                    filterList = mutable
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        )
    }

    // Auto-scroll when dragging near viewport edges
    LaunchedEffect(dragDropState.draggingItemIndex) {
        while (dragDropState.draggingItemIndex != null) {
            val overScroll = dragDropState.checkForOverScroll()
            if (overScroll != 0f) {
                lazyListState.scrollBy(overScroll / 3f)
            }
            delay(16L)
        }
    }

    LaunchedEffect(filters) {
        if (dragDropState.draggingItemIndex == null) {
            filterList = filters
        }
    }

    val hasSmsPermission = viewModel.hasSmsPermissions()
    val isListenerEnabled = viewModel.isNotificationListenerEnabled()
    val isFullyReady = hasSmsPermission && isListenerEnabled

    if (!isFullyReady && showPermissionGuideDialog) {
        PermissionGuideDialog(
            hasSmsPermission = hasSmsPermission,
            isListenerEnabled = isListenerEnabled,
            onDismiss = { showPermissionGuideDialog = false }
        )
    }

    if (selectedDetailFilter != null) {
        val targetFilter = selectedDetailFilter!!
        FilterDetailDialog(
            filter = targetFilter,
            onDismiss = { selectedDetailFilter = null },
            onEdit = {
                selectedDetailFilter = null
                onEditFilter(targetFilter.id)
            }
        )
    }

    if (filterToDelete != null) {
        AlertDialog(
            onDismissRequest = { filterToDelete = null },
            title = { Text("필터 삭제 확인", fontWeight = FontWeight.Bold) },
            text = { Text("'${filterToDelete!!.name}' 필터를 정말 삭제하시겠습니까?\n삭제된 필터는 복구할 수 없습니다.") },
            confirmButton = {
                Button(
                    onClick = {
                        val target = filterToDelete
                        filterToDelete = null
                        if (target != null) {
                            viewModel.deleteFilter(target)
                            Toast.makeText(context, "'${target.name}' 필터가 삭제되었습니다.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("삭제")
                }
            },
            dismissButton = {
                TextButton(onClick = { filterToDelete = null }) {
                    Text("취소")
                }
            }
        )
    }

    if (showHeldDialog && heldLogs.isNotEmpty()) {
        HeldMessagesDialog(
            held = heldLogs,
            onSend = { ids ->
                showHeldDialog = false
                viewModel.resendHeld(ids) { r ->
                    val parts = mutableListOf<String>()
                    if (r.sent > 0 || (r.failed == 0 && r.discarded == 0)) parts += "보류 문자 ${r.sent}건 전송"
                    if (r.failed > 0) parts += "실패 ${r.failed}건"
                    if (r.discarded > 0) parts += "보내지 않음 ${r.discarded}건"
                    Toast.makeText(context, parts.joinToString(", "), Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showHeldDialog = false }
        )
    }

    Scaffold(
        topBar = {
            Column {
            TopAppBar(
                title = { Text("SMSForwarder") },
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Open Drawer Menu"
                        )
                    }
                },
                actions = {
                    Text("포워딩", style = MaterialTheme.typography.labelMedium)
                    Spacer(modifier = Modifier.width(6.dp))
                    Switch(
                        checked = forwardingEnabled,
                        onCheckedChange = { on ->
                            viewModel.setForwardingEnabled(on)
                            if (on && heldLogs.isNotEmpty()) showHeldDialog = true
                        }
                    )
                    IconButton(onClick = onAddFilter) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add Filter"
                        )
                    }
                }
            )
                if (!forwardingEnabled || roamingHold || heldLogs.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clickable(enabled = heldLogs.isNotEmpty()) { showHeldDialog = true },
                        colors = CardDefaults.cardColors(
                            containerColor = if (forwardingEnabled && !roamingHold) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = when {
                                !forwardingEnabled -> "포워딩 꺼짐 · 문자는 보내지 않고 보류함에 쌓입니다 (보류 ${heldLogs.size}건)"
                                roamingHold -> "해외 로밍 중 · 문자는 보내지 않고 보류함에 쌓입니다 (보류 ${heldLogs.size}건)"
                                else -> "보류된 문자 ${heldLogs.size}건 · 눌러서 확인"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (forwardingEnabled && !roamingHold) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Service Status Card (Index 0)
            item {
                var refreshTrigger by remember { mutableStateOf(0) }
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

                androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            refreshTrigger++
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                // Trigger recalculation on lifecycle resume
                val isListenerEnabled = remember(refreshTrigger) { viewModel.isNotificationListenerEnabled() }
                val hasSmsPermission = remember(refreshTrigger) { viewModel.hasSmsPermissions() }
                val isForeground = executionMode == ExecutionMode.FOREGROUND
                val isFullyReady = isListenerEnabled && hasSmsPermission

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isFullyReady)
                            MaterialTheme.colorScheme.surfaceVariant
                        else
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    tint = if (isFullyReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (!hasSmsPermission) {
                                        "SMS 필수 런타임 권한 필요!"
                                    } else if (!isListenerEnabled) {
                                        "알림 접근 권한 필요!"
                                    } else if (isForeground) {
                                        "포그라운드 서비스 동작 중"
                                    } else {
                                        "백그라운드 서비스 동작 중"
                                    },
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (isFullyReady) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                                )
                            }

                            if (isFullyReady) {
                                Surface(
                                    shape = MaterialTheme.shapes.extraSmall,
                                    color = if (isForeground) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = if (isForeground) "포그라운드 모드" else "백그라운드 모드",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        color = if (isForeground) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = if (!hasSmsPermission) {
                                "문자 수신 및 자동 발송을 처리하려면 SMS 런타임 권한(SMS 수신/발송)이 필수입니다."
                            } else if (!isListenerEnabled) {
                                "다른 앱 알림을 캐치하려면 '알림 접근 허용' 설정이 필요합니다."
                            } else if (isForeground) {
                                "상단바 고정 알림을 유지하여 OS의 수면/종료 없이 높은 우선순위로 알림을 감지합니다."
                            } else {
                                "상단바 알림 없이 백그라운드 리스너로 알림을 감지하여 SMS를 자동 전달합니다."
                            },
                            style = MaterialTheme.typography.bodySmall
                        )

                        if (!hasSmsPermission) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    showPermissionGuideDialog = true
                                    val activity = context.findActivity() as? MainActivity
                                    if (activity != null) {
                                        activity.requestRequiredPermissions(forceOpenSettingsIfDenied = true)
                                        activity.openAppSettings()
                                    } else {
                                        try {
                                            val intent = Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                android.net.Uri.fromParts("package", context.packageName, null)
                                            )
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("SMS 권한 허용하기")
                            }
                        } else if (!isListenerEnabled) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    context.startActivity(intent)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(imageVector = Icons.Default.Settings, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("알림 접근 권한 설정 바로가기")
                            }
                        }
                    }
                }
            }

            // Section Header (Index 1)
            item {
                Text(
                    text = "포워딩 필터 목록 (${filterList.size}개)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            if (filterList.isEmpty()) {
                item {
                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "등록된 필터가 없습니다.",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "우측 하단 '+' 버튼을 눌러 새 필터를 추가해 보세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(filterList, key = { _, item -> item.id }) { index, filter ->
                    val lazyIndex = index + 2
                    val isDragging = dragDropState.draggingItemIndex == lazyIndex

                    FilterItemCard(
                        filter = filter,
                        isDragging = isDragging,
                        draggingOffset = if (isDragging) dragDropState.elementDisplacement ?: 0f else 0f,
                        onClickDetail = { selectedDetailFilter = filter },
                        onToggle = { newActive -> viewModel.toggleFilterActive(filter, newActive) },
                        onEdit = { onEditFilter(filter.id) },
                        onDelete = { filterToDelete = filter },
                        onDragStart = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragDropState.onDragStart(filter.id, filterList)
                        },
                        onDrag = { dragOffset ->
                            dragDropState.onDrag(dragOffset)
                        },
                        onDragEnd = {
                            dragDropState.onDragInterrupted()
                            viewModel.updateFilterOrders(filterList)
                        },
                        onDragCancel = {
                            dragDropState.onDragInterrupted()
                            filterList = filters
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun FilterItemCard(
    filter: Filter,
    isDragging: Boolean = false,
    draggingOffset: Float = 0f,
    onClickDetail: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit = {},
    onDrag: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {}
) {
    val context = LocalContext.current
    val formattedRecipient = remember(filter.recipientPhoneNumber) {
        ContactUtils.getFormattedNumberWithContact(context, filter.recipientPhoneNumber)
    }

    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragCancel by rememberUpdatedState(onDragCancel)

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 2f else 0f)
            .graphicsLayer {
                if (isDragging) {
                    translationY = draggingOffset
                    scaleX = 1.03f
                    scaleY = 1.03f
                    shadowElevation = 10.dp.toPx()
                }
            }
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Reorder Drag Handle
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = "Reorder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .size(28.dp)
                            .padding(end = 4.dp)
                            .pointerInput(filter.id) {
                                detectDragGestures(
                                    onDragStart = { currentOnDragStart() },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        currentOnDrag(dragAmount)
                                    },
                                    onDragEnd = { currentOnDragEnd() },
                                    onDragCancel = { currentOnDragCancel() }
                                )
                            }
                    )

                    Spacer(modifier = Modifier.width(4.dp))

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onClickDetail() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = filter.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Switch(
                    checked = filter.isActive,
                    onCheckedChange = { onToggle(it) },
                    modifier = Modifier.height(28.dp)
                )
            }

            if (filter.isSummationEnabled) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 32.dp)
                        .clickable { onClickDetail() }
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        // 뱃지는 항상 "오늘 날짜 기준 이번 달"을 보여준다 — 아직 그 달에 매칭
                        // 문자가 안 와서 filter.monthlyTotal이 지난달 값을 들고 있는 중이면
                        // (라이브 값이 붙어있는 이벤트 기준 기간과 오늘 날짜 기준 기간이 다르면)
                        // 0원으로 표시한다. 지난달까지의 실제 값은 월별 금액합산 화면에서 확인 가능.
                        val (monthlyPeriodLabel, monthlyDisplayAmount) = remember(
                            filter.lastMonthlyResetTime,
                            filter.monthlyTotal,
                            filter.startDayType,
                            filter.startDayValue,
                            filter.startMonthOffset
                        ) {
                            val engine = SummationPeriodEngine
                            val todayCal = java.util.Calendar.getInstance().apply {
                                set(java.util.Calendar.HOUR_OF_DAY, 0)
                                set(java.util.Calendar.MINUTE, 0)
                                set(java.util.Calendar.SECOND, 0)
                                set(java.util.Calendar.MILLISECOND, 0)
                            }
                            val todayCycleStart = engine.getMonthlyCycleStartTimestamp(todayCal, filter)
                            val todayLabel = java.text.SimpleDateFormat("yy.MM", java.util.Locale.KOREA).format(java.util.Date(todayCycleStart))
                            val liveLabel = engine.getMonthlyPeriodLabel(filter)
                            val amount = if (todayLabel == liveLabel) filter.monthlyTotal else 0L
                            todayLabel to amount
                        }
                        Text(
                            text = "${monthlyPeriodLabel}월 ${java.text.NumberFormat.getNumberInstance(java.util.Locale.KOREA).format(monthlyDisplayAmount)}원",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "수신 번호: $formattedRecipient",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onClickDetail() }
                )

                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(imageVector = Icons.Default.Edit, contentDescription = "Edit", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
