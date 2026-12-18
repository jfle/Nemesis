package gr.fletouris.nemesis

import android.content.Context
import android.os.Build
import androidx.appcompat.app.AlertDialog

/**
 * 6.20: an AlertDialog.Builder that applies the dynamic liquid glass panel after the dialog is created.
 * Replacing AlertDialog.Builder with GlassAlertDialog.Builder keeps every dialog on the Settings tint and
 * transparency (the static Theme.Atlas.GlassDialog drawable is only the default fallback).
 */
internal class GlassAlertDialog private constructor() {
    class Builder : AlertDialog.Builder {
        constructor(context: Context) : super(context)
        constructor(context: Context, themeResId: Int) : super(context, themeResId)

        override fun create(): AlertDialog {
            val dialog = super.create()
            styleGlassDialog(dialog)
            return dialog
        }
    }
}

/** Applies the overlay-family glass panel, dim amount and background blur to a dialog window. */
internal fun styleGlassDialog(dialog: AlertDialog, cornerDp: Int = 28, soft: Boolean = true) {
    val context = dialog.context
    val density = context.resources.displayMetrics.density
    dialog.window?.let { window ->
        window.setBackgroundDrawable(glassPanelDrawable(context, cornerDp, soft))
        window.setDimAmount(0.48f)
        if (Build.VERSION.SDK_INT >= 31) runCatching { window.setBackgroundBlurRadius((20f * density).toInt()) }
    }
}
