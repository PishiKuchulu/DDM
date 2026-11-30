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
                onAddDownload = { navController.navigate(Routes.add(startUrl)) },
                onOpenDetails = { id -> navController.navigate(Routes.details(id)) },
            )
            DeepLinkHandler(startRoute, startDownloadId, startUrl, navController, onConsumedStart)
        }

        composable(Routes.FILES) {
            FilesScreen()
            DeepLinkHandler(startRoute, startDownloadId, startUrl, navController, onConsumedStart)
        }

        composable(Routes.BROWSER) {
            BrowserScreen(
                onCatchDownload = { url ->
                    navController.navigate(Routes.add(url))
                },
            )
            DeepLinkHandler(startRoute, startDownloadId, startUrl, navController, onConsumedStart)
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onAbout = { navController.navigate(Routes.ABOUT) })
            DeepLinkHandler(startRoute, startDownloadId, startUrl, navController, onConsumedStart)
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
            ),
        ) { entry ->
            val url = entry.arguments?.getString("url")
            AddDownloadScreen(
                initialUrl = url,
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
}

@Composable
private fun DeepLinkHandler(
    startRoute: String?,
    startDownloadId: Long,
    startUrl: String?,
    navController: NavHostController,
    onConsumedStart: () -> Unit,
) {
    LaunchedEffect(startRoute) {
        when (startRoute) {
            "add" -> navController.navigate(Routes.add(startUrl))
            "details" -> if (startDownloadId > 0) {
                navController.navigate(Routes.details(startDownloadId))
            }

            "files" -> navController.navigate(Routes.FILES)
            "settings" -> navController.navigate(Routes.SETTINGS)
        }
        onConsumedStart()
    }
}
