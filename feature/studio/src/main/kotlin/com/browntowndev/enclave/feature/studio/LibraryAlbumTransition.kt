package com.browntowndev.enclave.feature.studio

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith

private const val LIBRARY_TRANSITION_DAMPING_RATIO = 0.8f
private const val LIBRARY_TRANSITION_STIFFNESS = 300f
private const val LIBRARY_TRANSITION_SCALE = 0.92f
private const val LIBRARY_TRANSITION_DURATION_MS = 250

internal fun AnimatedContentTransitionScope<LibraryAlbumUi?>.libraryAlbumTransition(
    targetAlbum: LibraryAlbumUi?,
): androidx.compose.animation.ContentTransform =
    if (targetAlbum != null) {
        (
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Up,
                animationSpec = spring(dampingRatio = LIBRARY_TRANSITION_DAMPING_RATIO, stiffness = LIBRARY_TRANSITION_STIFFNESS),
            ) + fadeIn(tween(LIBRARY_TRANSITION_DURATION_MS))
        ).togetherWith(
            scaleOut(
                targetScale = LIBRARY_TRANSITION_SCALE,
                animationSpec = tween(LIBRARY_TRANSITION_DURATION_MS),
            ) + fadeOut(tween(LIBRARY_TRANSITION_DURATION_MS)),
        )
    } else {
        (
            scaleIn(
                initialScale = LIBRARY_TRANSITION_SCALE,
                animationSpec = tween(LIBRARY_TRANSITION_DURATION_MS),
            ) + fadeIn(tween(LIBRARY_TRANSITION_DURATION_MS))
        ).togetherWith(
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Down,
                animationSpec = spring(dampingRatio = LIBRARY_TRANSITION_DAMPING_RATIO, stiffness = LIBRARY_TRANSITION_STIFFNESS),
            ) + fadeOut(tween(LIBRARY_TRANSITION_DURATION_MS)),
        )
    }
