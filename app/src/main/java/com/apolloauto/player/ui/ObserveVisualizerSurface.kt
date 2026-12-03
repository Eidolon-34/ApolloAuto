package com.apolloauto.player.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.apolloauto.player.media.AudioVisualizerController

@Composable
internal fun ObserveVisualizerSurface(controller: AudioVisualizerController) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(controller, lifecycle) {
        val owner = Any()
        val observer = LifecycleEventObserver { _, _ ->
            controller.setCaptureSurfaceVisible(owner, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            controller.setCaptureSurfaceVisible(owner, false)
        }
    }
}
