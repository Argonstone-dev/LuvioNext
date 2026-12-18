package com.argon.luvionxt.ui.components.backdrop

import android.os.Build
import android.os.Process
import com.argon.luvionxt.ui.components.backdrop.internal.AmbientHighlightShaderString
import com.argon.luvionxt.ui.components.backdrop.internal.DefaultHighlightShaderString
import com.argon.luvionxt.ui.components.backdrop.internal.RoundedRectRefractionShaderString
import com.argon.luvionxt.ui.components.backdrop.internal.RoundedRectRefractionWithDispersionShaderString
import kotlin.concurrent.thread

/**
 * Pre-compiles the Liquid Glass AGSL RuntimeShaders on a low-priority
 * background thread at process start (API 33+) so the first glass surface or
 * sheet swipe does not stall the UI thread compiling shaders.
 */
object GlassShaderWarmup {
    @Volatile
    private var started = false

    fun warmUp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (started) return
        started = true
        thread(name = "glass-shader-warmup", isDaemon = true) {
            runCatching {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                android.graphics.RuntimeShader(RoundedRectRefractionShaderString)
                android.graphics.RuntimeShader(RoundedRectRefractionWithDispersionShaderString)
                android.graphics.RuntimeShader(DefaultHighlightShaderString)
                android.graphics.RuntimeShader(AmbientHighlightShaderString)
            }
        }
    }
}
