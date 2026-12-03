package io.github.psmoke82.smsforwarder.ui.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.psmoke82.smsforwarder.BuildConfig
import io.github.psmoke82.smsforwarder.ui.MainViewModel
import io.github.psmoke82.smsforwarder.ui.screen.BackupRestoreScreen
import io.github.psmoke82.smsforwarder.ui.screen.ExecutionModeScreen
import io.github.psmoke82.smsforwarder.ui.screen.FilterEditScreen
import io.github.psmoke82.smsforwarder.ui.screen.FilterListScreen
import io.github.psmoke82.smsforwarder.ui.screen.LogListScreen
import io.github.psmoke82.smsforwarder.ui.screen.MonthlySummaryScreen
import kotlinx.coroutines.launch

sealed class Screen(val route: String) {
    object FilterList : Screen("filter_list")
    object FilterEdit : Screen("filter_edit?filterId={filterId}") {
        fun createRoute(filterId: Long = 0L) = "filter_edit?filterId=$filterId"
    }
    object LogList : Screen("log_list?filterName={filterName}") {
        fun createRoute(filterName: String? = null) =
            "log_list" + (filterName?.let { "?filterName=${Uri.encode(it)}" } ?: "")
    }
    object MonthlySummary : Screen("monthly_summary?filterId={filterId}") {
        fun createRoute(filterId: Long = 0L) = "monthly_summary?filterId=$filterId"
    }
    object ExecutionMode : Screen("execution_mode")
    object BackupRestore : Screen("backup_restore")
}

@Composable
fun NavGraph(
    navController: NavHostController = rememberNavController(),
    viewModel: MainViewModel = viewModel(),
    startRoute: String? = null
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    // Compares only the path segment, ignoring query args (e.g. filterName/filterId), so a
    // widget-launched deep link into log_list/monthly_summary still highlights the matching
    // drawer item and isn't treated as "different screen, navigate again" on repeat taps.
    val currentBaseRoute = currentRoute?.substringBefore("?")

    val configuration = LocalConfiguration.current
    val drawerWidth = (configuration.screenWidthDp * 0.825f).dp

    // System Back button closes Drawer first if open
    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    val navigateFromDrawer: (String) -> Unit = { targetRoute ->
        coroutineScope.launch { drawerState.close() }
        if (currentBaseRoute != targetRoute.substringBefore("?")) {
            if (targetRoute == Screen.FilterList.route) {
                navController.navigate(Screen.FilterList.route) {
                    popUpTo(Screen.FilterList.route) { inclusive = false }
                    launchSingleTop = true
                }
            } else {
                navController.navigate(targetRoute) {
                    popUpTo(Screen.FilterList.route) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val safePopBack: () -> Unit = {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        } else {
            navController.navigate(Screen.FilterList.route) {
                popUpTo(Screen.FilterList.route) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = currentRoute == Screen.FilterList.route,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(drawerWidth)
            ) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "SMSForwarder 메뉴",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.FilterList, contentDescription = null) },
                    label = { Text("포워딩 필터 목록") },
                    selected = currentRoute == Screen.FilterList.route,
                    onClick = { navigateFromDrawer(Screen.FilterList.route) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("백그라운드/포그라운드 설정") },
                    selected = currentRoute == Screen.ExecutionMode.route,
                    onClick = { navigateFromDrawer(Screen.ExecutionMode.route) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    label = { Text("포워딩 로그 확인") },
                    selected = currentBaseRoute == Screen.LogList.route.substringBefore("?"),
                    onClick = { navigateFromDrawer(Screen.LogList.createRoute()) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Summarize, contentDescription = null) },
                    label = { Text("월간 금액합산 확인") },
                    selected = currentBaseRoute == Screen.MonthlySummary.route.substringBefore("?"),
                    onClick = { navigateFromDrawer(Screen.MonthlySummary.createRoute()) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.CloudSync, contentDescription = null) },
                    label = { Text("백업 및 복구 기능") },
                    selected = currentRoute == Screen.BackupRestore.route,
                    onClick = { navigateFromDrawer(Screen.BackupRestore.route) },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    // Marks sideloaded test builds so a debug APK is never mistaken for a
                    // release one. Keyed off BuildConfig.DEBUG rather than anything manual,
                    // so it cannot be left switched on by accident when releasing.
                    text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • ${BuildConfig.BUILD_DATE}" +
                        if (BuildConfig.DEBUG) " (*Test ver.${BuildConfig.TEST_STAMP})" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = startRoute ?: Screen.FilterList.route
        ) {
            composable(Screen.FilterList.route) {
                FilterListScreen(
                    viewModel = viewModel,
                    onOpenDrawer = {
                        coroutineScope.launch { drawerState.open() }
                    },
                    onAddFilter = {
                        navController.navigate(Screen.FilterEdit.createRoute(0L))
                    },
                    onEditFilter = { filterId ->
                        navController.navigate(Screen.FilterEdit.createRoute(filterId))
                    },
                    onNavigateToLogs = {
                        navigateFromDrawer(Screen.LogList.createRoute())
                    },
                    onNavigateToSettings = {
                        navigateFromDrawer(Screen.ExecutionMode.route)
                    }
                )
            }

            composable(
                route = Screen.FilterEdit.route,
                arguments = listOf(
                    navArgument("filterId") {
                        type = NavType.LongType
                        defaultValue = 0L
                    }
                )
            ) { backStackEntry ->
                val filterId = backStackEntry.arguments?.getLong("filterId") ?: 0L
                FilterEditScreen(
                    filterId = filterId,
                    viewModel = viewModel,
                    onNavigateBack = safePopBack
                )
            }

            composable(
                route = Screen.LogList.route,
                arguments = listOf(
                    navArgument("filterName") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val filterName = backStackEntry.arguments?.getString("filterName")
                LogListScreen(
                    viewModel = viewModel,
                    initialFilterName = filterName,
                    onNavigateBack = safePopBack
                )
            }

            composable(
                route = Screen.MonthlySummary.route,
                arguments = listOf(
                    navArgument("filterId") {
                        type = NavType.LongType
                        defaultValue = 0L
                    }
                )
            ) { backStackEntry ->
                val filterId = backStackEntry.arguments?.getLong("filterId") ?: 0L
                MonthlySummaryScreen(
                    viewModel = viewModel,
                    initialFilterId = filterId,
                    onNavigateBack = safePopBack
                )
            }

            composable(Screen.ExecutionMode.route) {
                ExecutionModeScreen(
                    viewModel = viewModel,
                    onNavigateBack = safePopBack
                )
            }

            composable(Screen.BackupRestore.route) {
                BackupRestoreScreen(
                    viewModel = viewModel,
                    onNavigateBack = safePopBack
                )
            }
        }
    }
}
