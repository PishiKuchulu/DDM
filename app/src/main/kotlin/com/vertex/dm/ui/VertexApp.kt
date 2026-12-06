package com.vertex.dm.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vertex.dm.R
import com.vertex.dm.core.common.update.AppUpdateController
import com.vertex.dm.navigation.VertexNavHost
import com.vertex.dm.navigation.Routes

/** App shell. Root tabs are persistent; secondary flows intentionally hide them. */
@Composable
fun VertexApp(
    startRoute: String?,
    startDownloadId: Long,
    startUrl: String?,
    updateController: AppUpdateController,
    onConsumedStart: () -> Unit,
) {
    val navController = rememberNavController()
    val updateState by updateController.state.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route.orEmpty()
    val isRoot = route == Routes.HOME || route == Routes.FILES || route == Routes.BROWSER || route == Routes.SETTINGS

    Scaffold(
        // 1.12.9: the shell FAB was FabPosition.Center, docked over the
        // middle of the bottom nav and overlapping Home's Extended FAB and
        // list content. It now sits at End; Home's Extended FAB sits at
        // Start (see HomeScreen), so both "Add download" entries stay
        // available and neither covers the other, the nav, or content.
        floatingActionButtonPosition = FabPosition.End,
        bottomBar = {
            if (isRoot) {
                NavigationBar(
                    tonalElevation = 0.dp,
                    modifier = Modifier.height(72.dp),
                ) {
                    bottomItems().forEach { item ->
                        val selected = backStackEntry?.destination?.hierarchy?.any { it.route == item.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes), modifier = Modifier.size(22.dp)) },
                            label = { Text(stringResource(item.labelRes)) },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (isRoot) {
                FloatingActionButton(
                    onClick = { navController.navigate(Routes.add()) },
                    shape = androidx.compose.foundation.shape.CircleShape,
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.shortcut_add_download))
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            VertexNavHost(
                navController = navController,
                startRoute = startRoute,
                startDownloadId = startDownloadId,
                startUrl = startUrl,
                onConsumedStart = onConsumedStart,
            )
        }
        // Shared with Settings → Update: the dialog appears for an
        // available update (auto-check or manual) and for a manual-check
        // failure; it never appears for Idle/Checking/UpToDate.
        if (updateState is AppUpdateController.State.Available ||
            updateState is AppUpdateController.State.Downloading ||
            updateState is AppUpdateController.State.Downloaded ||
            updateState is AppUpdateController.State.Failed
        ) {
            AppUpdateDialog(
                controller = updateController,
                onDismiss = { updateController.dismiss() },
            )
        }
    }
}

private data class BottomItem(
    val route: String,
    val labelRes: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

private fun bottomItems() = listOf(
    BottomItem(Routes.HOME, R.string.tab_home, Icons.Outlined.Home),
    BottomItem(Routes.FILES, R.string.tab_files, Icons.Outlined.Folder),
    BottomItem(Routes.BROWSER, R.string.tab_browser, Icons.Outlined.Language),
    BottomItem(Routes.SETTINGS, R.string.tab_settings, Icons.Outlined.Settings),
)
