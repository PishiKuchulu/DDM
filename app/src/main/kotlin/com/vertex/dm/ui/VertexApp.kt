package com.vertex.dm.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vertex.dm.R
import com.vertex.dm.navigation.Routes
import com.vertex.dm.navigation.VertexNavHost

/**
 * Adaptive app shell:
 * - Compact screens (< 600dp): bottom [NavigationBar] on root tabs (no duplicate FAB;
 *   [HomeScreen] owns the single Add Download FAB).
 * - Expanded / tablet / landscape screens (>= 600dp): start-edge [NavigationRail]
 *   with a quick-add FAB header for thumb/keyboard reachability.
 */
@Composable
fun VertexApp(
    startRoute: String?,
    startDownloadId: Long,
    startUrl: String?,
    startTorrentUri: String? = null,
    startBulkText: String? = null,
    onConsumedStart: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route.orEmpty()
    val isRoot = route == Routes.HOME || route == Routes.FILES || route == Routes.BROWSER || route == Routes.SETTINGS
    val items = bottomItems()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail && isRoot) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    header = {
                        FloatingActionButton(
                            onClick = { navController.navigate(Routes.add()) },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.shortcut_add_download))
                        }
                    },
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    items.forEach { item ->
                        val selected = backStackEntry?.destination?.hierarchy?.any { it.route == item.route } == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes)) },
                            label = { Text(stringResource(item.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        )
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    VertexNavHost(
                        navController = navController,
                        startRoute = startRoute,
                        startDownloadId = startDownloadId,
                        startUrl = startUrl,
                        startTorrentUri = startTorrentUri,
                        startBulkText = startBulkText,
                        onConsumedStart = onConsumedStart,
                    )
                }
            }
        } else {
            Scaffold(
                bottomBar = {
                    if (isRoot) {
                        NavigationBar(tonalElevation = 0.dp) {
                            items.forEach { item ->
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
                                    icon = { Icon(item.icon, contentDescription = stringResource(item.labelRes)) },
                                    label = { Text(stringResource(item.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    ),
                                )
                            }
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
                        startTorrentUri = startTorrentUri,
                        startBulkText = startBulkText,
                        onConsumedStart = onConsumedStart,
                    )
                }
            }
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
