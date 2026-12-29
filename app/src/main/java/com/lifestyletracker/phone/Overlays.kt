package com.lifestyletracker.phone

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.lifestyletracker.R
import com.lifestyletracker.data.ThemeChoice
import kotlin.math.abs
import kotlin.math.hypot

/** The small windows that appear over other apps: the bubble, the note box and the question card. */
class Overlays(private val service: Service, private val actions: Actions) {
    interface Actions {
        fun saveNote(text: String)
        fun recordVoice()
        fun bubbleMoved(x: Int, y: Int)
        fun bubbleHidden()
        fun fullScreenChanged(fullScreen: Boolean)
    }

    var theme = ThemeChoice.SYSTEM
    var voiceOn = true
    private var bubble: View? = null
    private var bubbleAt = LayoutParams()
    private var hideTarget: View? = null
    private var watcher: View? = null
    private var noteBox: View? = null
    private var card: View? = null
    private var draft = ""

    private val base: Context = service.createWindowContext(
        service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY), LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    private val windows = base.getSystemService(WindowManager::class.java)
    private val density = base.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).toInt()

    private fun themed(): Context {
        val night = when (theme) {
            ThemeChoice.SYSTEM -> service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            ThemeChoice.LIGHT -> Configuration.UI_MODE_NIGHT_NO
            ThemeChoice.DARK -> Configuration.UI_MODE_NIGHT_YES
        }
        return ContextThemeWrapper(base, R.style.Theme_Lifestyle).apply { applyOverrideConfiguration(Configuration().apply { uiMode = night }) }
    }

    private fun params(w: Int, h: Int, flags: Int, where: Int) =
        LayoutParams(w, h, LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply { gravity = where }

    private fun add(v: View, p: LayoutParams): Boolean = runCatching { windows.addView(v, p) }.isSuccess
    private fun remove(v: View?) { if (v != null) runCatching { windows.removeViewImmediate(v) } }

    // ---- Bubble

    @SuppressLint("ClickableViewAccessibility") // Taps are passed on through performClick.
    fun showBubble(x: Int, y: Int) {
        if (bubble != null || noteBox != null) return
        val c = themed()
        val size = dp(52)
        val area = windows.currentWindowMetrics.bounds
        val v = ImageView(c).apply {
            setImageResource(R.drawable.ic_note)
            imageTintList = ColorStateList.valueOf(c.getColor(R.color.widget_background))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c.getColor(R.color.accent)) }
            setPadding(dp(14), dp(14), dp(14), dp(14))
            alpha = 0.85f
            contentDescription = "Quick note. Drag to the bottom to hide."
            setOnClickListener { openNoteBox() }
        }
        bubbleAt = params(size, size, LayoutParams.FLAG_NOT_FOCUSABLE, Gravity.TOP or Gravity.START).apply {
            this.x = if (x < 0) area.width() - size else x.coerceIn(0, area.width() - size)
            this.y = if (y < 0) area.height() / 3 else y.coerceIn(0, (area.height() - size * 2).coerceAtLeast(0))
        }
        val slop = ViewConfiguration.get(c).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, e ->
            val now = windows.currentWindowMetrics.bounds
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = bubbleAt.x; startY = bubbleAt.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(e.rawX - downX, e.rawY - downY) > slop) { moved = true; showHideTarget() }
                    if (moved) {
                        bubbleAt.x = startX + (e.rawX - downX).toInt(); bubbleAt.y = startY + (e.rawY - downY).toInt()
                        runCatching { windows.updateViewLayout(v, bubbleAt) }
                        hideTarget?.alpha = if (overTarget(e, now.width(), now.height())) 1f else 0.7f
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    remove(hideTarget); hideTarget = null
                    if (!moved) { if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick() }
                    else if (e.actionMasked == MotionEvent.ACTION_UP && overTarget(e, now.width(), now.height())) { hideBubble(); actions.bubbleHidden() }
                    else {
                        bubbleAt.x = if (bubbleAt.x + size / 2 < now.width() / 2) 0 else now.width() - size
                        bubbleAt.y = bubbleAt.y.coerceIn(dp(24), (now.height() - size * 2).coerceAtLeast(dp(24)))
                        runCatching { windows.updateViewLayout(v, bubbleAt) }
                        actions.bubbleMoved(bubbleAt.x, bubbleAt.y)
                    }
                }
            }
            true
        }
        if (add(v, bubbleAt)) bubble = v
    }

    private fun overTarget(e: MotionEvent, w: Int, h: Int) = e.rawY > h - dp(150) && abs(e.rawX - w / 2f) < dp(110)

    private fun showHideTarget() {
        val c = themed()
        val v = TextView(c).apply {
            text = "Drop here to hide"; gravity = Gravity.CENTER; setTextColor(c.getColor(R.color.widget_text)); textSize = 16f
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(c.getColor(R.color.widget_background)) }
        }
        val p = params(dp(200), dp(56), LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { y = dp(64) }
        if (add(v, p)) hideTarget = v
    }

    fun hideBubble() { remove(hideTarget); hideTarget = null; remove(bubble); bubble = null }

    // ---- Full screen: Android has no official way to ask, so a one-dot window notes when the status bar disappears.

    fun watchFullScreen(on: Boolean) {
        if (!on) { remove(watcher); watcher = null; return }
        if (watcher != null) return
        val v = View(base)
        v.setOnApplyWindowInsetsListener { _, insets -> actions.fullScreenChanged(!insets.isVisible(WindowInsets.Type.statusBars())); insets }
        if (add(v, params(1, 1, LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE, Gravity.TOP or Gravity.START))) watcher = v
    }

    // ---- Shared look of the note box and the card

    private fun panel(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(12))
        elevation = dp(8).toFloat()
        background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat(); setColor(c.getColor(R.color.widget_background)); setStroke(dp(1), c.getColor(R.color.accent))
        }
    }

    private fun text(c: Context, s: String, size: Float, bold: Boolean = false) = TextView(c).apply {
        text = s; textSize = size; setTextColor(c.getColor(R.color.widget_text)); if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun buttons(c: Context, vararg items: Pair<String, () -> Unit>) = LinearLayout(c).apply {
        gravity = Gravity.END
        items.forEach { (label, action) ->
            addView(Button(c, null, android.R.attr.borderlessButtonStyle).apply {
                text = label; isAllCaps = false; textSize = 16f; minHeight = dp(48); setTextColor(c.getColor(R.color.accent)); setOnClickListener { action() }
            })
        }
    }

    // ---- Note box

    val noteOpen get() = noteBox != null

    fun openNoteBox() {
        if (noteBox != null) return
        val x = bubbleAt.x; val y = bubbleAt.y
        hideBubble()
        val c = themed()
        val input = EditText(c).apply {
            hint = "Write it down. Use #tags if you like."; setText(draft); setSelection(draft.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3; maxLines = 7; gravity = Gravity.TOP; setTextColor(c.getColor(R.color.widget_text))
        }
        fun close(keep: Boolean) {
            draft = if (keep) input.text.toString() else ""
            closeNoteBox(); showBubble(x, y)
        }
        val box = panel(c).apply {
            addView(text(c, "Quick note", 18f, bold = true)); addView(input)
            val speak = "Speak" to { close(keep = true); actions.recordVoice() }
            addView(buttons(c, *(if (voiceOn) arrayOf(speak) else emptyArray()), "Close" to { close(keep = true) }, "Save" to {
                val note = input.text.toString().trim()
                if (note.isEmpty()) close(keep = false) else { actions.saveNote(note); close(keep = false) }
            }))
            // The Back gesture closes the box. What was typed is still there next time.
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { close(keep = true) }
                }
                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
        val p = params(windows.currentWindowMetrics.bounds.width().coerceAtMost(dp(480)) - dp(24), LayoutParams.WRAP_CONTENT, LayoutParams.FLAG_DIM_BEHIND, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            this.y = dp(72); dimAmount = 0.35f
            softInputMode = LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        if (add(box, p)) { noteBox = box; input.requestFocus() } else showBubble(x, y)
    }

    private fun closeNoteBox() { remove(noteBox); noteBox = null }

    // ---- Question card

    fun showCard(app: String, minutes: Long, useful: () -> Unit, closeApp: () -> Unit, carryOn: () -> Unit): Boolean {
        hideCard()
        val c = themed()
        val title = text(c, "Are you doing something useful?", 18f, bold = true)
        val box = panel(c)
        box.addView(text(c, "$app: $minutes minute${if (minutes == 1L) "" else "s"} so far", 14f)); box.addView(title)
        lateinit var first: View
        first = buttons(c, "Yes" to { hideCard(); useful() }, "No" to {
            title.text = "Honest answer. What now?"
            box.removeView(first)
            box.addView(buttons(c, "Close it" to { hideCard(); closeApp() }, "Carry on" to { hideCard(); carryOn() }))
        })
        box.addView(first)
        val p = params(windows.currentWindowMetrics.bounds.width().coerceAtMost(dp(480)) - dp(24), LayoutParams.WRAP_CONTENT, LayoutParams.FLAG_NOT_FOCUSABLE, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { y = dp(48) }
        if (!add(box, p)) return false
        card = box
        return true
    }

    fun hideCard() { remove(card); card = null }

    fun removeAll() { hideCard(); closeNoteBox(); hideBubble(); watchFullScreen(false) }
}
