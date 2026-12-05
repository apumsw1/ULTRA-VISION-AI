package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.ui.screens.LabScreen
import com.example.ui.screens.ScanDetailScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.UltraVisionTheme
import com.example.ui.viewmodel.DetailChatState
import com.example.ui.viewmodel.UltraVisionViewModel
import kotlinx.coroutines.launch

const val ROUTE_SCANNER = "scanner"
const val ROUTE_VAULT = "vault"
const val ROUTE_LAB = "lab"
const val ROUTE_SCAN_DETAIL = "scan_detail"

private data class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    TopLevelDestination(
        route = ROUTE_SCANNER,
        labelRes = R.string.nav_scanner,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_scanner"
    ),
    TopLevelDestination(
        route = ROUTE_VAULT,
        labelRes = R.string.nav_vault,
        selectedIcon = Icons.Filled.CollectionsBookmark,
        unselectedIcon = Icons.Outlined.CollectionsBookmark,
        testTag = "nav_vault"
    ),
    TopLevelDestination(
        route = ROUTE_LAB,
        labelRes = R.string.nav_lab,
        selectedIcon = Icons.Filled.Science,
        unselectedIcon = Icons.Outlined.Science,
        testTag = "nav_lab"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI or ViewModels.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            UltraVisionTheme {
                UltraVisionApp()
            }
        }
    }
}

@Composable
fun UltraVisionApp(
    viewModel: UltraVisionViewModel = viewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val scannerState by viewModel.scannerState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val allScans by viewModel.allScans.collectAsStateWithLifecycle()
    val filteredVaultScans by viewModel.filteredVaultScans.collectAsStateWithLifecycle()
    val vaultQuery by viewModel.vaultQuery.collectAsStateWithLifecycle()
    val vaultFilterMode by viewModel.vaultModeFilter.collectAsStateWithLifecycle()
    val compareState by viewModel.compareState.collectAsStateWithLifecycle()
    val detailChats by viewModel.detailChatByScanId.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = remember {
        { msg ->
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    val isTopLevelRoute = TopLevelDestinations.any { dest ->
        currentDestination?.hierarchy?.any { it.route == dest.route } == true
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail && isTopLevelRoute) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.route == dest.route
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        vaultCount = allScans.size
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail && isTopLevelRoute) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.route == dest.route
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    DestinationIcon(
                                        dest = dest,
                                        selected = selected,
                                        vaultCount = allScans.size
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_SCANNER,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_SCANNER) {
                        ScannerScreen(
                            state = scannerState,
                            preferences = preferences,
                            onSelectMode = viewModel::selectMode,
                            onCustomPromptChange = viewModel::updateCustomPrompt,
                            onCaptureBitmap = viewModel::analyzeCapturedBitmap,
                            onPickImageUri = viewModel::analyzePickedImageUri,
                            onRetryAnalysis = viewModel::retryCurrentAnalysis,
                            onClearSession = viewModel::clearScannerSession,
                            onSaveScanManually = viewModel::saveCurrentScanManually,
                            onSendFollowUp = viewModel::sendScannerFollowUp,
                            onToggleReticleGrid = viewModel::setShowReticleGrid,
                            onToggleAutoSave = viewModel::setAutoSaveVault,
                            onShowMessage = showMessage
                        )
                    }

                    composable(ROUTE_VAULT) {
                        VaultScreen(
                            scans = filteredVaultScans,
                            totalCount = allScans.size,
                            searchQuery = vaultQuery,
                            selectedFilterMode = vaultFilterMode,
                            onSearchQueryChange = viewModel::updateVaultQuery,
                            onSelectFilterMode = viewModel::updateVaultModeFilter,
                            onOpenScan = { scanId ->
                                navController.navigate("$ROUTE_SCAN_DETAIL/$scanId")
                            },
                            onToggleStar = viewModel::toggleStarred,
                            onNavigateToScanner = { navigateToTab(ROUTE_SCANNER) }
                        )
                    }

                    composable(ROUTE_LAB) {
                        LabScreen(
                            compareState = compareState,
                            onPickCompareImage = viewModel::setCompareImageUri,
                            onComparePromptChange = viewModel::updateComparePrompt,
                            onRunComparison = viewModel::runImageComparison,
                            onClearComparison = viewModel::clearCompare,
                            onSelectPreset = { preset ->
                                viewModel.applyPreset(preset)
                                navigateToTab(ROUTE_SCANNER)
                            },
                            onShowMessage = showMessage
                        )
                    }

                    composable(
                        route = "$ROUTE_SCAN_DETAIL/{scanId}",
                        arguments = listOf(navArgument("scanId") { type = NavType.LongType })
                    ) { entry ->
                        val scanId = entry.arguments?.getLong("scanId") ?: -1L
                        val record by viewModel.observeScan(scanId).collectAsStateWithLifecycle(initialValue = null)
                        val chatState = detailChats[scanId] ?: DetailChatState()

                        ScanDetailScreen(
                            record = record,
                            chatState = chatState,
                            onBack = { navController.popBackStack() },
                            onToggleStar = viewModel::toggleStarred,
                            onDelete = viewModel::deleteScan,
                            onSendFollowUp = viewModel::sendDetailFollowUp,
                            onShowMessage = showMessage
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationIcon(
    dest: TopLevelDestination,
    selected: Boolean,
    vaultCount: Int
) {
    val icon = if (selected) dest.selectedIcon else dest.unselectedIcon
    if (dest.route == ROUTE_VAULT && vaultCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(if (vaultCount > 99) "99+" else vaultCount.toString())
                }
            }
        ) {
            Icon(imageVector = icon, contentDescription = stringResource(dest.labelRes))
        }
    } else {
        Icon(imageVector = icon, contentDescription = stringResource(dest.labelRes))
    }
}
