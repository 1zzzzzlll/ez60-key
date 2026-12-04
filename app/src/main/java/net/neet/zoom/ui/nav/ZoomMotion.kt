package net.neet.zoom.ui.nav

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import net.neet.zoom.core.designsystem.theme.ZoomEase

enum class NavMotion { Push, Back, Tab, Replace }

fun Route.pageKey(): String = when (this) {
    Route.Login -> "login"
    is Route.Main -> "main/${tab.name}"
    is Route.MemberDayDetail -> "md/$activityId"
    is Route.SceneEditor -> "se/$sceneId"
    is Route.Pdf -> "pdf/$path"
    else -> this::class.simpleName ?: "page"
}

fun zoomPageTransition(motion: NavMotion): ContentTransform {
    val enter = 280
    val exit = 200
    val transform = when (motion) {
        NavMotion.Push ->
            (
                fadeIn(tween(enter, easing = ZoomEase)) +
                    slideInHorizontally(tween(enter, easing = ZoomEase)) { it / 6 }
                ).togetherWith(
                fadeOut(tween(exit, easing = ZoomEase)) +
                    slideOutHorizontally(tween(exit, easing = ZoomEase)) { -it / 8 },
            )
        NavMotion.Back ->
            (
                fadeIn(tween(enter, easing = ZoomEase)) +
                    slideInHorizontally(tween(enter, easing = ZoomEase)) { -it / 6 }
                ).togetherWith(
                fadeOut(tween(exit, easing = ZoomEase)) +
                    slideOutHorizontally(tween(exit, easing = ZoomEase)) { it / 8 },
            )
        NavMotion.Tab ->
            (
                fadeIn(tween(220, easing = ZoomEase)) +
                    slideInVertically(tween(240, easing = ZoomEase)) { it / 18 }
                ).togetherWith(fadeOut(tween(140, easing = ZoomEase)))
        NavMotion.Replace ->
            fadeIn(tween(280, easing = ZoomEase))
                .togetherWith(fadeOut(tween(180, easing = ZoomEase)))
    }
    return transform
}
