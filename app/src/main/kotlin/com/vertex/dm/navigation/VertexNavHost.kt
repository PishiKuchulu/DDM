package com.vertex.dm.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.vertex.dm.about.AboutScreen
import com.vertex.dm.feature.adddownload.AddDownloadScreen
import com.vertex.dm.feature.browser.BrowserScreen
import com.vertex.dm.feature.details.DownloadDetailsScreen
import com.vertex.dm.feature.files.FilesScreen
import com.vertex.dm.feature.home.HomeScreen
import com.vertex.dm.feature.settings.SettingsScreen
import com.vertex.dm.onboarding.OnboardingScreen
import com.vertex.dm.onboarding.OnboardingViewModel

/**
 * App navigation graph. Onboarding is the conditional start destination until
 * the user completes (or skips) first launch.
 */
@Composable
fun VertexNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startRoute: String?,
    startDownloadId: Long,
    startUrl: String?,
    startTorrentUri: String? = null,
    startBulkText: String? = null,
    onConsumedStart: () -> Unit,
    onboardingViewModel: OnboardingViewModel = hiltViewModel(),
) {
    val onboardingState by onboardingViewModel.state.collectAsStateWithLifecycle()
    val showOnboarding = !onboardingState.completed && startRoute == null

    NavHost(
        navController = navController,
        startDestination = if (showOnboarding) Routes.ONBOARDING else Routes.HOME,
        modifier = modifier,
    ) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                },
            )
        }

        composable(Routes.HOME) {
            HomeScreen(
                onAddDownload = { navController.navigate(Routes.add()) },
                onOpenDetails = { id -> navController.navigate(Routes.details(id)) },
            )
        }

        composable(Routes.FILES) {
            FilesScreen()
        }

        composable(Routes.BROWSER) {
            BrowserScreen(
                onCatchDownload = { url ->
                    navController.navigate(Routes.add(url = url))
                },
                onCatchBulkDownloads = { urls ->
                    navController.navigate(Routes.add(bulkText = urls.joinToString("\n")))
                },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onAbout = { navController.navigate(Routes.ABOUT) })
        }

        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.ADD,
            arguments = listOf(
                navArgument("url") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("torrentUri") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("bulkText") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            val url = entry.arguments?.getString("url")?.takeIf { it.isNotBlank() }
            val torrentUri = entry.arguments?.getString("torrentUri")?.takeIf { it.isNotBlank() }
            val bulkText = entry.arguments?.getString("bulkText")?.takeIf { it.isNotBlank() }
            AddDownloadScreen(
                initialUrl = url,
                initialTorrentUri = torrentUri,
                initialBulkText = bulkText,
                onDone = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.DETAILS,
            arguments = listOf(
                navArgument("downloadId") { type = NavType.LongType },
            ),
        ) {
            DownloadDetailsScreen(onBack = { navController.popBackStack() })
        }
    }

    DeepLinkHandler(
        startRoute = startRoute,
        startDownloadId = startDownloadId,
        startUrl = startUrl,
        startTorrentUri = startTorrentUri,
        startBulkText = startBulkText,
        navController = navController,
        onConsumedStart = onConsumedStart,
    )
}

@Composable
private fun DeepLinkHandler(
    startRoute: String?,
    startDownloadId: Long,
    startUrl: String?,
    startTorrentUri: String?,
    startBulkText: String?,
    navController: NavHostController,
    onConsumedStart: () -> Unit,
) {
    LaunchedEffect(startRoute, startDownloadId, startUrl, startTorrentUri, startBulkText) {
        if (startRoute == null) return@LaunchedEffect
        when (startRoute) {
            "home" -> navController.navigate(Routes.HOME) { launchSingleTop = true }
            "add" -> navController.navigate(
                Routes.add(url = startUrl, torrentUri = startTorrentUri, bulkText = startBulkText),
            )
            "details" -> if (startDownloadId > 0) {
                navController.navigate(Routes.details(startDownloadId))
            }

            "files" -> navController.navigate(Routes.FILES) { launchSingleTop = true }
            "settings" -> navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
        }
        onConsumedStart()
    }
}
