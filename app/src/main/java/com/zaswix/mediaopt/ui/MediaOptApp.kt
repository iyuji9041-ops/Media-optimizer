package com.zaswix.mediaopt.ui

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.zaswix.mediaopt.data.MediaStoreWriter
import com.zaswix.mediaopt.domain.model.MediaKind
import com.zaswix.mediaopt.ui.screens.DashboardQueueScreen
import com.zaswix.mediaopt.ui.screens.SettingsPresetsScreen
import com.zaswix.mediaopt.ui.screens.SummaryScreen
import com.zaswix.mediaopt.ui.theme.LocalTactileTokens
import com.zaswix.mediaopt.ui.theme.MediaOptTheme
import kotlinx.coroutines.launch

private data class NavDestination(
    val tab: MediaOptTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(
        tab = MediaOptTab.QUEUE,
        labelRes = R.string.nav_queue,
        selectedIcon = Icons.Filled.Layers,
        unselectedIcon = Icons.Outlined.Layers,
        testTag = "nav_tab_queue"
    ),
    NavDestination(
        tab = MediaOptTab.PRESETS,
        labelRes = R.string.nav_presets,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_tab_presets"
    ),
    NavDestination(
        tab = MediaOptTab.SUMMARY,
        labelRes = R.string.nav_summary,
        selectedIcon = Icons.Filled.Assessment,
        unselectedIcon = Icons.Outlined.Assessment,
        testTag = "nav_tab_summary"
    )
)

@Composable
fun MediaOptApp() {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: MediaOptViewModel = viewModel(
        factory = remember(application) { MediaOptViewModel.Factory(application) }
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    // Zero-permission Photo Picker for batch images
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onMediaPicked(uris, forcedKind = MediaKind.IMAGE)
        }
    }

    // Zero-permission Photo Picker for batch videos
    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onMediaPicked(uris, forcedKind = MediaKind.VIDEO)
        }
    }

    // Zero-permission Storage Access Framework picker for mixed media files
    val safDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onMediaPicked(uris, forcedKind = null)
        }
    }

    // Request notification permission on API 33+ so the foreground service can display batch progress.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        viewModel.startPendingQueue()
    }

    val startCompressionWithNotificationCheck: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.startPendingQueue()
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeSnackbar()
        }
    }

    // Handle system Back cleanly when browsing secondary tabs
    BackHandler(enabled = uiState.activeTab != MediaOptTab.QUEUE) {
        viewModel.selectTab(MediaOptTab.QUEUE)
    }

    val openOutputFile: (Uri, String) -> Unit = { uri, mimeType ->
        val launched = runCatching {
            context.startActivity(MediaStoreWriter.createViewIntent(context, uri, mimeType))
        }.isSuccess
        if (!launched) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No compatible app found to open this file.")
            }
        }
    }

    val shareOutputFile: (Uri, String) -> Unit = { uri, mimeType ->
        val launched = runCatching {
            context.startActivity(MediaStoreWriter.createShareIntent(context, uri, mimeType))
        }.isSuccess
        if (!launched) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Unable to launch share sheet for this file.")
            }
        }
    }

    val darkTheme = uiState.settings.darkTheme
    SyncSystemBarAppearance(darkTheme = darkTheme)

    MediaOptTheme(darkTheme = darkTheme) {
        val tactileTokens = LocalTactileTokens.current

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            tactileTokens.canvasGradientTop,
                            tactileTokens.canvasGradientBottom
                        )
                    )
                )
        ) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useNavigationRail) {
                        MediaOptBottomBar(
                            activeTab = uiState.activeTab,
                            queueCount = uiState.summary.totalCount,
                            completedCount = uiState.summary.completedCount,
                            onSelectTab = viewModel::selectTab
                        )
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        MediaOptNavigationRail(
                            activeTab = uiState.activeTab,
                            queueCount = uiState.summary.totalCount,
                            completedCount = uiState.summary.completedCount,
                            onSelectTab = viewModel::selectTab
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)

                        when (uiState.activeTab) {
                            MediaOptTab.QUEUE -> {
                                DashboardQueueScreen(
                                    uiState = uiState,
                                    onPickPhotos = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onPickVideos = {
                                        videoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    onPickFiles = {
                                        safDocumentLauncher.launch(arrayOf("image/*", "video/*"))
                                    },
                                    onOpenPresets = { viewModel.selectTab(MediaOptTab.PRESETS) },
                                    onStartCompression = startCompressionWithNotificationCheck,
                                    onCancelAll = viewModel::cancelAll,
                                    onRetryFailed = viewModel::retryAllFailed,
                                    onClearCompleted = viewModel::clearCompleted,
                                    onClearAll = viewModel::clearAllQueue,
                                    onCancelJob = viewModel::cancelJob,
                                    onRetryJob = viewModel::retryJob,
                                    onRemoveJob = viewModel::removeJob,
                                    onOpenOutput = openOutputFile,
                                    onShareOutput = shareOutputFile,
                                    modifier = contentModifier
                                )
                            }

                            MediaOptTab.PRESETS -> {
                                SettingsPresetsScreen(
                                    settings = uiState.settings,
                                    onSelectPreset = viewModel::selectPreset,
                                    onImageQualityChange = viewModel::updateImageQuality,
                                    onImageMaxDimChange = viewModel::updateImageMaxDimension,
                                    onImageFormatChange = viewModel::updateImageFormat,
                                    onPreserveExifChange = viewModel::updatePreserveExif,
                                    onStripGpsChange = viewModel::updateStripGpsMetadata,
                                    onVideoMaxHeightChange = viewModel::updateVideoMaxHeight,
                                    onVideoBitrateChange = viewModel::updateVideoBitrateKbps,
                                    onVideoCodecChange = viewModel::updateVideoCodec,
                                    onRemoveVideoAudioChange = viewModel::updateRemoveVideoAudio,
                                    onOutputFolderChange = viewModel::updateOutputFolderName,
                                    onDarkThemeChange = viewModel::updateDarkTheme,
                                    modifier = contentModifier
                                )
                            }

                            MediaOptTab.SUMMARY -> {
                                SummaryScreen(
                                    uiState = uiState,
                                    onOpenOutput = openOutputFile,
                                    onShareOutput = shareOutputFile,
                                    onResetLifetimeStats = viewModel::resetLifetimeStats,
                                    modifier = contentModifier
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaOptBottomBar(
    activeTab: MediaOptTab,
    queueCount: Int,
    completedCount: Int,
    onSelectTab: (MediaOptTab) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp
    ) {
        NAV_DESTINATIONS.forEach { destination ->
            val selected = activeTab == destination.tab
            val badgeValue = when (destination.tab) {
                MediaOptTab.QUEUE -> queueCount
                MediaOptTab.SUMMARY -> completedCount
                MediaOptTab.PRESETS -> 0
            }

            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(destination.tab) },
                modifier = Modifier.testTag(destination.testTag),
                icon = {
                    BadgedBox(
                        badge = {
                            if (badgeValue > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ) {
                                    Text(badgeValue.toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = stringResource(destination.labelRes)
                        )
                    }
                },
                label = { Text(stringResource(destination.labelRes)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun MediaOptNavigationRail(
    activeTab: MediaOptTab,
    queueCount: Int,
    completedCount: Int,
    onSelectTab: (MediaOptTab) -> Unit
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.statusBarsPadding()
    ) {
        NAV_DESTINATIONS.forEach { destination ->
            val selected = activeTab == destination.tab
            val badgeValue = when (destination.tab) {
                MediaOptTab.QUEUE -> queueCount
                MediaOptTab.SUMMARY -> completedCount
                MediaOptTab.PRESETS -> 0
            }

            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(destination.tab) },
                modifier = Modifier.testTag(destination.testTag),
                icon = {
                    BadgedBox(
                        badge = {
                            if (badgeValue > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ) {
                                    Text(badgeValue.toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = stringResource(destination.labelRes)
                        )
                    }
                },
                label = { Text(stringResource(destination.labelRes)) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun SyncSystemBarAppearance(darkTheme: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
}
