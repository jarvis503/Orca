package com.orca.browser

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

object ResponsiveUi {

    enum class WidthClass {
        COMPACT,
        MEDIUM,
        EXPANDED
    }

    // Width class thresholds (dp). Using dp width (not orientation) also handles split-screen.
    const val MEDIUM_MIN_WIDTH_DP = 600
    const val EXPANDED_MIN_WIDTH_DP = 840

    // Short screen height threshold (dp) for landscape/split-screen chrome compacting.
    const val SHORT_HEIGHT_MAX_DP = 500

    // Maximum centered column width (dp) for non-browser screens on wide/landscape layouts.
    const val MAX_CONTENT_WIDTH_DP = 640

    // Maximum width (dp) for the single-row redirect guard bar on wide screens.
    const val MAX_GUARD_BAR_WIDTH_DP = 560

    // Tab strip chip max widths (dp) per width class.
    const val CHIP_MAX_WIDTH_COMPACT_DP = 120
    const val CHIP_MAX_WIDTH_MEDIUM_DP = 160
    const val CHIP_MAX_WIDTH_EXPANDED_DP = 200

    // Tab strip heights (dp), toolbar height (dp), progress heights (dp), and address bar min width.
    const val TAB_STRIP_HEIGHT_NORMAL_DP = 36
    const val TAB_STRIP_HEIGHT_SHORT_DP = 32
    const val TOOLBAR_HEIGHT_DP = 48
    const val TOOLBAR_VERTICAL_PAD_NORMAL_DP = 4
    const val TOOLBAR_VERTICAL_PAD_SHORT_DP = 0
    const val PROGRESS_HEIGHT_NORMAL_DP = 3
    const val PROGRESS_HEIGHT_SHORT_DP = 2
    const val ADDRESS_BAR_MIN_WIDTH_DP = 160

    fun widthClass(context: Context): WidthClass {
        val widthDp = context.resources.configuration.screenWidthDp
        return when {
            widthDp < MEDIUM_MIN_WIDTH_DP -> WidthClass.COMPACT
            widthDp < EXPANDED_MIN_WIDTH_DP -> WidthClass.MEDIUM
            else -> WidthClass.EXPANDED
        }
    }

    fun isShortHeight(context: Context): Boolean {
        return context.resources.configuration.screenHeightDp < SHORT_HEIGHT_MAX_DP
    }

    fun isLandscape(context: Context): Boolean {
        val cfg = context.resources.configuration
        return cfg.screenWidthDp > cfg.screenHeightDp
    }

    fun shouldConstrainContentWidth(context: Context): Boolean {
        return when (widthClass(context)) {
            WidthClass.EXPANDED -> true
            WidthClass.MEDIUM -> isLandscape(context)
            WidthClass.COMPACT -> false
        }
    }

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).roundToInt()
    }

    fun applyCenteredContentWidth(view: View, context: Context) {
        val params = view.layoutParams ?: return
        val constrain = shouldConstrainContentWidth(context)
        params.width = if (constrain) {
            dp(context, MAX_CONTENT_WIDTH_DP)
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        if (params is LinearLayout.LayoutParams) {
            params.gravity = Gravity.CENTER_HORIZONTAL
        } else if (params is FrameLayout.LayoutParams) {
            params.gravity = Gravity.CENTER_HORIZONTAL
        }
        view.layoutParams = params
    }
}
