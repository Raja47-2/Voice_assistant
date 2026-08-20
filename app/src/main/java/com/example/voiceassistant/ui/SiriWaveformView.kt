package com.example.voiceassistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin

class SiriWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var phase = 0f
    private var targetAmplitude = 0.1f
    private var currentAmplitude = 0.1f
    private var isPaused = true

    // Organic Siri wave configurations
    private val waveColors = intArrayOf(
        Color.parseColor("#4A00E0"), // Deep Purple
        Color.parseColor("#8E2DE2"), // Purple
        Color.parseColor("#00FFFF"), // Cyan
        Color.parseColor("#FF007F")  // Hot Pink
    )

    private val waveFrequencies = floatArrayOf(0.7f, 1.2f, 1.8f, 2.5f)
    private val wavePhaseOffsets = floatArrayOf(0f, 1.5f, 3f, 4.5f)
    private val waveBaseAmplitudes = floatArrayOf(1.0f, 0.7f, 0.5f, 0.3f)

    init {
        // Run rendering loops
        phase = 0f
    }

    fun setAmplitude(value: Float) {
        // Value normally ranges between -2.0 and 10.0 (RMS dB)
        // Convert to a positive normalized range 0f -> 1.0f
        val norm = ((value + 2.0f) / 12.0f).coerceIn(0.1f, 1.0f)
        targetAmplitude = norm
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused) return
        isPaused = paused
        if (paused) {
            // Draw one final frame and stop the animation loop
            invalidate()
        } else {
            postInvalidateOnAnimation()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val midY = h / 2f

        // Smooth amplitude changes with a low-pass filter
        currentAmplitude += (targetAmplitude - currentAmplitude) * 0.1f

        // Draw background glowing orb
        val glowRadius = h * 0.35f * currentAmplitude
        val gradient = android.graphics.RadialGradient(
            w / 2f, midY, glowRadius.coerceAtLeast(10f),
            intArrayOf(Color.parseColor("#338E2DE2"), Color.parseColor("#1C00FFFF"), Color.TRANSPARENT),
            floatArrayOf(0.0f, 0.6f, 1.0f),
            android.graphics.Shader.TileMode.CLAMP
        )
        glowPaint.shader = gradient
        canvas.drawCircle(w / 2f, midY, glowRadius * 2f, glowPaint)

        // Draw multiple sine waves
        for (i in waveColors.indices) {
            wavePaint.color = waveColors[i]
            // Scale opacity of smaller/higher frequency waves
            wavePaint.alpha = (255 * (1f - (i * 0.2f))).toInt().coerceIn(50, 255)
            wavePaint.strokeWidth = if (i == 0) 6f else 4f

            val path = Path()
            path.moveTo(0f, midY)

            val freq = waveFrequencies[i]
            val phaseOffset = wavePhaseOffsets[i]
            val baseAmp = waveBaseAmplitudes[i]

            // Calculate height scale
            val maxAmp = (h / 3f) * currentAmplitude * baseAmp

            for (x in 0..width step 4) {
                val xNorm = x.toFloat() / w
                // Apply a bell curve window function so the wave tapers to 0 at left and right edges
                val window = sin(xNorm * Math.PI).toFloat()
                
                // Sine wave formula with phase shifting
                val yNorm = sin(xNorm * Math.PI * 4 * freq + phase + phaseOffset).toFloat()
                val y = midY + (yNorm * maxAmp * window)
                path.lineTo(x.toFloat(), y)
            }
            canvas.drawPath(path, wavePaint)
        }

        // Shift phase for the next frame
        phase += 0.15f
        if (!isPaused) {
            postInvalidateOnAnimation()
        }
    }
}
