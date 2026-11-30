package com.delhibus.live

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.delhibus.live.ui.corridor.CorridorRoute
import com.delhibus.live.ui.corridor.CorridorViewModel

@Composable
fun MainNavigation(viewModel: CorridorViewModel = viewModel()) {
    CorridorRoute(viewModel = viewModel)
}
