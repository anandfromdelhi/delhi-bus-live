package com.delhibus.live

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.delhibus.live.notifications.JourneyNotifier
import com.delhibus.live.ui.corridor.CorridorViewModel
import com.delhibus.live.ui.corridor.DelhiRoadSplashScreen
import com.delhibus.live.ui.theme.AppThemeMode
import com.delhibus.live.ui.theme.DelhiBusLiveTheme

class MainActivity : ComponentActivity() {
  private var openJourneyToken by mutableStateOf(0)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (intent?.getBooleanExtra(JourneyNotifier.EXTRA_OPEN_JOURNEY, false) == true) {
      openJourneyToken++
    }

    enableEdgeToEdge()
    setContent {
      val corridorViewModel: CorridorViewModel = viewModel()
      val state by corridorViewModel.uiState.collectAsStateWithLifecycle()

      LaunchedEffect(openJourneyToken) {
        if (openJourneyToken > 0) {
          corridorViewModel.resumeActiveJourney()
        }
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
        DelhiBusLiveTheme(darkTheme = isDarkTheme) {
          var showSplash by rememberSaveable { mutableStateOf(true) }
          Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
          ) {
            Box(modifier = Modifier.fillMaxSize()) {
              MainNavigation(viewModel = corridorViewModel)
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
    if (intent.getBooleanExtra(JourneyNotifier.EXTRA_OPEN_JOURNEY, false)) {
      openJourneyToken++
    }
  }
}
