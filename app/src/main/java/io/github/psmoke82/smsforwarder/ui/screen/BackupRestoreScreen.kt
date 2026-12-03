package io.github.psmoke82.smsforwarder.ui.screen

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.psmoke82.smsforwarder.data.backup.AutoBackupSettings
import io.github.psmoke82.smsforwarder.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    viewModel: MainViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    var autoBackupEnabled by remember { mutableStateOf(AutoBackupSettings.isEnabled(context)) }
    var showBackupSettingsGuide by remember { mutableStateOf(false) }

    /** Opens the phone's Google backup screen; falls back to general settings on phones without it. */
    fun openGoogleBackupSettings() {
        val candidates = listOf(
            Intent("com.google.android.gms.backup.ACTION_BACKUP_SETTINGS"),
            Intent(Settings.ACTION_PRIVACY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        val intent = candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
        try {
            if (intent != null) context.startActivity(intent) else Toast.makeText(context, "백업 설정 화면을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "백업 설정 화면을 열 수 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    if (showBackupSettingsGuide) {
        AlertDialog(
            onDismissRequest = { showBackupSettingsGuide = false },
            title = { Text("Google 백업 확인", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "자동 백업은 폰의 Google 백업 기능으로 동작합니다. " +
                        "앱에서는 이 기능이 켜져 있는지 확인할 수 없으니, 설정에서 Google 백업이 켜져 있는지 확인해 주세요."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBackupSettingsGuide = false
                    openGoogleBackupSettings()
                }) { Text("설정 열기") }
            },
            dismissButton = {
                TextButton(onClick = { showBackupSettingsGuide = false }) { Text("나중에") }
            }
        )
    }
    val lastAutoBackupAt = remember { AutoBackupSettings.lastDbBackupAt(context) }

    // SAF File Create Launcher (Export)
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            viewModel.exportLocalBackup(it) { success, message ->
                if (success) {
                    Toast.makeText(context, "백업 파일이 저장되었습니다.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "백업 실패: $message", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // SAF File Open Launcher (Import)
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importLocalBackup(it) { success, message ->
                if (success) {
                    Toast.makeText(context, message ?: "복원 성공", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "복원 실패: $message", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("백업 및 복구") },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // SECTION 1: Local SAF Backup & Restore
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "로컬 파일 백업 및 복구 (.json)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "스마트폰 내 원하는 폴더(다운로드 등)에 필터 데이터를 안전하게 저장하고 불러옵니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { exportLauncher.launch("smsforwarder_backup.json") },
                            modifier = Modifier.weight(1f),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "내보내기 (백업)",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier = Modifier.weight(1f),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                        ) {
                            Icon(imageVector = Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "불러오기 (복구)",
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // SECTION 2: Android system Auto Backup to the phone's Google account
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = autoBackupEnabled,
                                role = Role.Checkbox,
                                onValueChange = { checked ->
                                    autoBackupEnabled = checked
                                    AutoBackupSettings.setEnabled(context, checked)
                                    // Apps cannot read whether the phone's Google backup is on,
                                    // so turning the option on always asks the user to check it.
                                    if (checked) showBackupSettingsGuide = true
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = autoBackupEnabled, onCheckedChange = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "구글 계정 자동 백업 (하루 1회)",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = if (lastAutoBackupAt > 0L) {
                            "마지막 백업: " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(lastAutoBackupAt))
                        } else {
                            "마지막 백업: 아직 없음"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 56.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "폰에 로그인된 구글 계정으로 필터, 금액합산, 실행 기록을 자동 백업합니다. " +
                            "백업할 때마다 그 시점의 최신 데이터가 올라가므로, 필터를 바꾸면 다음 백업에 바로 반영됩니다. " +
                            "앱을 다시 설치하거나 새 폰을 설정할 때 자동으로 복원됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "• 폰 설정의 Google 백업이 켜져 있어야 합니다.\n" +
                            "• 업로드는 시스템이 하루 1회 합니다 (보통 충전 중, Wi-Fi 연결, 미사용 상태).\n" +
                            "• 화면 잠금이 설정된 폰에서만 데이터가 포함됩니다 (종단간 암호화).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = { openGoogleBackupSettings() }) {
                        Text("Google 백업 설정 열기", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
