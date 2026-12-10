package com.cityzip.live

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cityzip.live.ui.corridor.CorridorRoute
import com.cityzip.live.ui.corridor.CorridorViewModel

@Composable
fun MainNavigation(viewModel: CorridorViewModel = viewModel()) {
    CorridorRoute(viewModel = viewModel)
}
