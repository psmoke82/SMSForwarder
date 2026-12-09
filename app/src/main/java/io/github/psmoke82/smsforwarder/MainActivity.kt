package io.github.psmoke82.smsforwarder

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import io.github.psmoke82.smsforwarder.service.HoldNotifications
import io.github.psmoke82.smsforwarder.ui.MainViewModel
import io.github.psmoke82.smsforwarder.ui.navigation.NavGraph
import io.github.psmoke82.smsforwarder.ui.theme.SMSForwarderTheme
import io.github.psmoke82.smsforwarder.ui.navigation.Screen
import io.github.psmoke82.smsforwarder.widget.WidgetNavKeys

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        var allGranted = true
        permissions.forEach { (permission, isGranted) ->
            Log.d("MainActivity", "Permission $permission granted: $isGranted")
            if (!isGranted && (permission == Manifest.permission.SEND_SMS || permission == Manifest.permission.RECEIVE_SMS)) {
                allGranted = false
            }
        }
        if (!allGranted) {
            Toast.makeText(
                this,
                "SMS 권한이 허용되지 않았습니다. 포워딩을 위해 앱 설정에서 SMS 권한을 허용해 주세요.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Request required runtime permissions immediately on app launch
        requestRequiredPermissions(forceOpenSettingsIfDenied = false)

        val startRoute = resolveWidgetStartRoute(intent)
        if (intent.getBooleanExtra(HoldNotifications.EXTRA_OPEN_HELD, false)) mainViewModel.requestOpenHeld()

        setContent {
            SMSForwarderTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NavGraph(viewModel = mainViewModel, startRoute = startRoute)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(HoldNotifications.EXTRA_OPEN_HELD, false)) mainViewModel.requestOpenHeld()
    }

    /** Maps a widget-tap launch Intent (see [WidgetNavKeys]) to a nav route, or null for a normal app launch. */
    private fun resolveWidgetStartRoute(intent: Intent): String? {
        return when (intent.getStringExtra(WidgetNavKeys.EXTRA_TARGET)) {
            WidgetNavKeys.TARGET_LOG_LIST ->
                Screen.LogList.createRoute(
                    intent.getStringExtra(WidgetNavKeys.EXTRA_FILTER_NAME)
                )
            WidgetNavKeys.TARGET_MONTHLY_SUMMARY ->
                Screen.MonthlySummary.createRoute(
                    intent.getLongExtra(WidgetNavKeys.EXTRA_FILTER_ID, 0L)
                )
            else -> null
        }
    }

    fun requestRequiredPermissions(forceOpenSettingsIfDenied: Boolean = true) {
        try {
            val permissionsToRequest = mutableListOf<String>()

            if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.SEND_SMS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.RECEIVE_SMS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_SMS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_CONTACTS)
            }
            // Android 17+ SmsManager.divideMessage() 내부 getGroupIdLevel1() 호출에 필요
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_PHONE_STATE)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            if (permissionsToRequest.isNotEmpty()) {
                permissionLauncher.launch(permissionsToRequest.toTypedArray())
            } else {
                if (forceOpenSettingsIfDenied) {
                    Toast.makeText(this, "모든 SMS 런타임 권한이 이미 허용되어 있습니다.", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error requesting permissions", e)
            if (forceOpenSettingsIfDenied) {
                openAppSettings()
            }
        }
    }

    fun openAppSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("MainActivity", "Error opening app settings", e)
        }
    }
}