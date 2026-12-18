package com.asomi.djezzy

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat

class ShimmerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val shaderMatrix = Matrix()
    private var gradient: LinearGradient? = null
    private var translateX = 0f

    private val animator = ValueAnimator.ofFloat(-1f, 2f).apply {
        duration = 1250L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            translateX = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (visibility == View.VISIBLE && !animator.isRunning) animator.start()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE) {
            if (isAttachedToWindow && !animator.isRunning) animator.start()
        } else {
            animator.cancel()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            rect.set(0f, 0f, w.toFloat(), h.toFloat())
            gradient = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    Color.parseColor("#18243E"),
                    Color.parseColor("#24365C"),
                    Color.parseColor("#2E38BDF8"),
                    Color.parseColor("#18243E")
                ),
                floatArrayOf(0f, 0.35f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            paint.shader = gradient
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val g = gradient ?: return
        shaderMatrix.setTranslate(width * translateX, 0f)
        g.setLocalMatrix(shaderMatrix)
        val r = dpRadius(height)
        canvas.drawRoundRect(rect, r, r, paint)
    }

    private fun dpRadius(h: Int): Float = (h / 2f).coerceAtMost(10f * resources.displayMetrics.density)
}

object Haptics {
    @Volatile
    var enabled: Boolean = true

    fun tap(view: View) {
        if (!enabled) return
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun success(context: Context) {
        if (!enabled) return
        vibratePattern(context, longArrayOf(0, 18, 40, 28))
    }

    fun error(context: Context) {
        if (!enabled) return
        vibratePattern(context, longArrayOf(0, 34, 42, 34))
    }

    @Suppress("DEPRECATION")
    private fun vibratePattern(context: Context, timings: LongArray) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(timings, -1))
            } else {
                val vib = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib?.vibrate(VibrationEffect.createWaveform(timings, -1))
                } else {
                    vib?.vibrate(timings, -1)
                }
            }
        } catch (_: Exception) {}
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.applyTactilePress(onClick: () -> Unit) {
    setOnTouchListener { v, event ->
        if (!v.isEnabled) return@setOnTouchListener false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                Haptics.tap(v)
                v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(85)
                    .setInterpolator(AccelerateDecelerateInterpolator()).start()
            }
            MotionEvent.ACTION_UP -> {
                v.animate().scaleX(1f).scaleY(1f).setDuration(170)
                    .setInterpolator(OvershootInterpolator(1.6f)).start()
                if (event.x >= 0f && event.x <= v.width.toFloat() &&
                    event.y >= 0f && event.y <= v.height.toFloat()
                ) {
                    onClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
            }
        }
        true
    }
}

enum class IslandMode { IDLE, LOADING, SUCCESS, ERROR, SYNC_PENDING, COUNTDOWN }

class DynamicIslandController(
    private val host: ViewGroup,
    private val pill: View,
    private val dot: View,
    private val progress: ProgressBar,
    private val title: TextView,
    private val subtitle: TextView,
    private val badge: TextView
) {
    private var lastMode: IslandMode? = null
    private var lastTitle: String = ""
    private var lastBadge: String = ""

    private val pulseAnim: ObjectAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.35f, 1f).apply {
        duration = 1800L
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        start()
    }

    fun render(mode: IslandMode, mainText: String, subText: String = "", badgeText: String = "") {
        val structuralChange = mode != lastMode || mainText != lastTitle || badgeText != lastBadge
        if (structuralChange) {
            TransitionManager.beginDelayedTransition(host, AutoTransition().setDuration(200L))
            lastMode = mode
            lastTitle = mainText
            lastBadge = badgeText
        }
        val ctx = pill.context
        when (mode) {
            IslandMode.IDLE -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_status_pill_online)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.status_success_text))
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.status_success))
                progress.visibility = View.GONE
            }
            IslandMode.COUNTDOWN -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_badge_indigo)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.accent_indigo))
                progress.visibility = View.GONE
            }
            IslandMode.LOADING -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_badge_cyan)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.accent_cyan))
                dot.visibility = View.GONE
                progress.visibility = View.VISIBLE
            }
            IslandMode.SUCCESS -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_status_pill_online)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.status_success_text))
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.status_success))
                progress.visibility = View.GONE
            }
            IslandMode.ERROR -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_status_pill_error)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.status_error_text))
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.status_error))
                progress.visibility = View.GONE
            }
            IslandMode.SYNC_PENDING -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_status_pill_warn)
                title.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning_text))
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.status_warning))
                progress.visibility = View.GONE
            }
        }
        title.text = mainText
        if (subText.isNotBlank()) {
            subtitle.text = subText
        }
        badge.visibility = if (badgeText.isNotBlank()) View.VISIBLE else View.GONE
        badge.text = badgeText
    }

    fun release() = pulseAnim.cancel()
}
