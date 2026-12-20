package com.example.hotspot_bypass_vpn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import com.example.hotspot_bypass_vpn.core.CheckId
import com.example.hotspot_bypass_vpn.ui.connect.ConnectScreen
import com.example.hotspot_bypass_vpn.ui.guide.GuideChapter
import com.example.hotspot_bypass_vpn.ui.guide.GuideScreen
import com.example.hotspot_bypass_vpn.ui.home.HomeScreen
import com.example.hotspot_bypass_vpn.ui.settings.SettingsScreen
import com.example.hotspot_bypass_vpn.ui.share.ShareScreen

/** The app's screens. A small back stack in [MainViewModel] replaces a navigation library. */
sealed interface Screen {
    data object Home : Screen
    data object Share : Screen
    data object Connect : Screen
    data object Settings : Screen
    /** [chapter] null shows the "laptop or phone?" page first. */
    data class Guide(val chapter: GuideChapter?) : Screen
}

@Composable
fun AppNavigation(
    viewModel: MainViewModel,
    onFix: (CheckId) -> Unit,
    onOpenWifiSettings: () -> Unit
) {
    val current = viewModel.backStack.lastOrNull() ?: Screen.Home

    BackHandler(enabled = viewModel.backStack.size > 1) {
        if (current is Screen.Guide) viewModel.finishGuide() else viewModel.back()
    }

    AnimatedContent(
        targetState = current,
        transitionSpec = {
            val direction = viewModel.lastNavDirection
            (slideInHorizontally(tween(300)) { width -> direction * width / 4 } + fadeIn(tween(300)))
                .togetherWith(slideOutHorizontally(tween(300)) { width -> -direction * width / 4 } + fadeOut(tween(200)))
        },
        contentKey = { screen -> screen::class },
        label = "screen"
    ) { screen ->
        when (screen) {
            Screen.Home -> HomeScreen(viewModel)
            Screen.Share -> ShareScreen(viewModel, onFix = onFix)
            Screen.Connect -> ConnectScreen(viewModel, onFix = onFix, onOpenWifiSettings = onOpenWifiSettings)
            Screen.Settings -> SettingsScreen(viewModel)
            is Screen.Guide -> GuideScreen(
                initialChapter = screen.chapter,
                onDone = { viewModel.finishGuide() }
            )
        }
    }
}
