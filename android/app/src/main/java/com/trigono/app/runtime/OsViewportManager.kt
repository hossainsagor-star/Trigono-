package com.trigono.app.runtime

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.trigono.app.BuildConfig
import com.trigono.app.model.OsOrientation

/**
 * Native Android OS viewport container enforcing:
 * - Pure black (#000000) surrounding background
 * - Single configurable native pixel border (BuildConfig.VIEWPORT_BORDER_PX = 24)
 * - Exact left/right and top/bottom symmetry across orientation changes & display insets
 * - Manifest orientation enforcement (L, P, A)
 */
object OsViewportManager {

    const val BORDER_THICKNESS_PX: Int = BuildConfig.VIEWPORT_BORDER_PX

    fun applySystemUiAndOrientation(activity: Activity, orientation: OsOrientation?) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            activity.window.statusBarColor = Color.BLACK
            @Suppress("DEPRECATION")
            activity.window.navigationBarColor = Color.BLACK
        }

        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false

        if (orientation != null && activity.requestedOrientation != orientation.androidOrientation) {
            activity.requestedOrientation = orientation.androidOrientation
        }
    }

    fun createViewportContainer(context: Context, webView: WebView): FrameLayout {
        val container = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.BLACK)
            clipToPadding = true
            clipChildren = true
        }

        (webView.parent as? ViewGroup)?.removeView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        applySymmetricalBorder(container, leftInset = 0, topInset = 0, rightInset = 0, bottomInset = 0)

        ViewCompat.setOnApplyWindowInsetsListener(container) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            applySymmetricalBorder(
                view,
                leftInset = insets.left,
                topInset = insets.top,
                rightInset = insets.right,
                bottomInset = insets.bottom
            )
            windowInsets
        }

        ViewCompat.requestApplyInsets(container)
        return container
    }

    private fun applySymmetricalBorder(
        view: android.view.View,
        leftInset: Int,
        topInset: Int,
        rightInset: Int,
        bottomInset: Int
    ) {
        // Use symmetric max insets on opposing edges plus the single native pixel constant
        // so left == right, top == bottom, and the WebView remains geometrically centered.
        val horizontalBorder = maxOf(leftInset, rightInset) + BORDER_THICKNESS_PX
        val verticalBorder = maxOf(topInset, bottomInset) + BORDER_THICKNESS_PX
        view.setPadding(horizontalBorder, verticalBorder, horizontalBorder, verticalBorder)
    }
}
