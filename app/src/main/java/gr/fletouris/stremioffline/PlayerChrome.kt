package gr.fletouris.stremioffline

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.widget.Button

internal fun playerControl(context: Context, label: String, action: () -> Unit): Button {
    fun dp(n: Int) = (n * context.resources.displayMetrics.density).toInt()
    fun surface(fill: Int, stroke: Int, width: Int = 1) = GradientDrawable().apply {
        cornerRadius = dp(22).toFloat()
        setColor(fill)
        setStroke(dp(width).coerceAtLeast(1), stroke)
    }
    val shape = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), surface(0xFF583A87.toInt(), 0xFFDCC9FF.toInt()))
        addState(intArrayOf(android.R.attr.state_focused), surface(0xFF553781.toInt(), 0xFFDCC9FF.toInt(), 3))
        addState(intArrayOf(), surface(0xFF282338.toInt(), 0xFF574968.toInt()))
    }
    return Button(context).apply {
        text = label
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(10), 0, dp(10), 0)
        gravity = Gravity.CENTER
        textSize = 14f
        setTextColor(0xFFF5F8FF.toInt())
        background = shape
        setOnClickListener { action() }
    }
}
