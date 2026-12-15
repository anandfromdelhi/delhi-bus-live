package com.cityzip.live.notifications

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.cityzip.live.MainActivity
import com.cityzip.live.R
import com.cityzip.live.localizedFor
import com.cityzip.live.model.TransitMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class FloatingBubbleState(
    val transitMode: TransitMode,
    val routeBadge: String,
    val currentStopName: String,
    val nextStopName: String,
    val stopsLeft: Int,
    val minutesLeft: Int,
    val doorSide: String? = null,
    val isDelayed: Boolean = false,
    val flashSeq: Long = 0L,
    val flashHeadline: String = "",
    val flashSubline: String = "",
    val isInterchangeFlash: Boolean = false,
)

object FloatingBubbleBridge {
    private val _state = MutableStateFlow<FloatingBubbleState?>(null)
    val state: StateFlow<FloatingBubbleState?> = _state.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    fun update(state: FloatingBubbleState?) {
        _state.value = state
    }

    internal fun setRunning(running: Boolean) {
        _isRunning.value = running
    }

    fun clear() {
        _state.value = null
        _isRunning.value = false
    }
}

/**
 * Displays a draggable compact transit pill over other apps (SYSTEM_ALERT_WINDOW) for both
 * Bus and Metro journeys, auto-expanding and flashing when approaching each station/stop.
 */
class FloatingJourneyBubbleService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private var bubbleView: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var dismissView: TextView? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    private var badgeView: TextView? = null
    private var compactTitleView: TextView? = null
    private var expandedBox: LinearLayout? = null
    private var flashHeadlineView: TextView? = null
    private var flashSublineView: TextView? = null
    private var doorChipView: TextView? = null
    private var bubbleBg: GradientDrawable? = null

    private var collectJob: Job? = null
    private var collapseJob: Job? = null
    private var flashAnimator: ValueAnimator? = null
    private var lastHandledFlashSeq = 0L
    private var isExpanded = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_BUBBLE) {
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            FloatingBubbleBridge.setRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        if (bubbleView == null) {
            createOverlayViews()
        }
        FloatingBubbleBridge.setRunning(true)
        startObservingBridge()
        return START_STICKY
    }

    private fun startObservingBridge() {
        if (collectJob?.isActive == true) return
        collectJob = serviceScope.launch {
            FloatingBubbleBridge.state.collect { state ->
                if (state == null) {
                    bubbleView?.visibility = View.GONE
                } else {
                    bubbleView?.visibility = View.VISIBLE
                    renderState(state)
                }
            }
        }
    }

    private fun renderState(state: FloatingBubbleState) {
        val lCtx = localizedFor()
        if (state.transitMode == TransitMode.BUS) {
            badgeView?.visibility = View.GONE
        } else {
            badgeView?.visibility = View.VISIBLE
            badgeView?.text = state.routeBadge.ifBlank { "M" }
        }
        val compactText = if (state.stopsLeft <= 0) {
            lCtx.getString(R.string.bubble_pill_arriving, state.nextStopName)
        } else if (state.transitMode == TransitMode.METRO) {
            lCtx.getString(R.string.bubble_pill_stns_fmt, state.stopsLeft, state.minutesLeft.coerceAtLeast(1))
        } else {
            lCtx.getString(R.string.bubble_pill_stops_fmt, state.stopsLeft, state.minutesLeft.coerceAtLeast(1))
        }
        compactTitleView?.text = compactText

        val doorLabel = when {
            state.doorSide.equals("LEFT", ignoreCase = true) -> lCtx.getString(R.string.metro_doors_left)
            state.doorSide.equals("RIGHT", ignoreCase = true) -> lCtx.getString(R.string.metro_doors_right)
            else -> ""
        }
        if (doorLabel.isNotEmpty()) {
            doorChipView?.visibility = View.VISIBLE
            doorChipView?.text = doorLabel
        } else {
            doorChipView?.visibility = View.GONE
        }

        if (state.flashSeq > lastHandledFlashSeq && state.flashHeadline.isNotBlank()) {
            lastHandledFlashSeq = state.flashSeq
            flashHeadlineView?.text = state.flashHeadline
            flashSublineView?.text = state.flashSubline
            expandAndFlash(isInterchange = state.isInterchangeFlash)
        } else if (!isExpanded) {
            expandedBox?.visibility = View.GONE
        }
    }

    private fun expandAndFlash(isInterchange: Boolean) {
        isExpanded = true
        expandedBox?.visibility = View.VISIBLE
        flashAnimator?.cancel()

        val startBg = Color.parseColor("#0F172A")
        val peakBg = if (isInterchange) Color.parseColor("#B45309") else Color.parseColor("#047857")
        val strokeCol = if (isInterchange) Color.parseColor("#FBBF24") else Color.parseColor("#34D399")
        bubbleBg?.setStroke(dp(2), strokeCol)

        flashAnimator = ValueAnimator.ofObject(ArgbEvaluator(), startBg, peakBg, startBg).apply {
            duration = 950L
            repeatCount = 4
            addUpdateListener { anim ->
                val color = anim.animatedValue as Int
                bubbleBg?.setColor(color)
            }
            start()
        }

        collapseJob?.cancel()
        collapseJob = serviceScope.launch {
            delay(5_500L)
            collapseBubble()
        }
    }

    private fun collapseBubble() {
        isExpanded = false
        flashAnimator?.cancel()
        bubbleBg?.setColor(Color.parseColor("#0F172A"))
        bubbleBg?.setStroke(dp(1.5f), Color.parseColor("#38BDF8"))
        expandedBox?.visibility = View.GONE
    }

    private fun createOverlayViews() {
        val dm = resources.displayMetrics
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.parseColor("#0F172A"))
            setStroke(dp(1.5f), Color.parseColor("#38BDF8"))
        }
        bubbleBg = bg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_stat_bus)
            setColorFilter(Color.parseColor("#38BDF8"))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                marginEnd = dp(6)
            }
        }

        val badge = TextView(this).apply {
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#B9FBC0"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(6)
            }
        }
        badgeView = badge

        val compactTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        compactTitleView = compactTitle

        headerRow.addView(iconView)
        headerRow.addView(badge)
        headerRow.addView(compactTitle)
        root.addView(headerRow)

        val expBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, dp(2))
        }
        val headline = TextView(this).apply {
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        flashHeadlineView = headline

        val subline = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        flashSublineView = subline

        val doorChip = TextView(this).apply {
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#BAE6FD"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(5)
            }
        }
        doorChipView = doorChip

        expBox.addView(headline)
        expBox.addView(subline)
        expBox.addView(doorChip)
        root.addView(expBox)
        expandedBox = expBox

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = (dm.heightPixels * 0.22f).toInt()
        }
        bubbleParams = params
        bubbleView = root

        // Bottom dismiss drop-target shown while dragging
        val dismissTarget = TextView(this).apply {
            text = "×"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#DC2626"))
                setStroke(dp(2), Color.WHITE)
            }
        }
        val dParams = WindowManager.LayoutParams(
            dp(52),
            dp(52),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(42)
        }
        dismissView = dismissTarget
        dismissParams = dParams

        attachDragListener(root, params, dm.widthPixels, dm.heightPixels)

        runCatching {
            windowManager.addView(dismissTarget, dParams)
            windowManager.addView(root, params)
        }.onFailure {
            stopOverlayAndSelf()
        }
    }

    private fun attachDragListener(
        view: View,
        params: WindowManager.LayoutParams,
        screenW: Int,
        screenH: Int,
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > dp(8)) {
                        dragging = true
                        dismissView?.visibility = View.VISIBLE
                    }
                    if (dragging) {
                        params.x = (initialX + dx).coerceIn(0, (screenW - view.width).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(dp(24), (screenH - dp(80)).coerceAtLeast(dp(40)))
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dismissView?.visibility = View.GONE
                    if (!dragging) {
                        openActiveJourneyInApp()
                    } else {
                        val droppedNearBottom = event.rawY >= screenH * 0.82f &&
                            abs(event.rawX - screenW * 0.5f) <= dp(72)
                        if (droppedNearBottom) {
                            stopOverlayAndSelf()
                        } else {
                            // Snap softly to left or right edge
                            val midX = params.x + view.width / 2
                            params.x = if (midX < screenW / 2) {
                                dp(10)
                            } else {
                                (screenW - view.width - dp(10)).coerceAtLeast(dp(10))
                            }
                            runCatching { windowManager.updateViewLayout(view, params) }
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun openActiveJourneyInApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(JourneyNotifier.EXTRA_OPEN_JOURNEY, true)
        }
        runCatching { startActivity(intent) }
    }

    private fun stopOverlayAndSelf() {
        removeOverlayViews()
        FloatingBubbleBridge.setRunning(false)
        stopSelf()
    }

    private fun removeOverlayViews() {
        collapseJob?.cancel()
        flashAnimator?.cancel()
        bubbleView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        dismissView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        bubbleView = null
        dismissView = null
    }

    override fun onDestroy() {
        collectJob?.cancel()
        removeOverlayViews()
        FloatingBubbleBridge.setRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int = dp(value.toFloat())

    private fun dp(value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            resources.displayMetrics,
        ).toInt()
    }

    companion object {
        const val ACTION_STOP_BUBBLE = "com.cityzip.live.action.STOP_BUBBLE"

        fun startIfAllowed(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, FloatingJourneyBubbleService::class.java)
            return runCatching {
                context.startService(intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FloatingJourneyBubbleService::class.java))
            }
            FloatingBubbleBridge.setRunning(false)
        }
    }
}
