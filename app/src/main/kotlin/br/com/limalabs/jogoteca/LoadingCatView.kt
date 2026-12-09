package br.com.limalabs.jogoteca

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator

/** Renders the cat mascot without blocking navigation or delaying launch. */
internal class LoadingCatView(context: Context, private val showDots: Boolean = true) : View(context) {
    private val artwork: Bitmap by lazy(LazyThreadSafetyMode.NONE) {
        BitmapFactory.decodeResource(resources, R.drawable.jogoteca_cat,
            BitmapFactory.Options().apply { inSampleSize = 4 })
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val logoBounds = RectF(0f, 0f, ART_SIZE, ART_SIZE)
    private val outline = Path()
    private val thumb = Path()
    private val crease = Path()
    private val winkLine = Path().apply {
        moveTo(449f, 552f)
        cubicTo(475f, 529f, 510f, 536f, 539f, 565f)
    }
    private var phase = 0f
    private var loading = false
    private var greeting = false
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setLoading(loading: Boolean) {
        this.loading = loading
        syncAnimation()
    }

    fun playGreeting() {
        if (loading || greeting) return
        greeting = true
        syncAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        syncAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncAnimation()
    }

    private fun syncAnimation() {
        if ((!loading && !greeting) || !isAttachedToWindow || !isShown || windowVisibility != VISIBLE ||
            !ValueAnimator.areAnimatorsEnabled()) {
            stopAnimation()
            return
        }
        if (animator != null) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (greeting) 2200L else 1500L
            startDelay = if (greeting) 530L else 0L
            repeatCount = if (greeting) 0 else ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (animator !== animation) return
                    animator = null
                    greeting = false
                    phase = 0f
                    invalidate()
                }
            })
        }
        animator?.start()
    }

    private fun stopAnimation() {
        greeting = false
        val running = animator
        animator = null
        running?.cancel()
        if (phase != 0f) {
            phase = 0f
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        drawAtPhase(canvas, phase)
    }

    internal fun drawAtPhase(canvas: Canvas, progress: Float) {
        val dotBand = if (showDots) minOf(height * .24f, 16f * resources.displayMetrics.density) else 0f
        val logoHeight = height - dotBand
        val side = minOf(width.toFloat(), logoHeight)
        if (side <= 0f) return
        val frame = canvas.save()
        canvas.translate((width - side) / 2f, (logoHeight - side) / 2f)
        canvas.scale(side / ART_SIZE, side / ART_SIZE)
        // Keep the original art square and clip its old icon background to a round badge.
        outline.rewind()
        outline.addCircle(ART_SIZE / 2f, ART_SIZE / 2f, ART_SIZE / 2f, Path.Direction.CW)
        canvas.clipPath(outline)
        paint.alpha = 255
        canvas.drawBitmap(artwork, null, logoBounds, paint)

        val wink = if (showDots) beat(progress, .035f, .180f, .055f) else beat(progress, .05f, .81f, .14f)
        // The cat faces us: its right eye is on the viewer's left.
        if (wink > 0f) drawWink(canvas, wink)
        val tap = if (showDots) {
            maxOf(beat(progress, .070f, .255f, .065f), beat(progress, .335f, .475f, .055f))
        } else {
            maxOf(beat(progress, .15f, .65f, .12f), beat(progress, .67f, .92f, .07f))
        }
        if (tap > 0f) drawThumb(canvas, tap)

        canvas.restoreToCount(frame)
        if (showDots) drawLoadingDots(canvas, dotBand, progress)
    }

    private fun drawLoadingDots(canvas: Canvas, band: Float, progress: Float) {
        val diameter = band * .32f
        val y = height - band / 2f
        for (i in 0..2) {
            val start = i * .20f
            val wave = beat(progress, start, start + .36f, .15f)
            paint.color = FUR
            paint.alpha = (140 + 115 * wave).toInt()
            canvas.drawCircle(width / 2f + (i - 1) * diameter * 2.25f, y,
                diameter * (.5f + .11f * wave), paint)
        }
    }

    private fun drawWink(canvas: Canvas, amount: Float) {
        // Hide only the eye; the other eye, the ears and the face remain untouched.
        paint.color = FUR
        paint.alpha = (255 * amount).toInt()
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(431f, 497f, 555f, 613f, 12f, 12f, paint)
        paint.color = EYE_INK
        paint.alpha = (255 * amount).toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (showDots) 12f else 23f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(winkLine, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawThumb(canvas: Canvas, amount: Float) {
        val tip = 832f - 56f * amount
        // A thumb attached to the original paw reaches the face button, then retracts.
        thumb.rewind()
        thumb.moveTo(902f, 853f)
        thumb.cubicTo(866f, 845f, tip + 18f, 839f, tip, 855f)
        thumb.cubicTo(tip - 10f, 867f, tip - 5f, 878f, tip + 13f, 883f)
        thumb.cubicTo(tip + 39f, 890f, 876f, 885f, 897f, 877f)
        thumb.close()
        paint.color = EYE_INK
        paint.alpha = (255 * amount).toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 11f
        canvas.drawPath(thumb, paint)
        paint.color = FUR
        paint.alpha = (255 * amount).toInt()
        paint.style = Paint.Style.FILL
        canvas.drawPath(thumb, paint)

        // Redraw a short crease so the thumb still reads as a paw.
        crease.rewind()
        crease.moveTo(883f, 881f)
        crease.quadTo(862f, 884f, 851f, 891f)
        paint.color = EYE_INK
        paint.alpha = (255 * amount).toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 7f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(crease, paint)
        paint.style = Paint.Style.FILL
    }

    private fun beat(t: Float, from: Float, to: Float, edge: Float): Float {
        val x = minOf((t - from) / edge, (to - t) / edge).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private companion object {
        const val ART_SIZE = 1254f
        val FUR = 0xffd7c1fd.toInt()
        val EYE_INK = 0xff161122.toInt()
    }
}
