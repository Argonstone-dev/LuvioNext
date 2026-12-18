package com.argon.luvionxt.ui

import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.argon.luvionxt.data.sources.MonochromeCheck

/**
 * Shows Monochrome's check over everything once it wants a tap. Until then its
 * page sits out of sight above the screen, still attached so the check keeps
 * running. Dropped in once, near the root of the UI.
 */
@Composable
fun MonochromeCheckHost() {
    DisposableEffect(Unit) {
        MonochromeCheck.screenShowing(true)
        onDispose { MonochromeCheck.screenShowing(false) }
    }
    val running by MonochromeCheck.running.collectAsState()
    val check = running ?: return
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val shown = animateFloatAsState(
        targetValue = if (check.needsTap) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
        label = "monochromeCheckShown",
    )
    Box(Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = top + 8.dp, start = 14.dp, end = 14.dp)
                .graphicsLayer {
                    val s = shown.value
                    alpha = s
                    // Fully hidden it is parked well above the screen, so it can't catch a touch meant for the app.
                    translationY = if (s < 0.01f) -(size.height + 400.dp.toPx()) else (1f - s) * -24.dp.toPx()
                }
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 12.dp),
        ) {
            Text(
                text = "Monochrome needs a quick check",
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
            )
            Text(
                text = "Tap the box to keep lossless playing.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            key(check) {
                AndroidView(
                    factory = {
                        // A recreated screen takes the same view over, so the old one lets go of it first.
                        (check.view.parent as? ViewGroup)?.removeView(check.view)
                        check.view
                    },
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(MonochromeCheck.CARD_WIDTH_DP.dp, MonochromeCheck.CARD_HEIGHT_DP.dp),
                )
            }
        }
    }
}
