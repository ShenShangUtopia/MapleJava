package com.maplecraft

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.widget.FrameLayout
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps scrollable forms on one usable panel when a hinge separates the window. */
open class FoldAwareActivity : Activity() {
    private var host: FrameLayout? = null
    private var observer: Job? = null
    private var fold: FoldingFeature? = null
    private val origin = IntArray(2)

    override fun setContentView(view: View) {
        val frame = host ?: FrameLayout(this).also {
            host = it
            super.setContentView(it)
            it.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitPanel() }
        }
        frame.removeAllViews()
        frame.setBackgroundColor(MapleVisuals.BACKGROUND)
        frame.addView(view, FrameLayout.LayoutParams(-1, -1))
        fitPanel()
    }

    override fun onStart() {
        super.onStart()
        observer = CoroutineScope(Dispatchers.Main.immediate).launch {
            WindowInfoTracker.getOrCreate(this@FoldAwareActivity)
                .windowLayoutInfo(this@FoldAwareActivity).collect { state ->
                    fold = state.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull {
                        it.isSeparating || it.occlusionType == FoldingFeature.OcclusionType.FULL
                    }
                    fitPanel()
                }
        }
    }

    override fun onStop() {
        observer?.cancel()
        observer = null
        fold = null
        fitPanel()
        super.onStop()
    }

    private fun fitPanel() {
        val frame = host ?: return
        val child = frame.getChildAt(0) ?: return
        val params = child.layoutParams as FrameLayout.LayoutParams
        val margins = Rect()
        fold?.let { feature ->
            frame.getLocationInWindow(origin)
            val hinge = feature.bounds
            if (feature.orientation == FoldingFeature.Orientation.VERTICAL &&
                hinge.bottom > origin[1] && hinge.top < origin[1] + frame.height) {
                val inset = panelInset(frame.width, hinge.left - origin[0], hinge.right - origin[0])
                margins.left = maxOf(0, inset)
                margins.right = maxOf(0, -inset)
            } else if (feature.orientation == FoldingFeature.Orientation.HORIZONTAL &&
                hinge.right > origin[0] && hinge.left < origin[0] + frame.width) {
                val inset = panelInset(frame.height, hinge.top - origin[1], hinge.bottom - origin[1])
                margins.top = maxOf(0, inset)
                margins.bottom = maxOf(0, -inset)
            }
        }
        if (params.leftMargin != margins.left || params.rightMargin != margins.right ||
            params.topMargin != margins.top || params.bottomMargin != margins.bottom) {
            params.setMargins(margins.left, margins.top, margins.right, margins.bottom)
            child.layoutParams = params
        }
    }
}

/** Positive reserves space at the start, negative at the end. Ties keep the first panel. */
internal fun panelInset(size: Int, start: Int, end: Int): Int {
    if (size <= 0 || end < start || end <= 0 || start >= size) return 0
    val first = start.coerceAtLeast(0)
    val second = (size - end).coerceAtLeast(0)
    if (first == 0 && second == 0) return 0
    return if (first >= second) first - size else end
}
