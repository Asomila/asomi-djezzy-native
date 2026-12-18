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
        duration = 1350L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            translateX = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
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
                0f, 0f, w.toFloat(), h.toFloat() * 0.35f,
                intArrayOf(
                    Color.parseColor("#241E223A"),
                    Color.parseColor("#558B5CF6"),
                    Color.parseColor("#6638BDF8"),
                    Color.parseColor("#241E223A")
                ),
                floatArrayOf(0f, 0.42f, 0.58f, 1f),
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
        canvas.drawRoundRect(rect, height / 2f, height / 2f, paint)
    }
}

object Haptics {
    fun tap(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun success(context: Context) = vibratePattern(context, longArrayOf(0, 22, 45, 36))
    fun error(context: Context) = vibratePattern(context, longArrayOf(0, 40, 50, 40, 50, 40))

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
                v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90)
                    .setInterpolator(AccelerateDecelerateInterpolator()).start()
            }
            MotionEvent.ACTION_UP -> {
                v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                    .setInterpolator(OvershootInterpolator(2.2f)).start()
                if (event.x >= 0f && event.x <= v.width.toFloat() &&
                    event.y >= 0f && event.y <= v.height.toFloat()
                ) {
                    onClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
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

    private val pulseAnim: ObjectAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.25f, 1f).apply {
        duration = 1600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        start()
    }

    fun render(mode: IslandMode, mainText: String, subText: String = "", badgeText: String = "") {
        val structuralChange = mode != lastMode || mainText != lastTitle || badgeText != lastBadge
        if (structuralChange) {
            TransitionManager.beginDelayedTransition(host, AutoTransition().setDuration(240L))
            lastMode = mode
            lastTitle = mainText
            lastBadge = badgeText
        }
        val ctx = pill.context
        when (mode) {
            IslandMode.IDLE -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island)
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.neon_emerald))
                progress.visibility = View.GONE
            }
            IslandMode.COUNTDOWN -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island)
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.neon_purple))
                progress.visibility = View.GONE
            }
            IslandMode.LOADING -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island_sync)
                dot.visibility = View.GONE
                progress.visibility = View.VISIBLE
            }
            IslandMode.SUCCESS -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island_success)
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.neon_emerald))
                progress.visibility = View.GONE
            }
            IslandMode.ERROR -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island_error)
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.neon_pink))
                progress.visibility = View.GONE
            }
            IslandMode.SYNC_PENDING -> {
                pill.background = ContextCompat.getDrawable(ctx, R.drawable.bg_dynamic_island_sync)
                dot.visibility = View.VISIBLE
                dot.background?.mutate()?.setTint(ContextCompat.getColor(ctx, R.color.neon_cyan))
                progress.visibility = View.GONE
            }
        }
        title.text = mainText
        subtitle.visibility = if (subText.isNotBlank()) View.VISIBLE else View.GONE
        subtitle.text = subText
        badge.visibility = if (badgeText.isNotBlank()) View.VISIBLE else View.GONE
        badge.text = badgeText
    }

    fun release() = pulseAnim.cancel()
}
