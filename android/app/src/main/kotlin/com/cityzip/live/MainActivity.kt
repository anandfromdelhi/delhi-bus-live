package com.cityzip.live

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cityzip.live.feed.AppFeedManager
import com.cityzip.live.feed.InAppUpdateHelper
import com.cityzip.live.notifications.BusAlarmNotifier
import com.cityzip.live.notifications.JourneyNotifier
import com.cityzip.live.telemetry.TelemetryManager
import com.cityzip.live.telemetry.TelemetrySyncWorker
import com.cityzip.live.ui.corridor.CorridorViewModel
import com.cityzip.live.ui.corridor.DEFAULT_SERVER_URL
import com.cityzip.live.ui.corridor.DelhiRoadSplashScreen
import com.cityzip.live.ui.corridor.ServerRequiredUpdateDialog
import com.cityzip.live.ui.theme.AppThemeMode
import com.cityzip.live.ui.theme.CityZipTheme

class MainActivity : ComponentActivity() {
  private var openJourneyToken by mutableStateOf(0)
  private var openAlertMapToken by mutableStateOf(0)
  private var pendingAlertRouteId by mutableStateOf<String?>(null)
  private var pendingAlertVehicleId by mutableStateOf<String?>(null)
  private var pendingAlertStopId by mutableStateOf<String?>(null)
  private lateinit var inAppUpdateHelper: InAppUpdateHelper

  private fun consumeDeepLinkExtras(intent: Intent?) {
    if (intent == null) return
    if (intent.getBooleanExtra(JourneyNotifier.EXTRA_OPEN_JOURNEY, false)) {
      openJourneyToken++
    }
    val alertRouteId = intent.getStringExtra(BusAlarmNotifier.EXTRA_ALERT_ROUTE_ID)
    if (!alertRouteId.isNullOrBlank()) {
      pendingAlertRouteId = alertRouteId
      pendingAlertVehicleId = intent.getStringExtra(BusAlarmNotifier.EXTRA_ALERT_VEHICLE_ID)
      pendingAlertStopId = intent.getStringExtra(BusAlarmNotifier.EXTRA_ALERT_STOP_ID)
      openAlertMapToken++
    }
  }

  private val inAppUpdateLauncher = registerForActivityResult(
    ActivityResultContracts.StartIntentSenderForResult(),
  ) { }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    inAppUpdateHelper = InAppUpdateHelper(this, inAppUpdateLauncher)
    AppFeedManager.ensureLoaded(applicationContext, DEFAULT_SERVER_URL)
    AppFeedManager.refreshIfStaleAsync(applicationContext, activeServerUrlOrDefault(), force = true)
    consumeDeepLinkExtras(intent)

    enableEdgeToEdge()
    setContent {
      val corridorViewModel: CorridorViewModel = viewModel()
      val state by corridorViewModel.uiState.collectAsStateWithLifecycle()
      val appFeedState by AppFeedManager.state.collectAsStateWithLifecycle()
      val playUpdateState by inAppUpdateHelper.uiState.collectAsStateWithLifecycle()

      LaunchedEffect(appFeedState.minSupportedVersionCode) {
        inAppUpdateHelper.checkForUpdate(appFeedState.minSupportedVersionCode)
      }
      LaunchedEffect(appFeedState.serverUrlOverride) {
        if (appFeedState.serverUrlOverride.isNotBlank()) {
          corridorViewModel.applyRemoteServerUrlOverride(appFeedState.serverUrlOverride)
        }
      }

      LaunchedEffect(openJourneyToken) {
        if (openJourneyToken > 0) {
          corridorViewModel.resumeActiveJourney()
        }
      }
      LaunchedEffect(openAlertMapToken) {
        val routeId = pendingAlertRouteId
        if (openAlertMapToken > 0 && !routeId.isNullOrBlank()) {
          corridorViewModel.openScheduledAlertBusMap(
            routeId = routeId,
            vehicleId = pendingAlertVehicleId,
            stopId = pendingAlertStopId,
          )
          pendingAlertRouteId = null
          pendingAlertVehicleId = null
          pendingAlertStopId = null
        }
      }
      LaunchedEffect(Unit) {
        TelemetryManager.updateProfileState(
          language = state.appLanguage.name,
          themeMode = state.themeMode.name,
          viewMode = state.activeTrackViewMode.name,
        )
        TelemetryManager.trackEvent(
          "app_open",
          mapOf(
            "language" to state.appLanguage.name,
            "theme" to state.themeMode.name,
            "view_mode" to state.activeTrackViewMode.name,
          ),
        )
        TelemetryManager.flushAsync(state.serverUrl)
      }
      LaunchedEffect(state.appLanguage, state.themeMode, state.activeTrackViewMode) {
        TelemetryManager.updateProfileState(
          language = state.appLanguage.name,
          themeMode = state.themeMode.name,
          viewMode = state.activeTrackViewMode.name,
        )
      }
      LaunchedEffect(state.step, state.showSettingsScreen, state.showAboutScreen) {
        val screen = when {
          state.showAboutScreen -> "ABOUT"
          state.showSettingsScreen -> "SETTINGS"
          else -> state.step.name
        }
        TelemetryManager.setCurrentScreen(screen)
      }
      val isDarkTheme = when (state.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
      }

      SideEffect {
        enableEdgeToEdge(
          statusBarStyle = if (isDarkTheme) {
            SystemBarStyle.dark(Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
          },
          navigationBarStyle = if (isDarkTheme) {
            SystemBarStyle.dark(Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
          },
        )
      }

      val baseContext = LocalContext.current
      val localizedContext = remember(baseContext, state.appLanguage) {
        baseContext.localizedFor(state.appLanguage)
      }

      CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedContext.resources.configuration,
        LocalActivityResultRegistryOwner provides this@MainActivity,
        LocalOnBackPressedDispatcherOwner provides this@MainActivity,
      ) {
        CityZipTheme(darkTheme = isDarkTheme) {
          var showSplash by rememberSaveable { mutableStateOf(true) }
          Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
          ) {
            Box(modifier = Modifier.fillMaxSize()) {
              MainNavigation(
                viewModel = corridorViewModel,
                playUpdateReadyToInstall = playUpdateState.updateDownloadedReadyToInstall,
                onRestartToInstallUpdate = { inAppUpdateHelper.completeFlexibleUpdate() },
                onDismissPlayUpdateBanner = { inAppUpdateHelper.dismissDownloadedPrompt() },
              )
              if (playUpdateState.forcePlayUpdatePrompt) {
                ServerRequiredUpdateDialog(
                  onOpenPlayStore = { InAppUpdateHelper.openPlayStoreListing(this@MainActivity) },
                  onDismiss = { inAppUpdateHelper.dismissServerUpdatePrompt() },
                )
              }
              AnimatedVisibility(
                visible = showSplash,
                exit = fadeOut(animationSpec = tween(durationMillis = 120)),
              ) {
                DelhiRoadSplashScreen(onFinished = { showSplash = false })
              }
            }
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    consumeDeepLinkExtras(intent)
  }

  override fun onResume() {
    super.onResume()
    AppFeedManager.refreshIfStaleAsync(applicationContext, activeServerUrlOrDefault())
    inAppUpdateHelper.onResume(AppFeedManager.state.value.minSupportedVersionCode)
  }

  override fun onStop() {
    super.onStop()
    TelemetryManager.flushAsync(activeServerUrlOrDefault())
    runCatching {
      if (TelemetryManager.hasPendingData(applicationContext)) {
        TelemetrySyncWorker.enqueueFlushWhenConnected(applicationContext)
      }
    }
  }

  private fun activeServerUrlOrDefault(): String {
    return AppFeedManager.state.value.baseServerUrl
      .takeIf { it.startsWith("https://") }
      ?: DEFAULT_SERVER_URL
  }

  override fun onDestroy() {
    if (::inAppUpdateHelper.isInitialized) {
      inAppUpdateHelper.dispose()
    }
    super.onDestroy()
  }
}
