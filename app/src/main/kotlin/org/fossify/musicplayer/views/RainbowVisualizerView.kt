package org.fossify.musicplayer.views

import android.content.Context
import android.graphics.*
import android.media.audiofx.Visualizer
import android.util.AttributeSet
import android.view.View

class RainbowVisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    // Текущие амплитуды полос (0f..1f), по одной на каждый цвет радуги
    private val barCount = 7
    private val currentHeights = FloatArray(barCount) { 0.3f }
    private val targetHeights  = FloatArray(barCount) { 0.3f }

    private var visualizer: Visualizer? = null
    private var isRunning = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val w = width.toFloat()
        val h = height.toFloat()
        val barW = w / barCount

        for (i in 0 until barCount) {
            // Плавная интерполяция
            currentHeights[i] += (targetHeights[i] - currentHeights[i]) * 0.18f

            val barH = h * currentHeights[i]
            val left  = i * barW
            val right = left + barW
            val top   = h - barH

            // Рисуем прямоугольник который "оставляет" только часть радуги
            wavePaint.color = Color.BLACK
            canvas.drawRect(left, 0f, right, top, wavePaint)
        }

        if (isRunning) invalidate()
    }

    fun attachToAudioSession(audioSessionId: Int) {
        releaseVisualizer()
        try {
            visualizer = Visualizer(audioSessionId).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1]
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer, waveform: ByteArray, rate: Int) {}
                    override fun onFftDataCapture(v: Visualizer, fft: ByteArray, rate: Int) {
                        updateFromFft(fft)
                    }
                }, Visualizer.getMaxCaptureRate() / 2, false, true)
                enabled = true
            }
            isRunning = true
            invalidate()
        } catch (e: Exception) {
            startIdleAnimation()
        }
    }

    private fun updateFromFft(fft: ByteArray) {
        val chunk = fft.size / barCount
        for (i in 0 until barCount) {
            var sum = 0f
            val start = i * chunk
            val end = minOf(start + chunk, fft.size)
            for (j in start until end) {
                sum += Math.abs(fft[j].toInt()).toFloat()
            }
            targetHeights[i] = 0.1f + (sum / chunk / 128f).coerceIn(0f, 1f) * 0.9f
        }
    }

    private fun startIdleAnimation() {
        isRunning = true
        var tick = 0
        val runnable = object : Runnable {
            override fun run() {
                if (!isRunning) return
                tick++
                for (i in 0 until barCount) {
                    val phase = (tick + i * 12) * 0.06f
                    targetHeights[i] = 0.2f + 0.12f * Math.sin(phase.toDouble()).toFloat()
                }
                invalidate()
                postDelayed(this, 50)
            }
        }
        post(runnable)
    }

    fun releaseVisualizer() {
        try { visualizer?.enabled = false; visualizer?.release() } catch (e: Exception) {}
        visualizer = null
    }

    fun stop() {
        isRunning = false
        releaseVisualizer()
    }

    fun start() {
        if (!isRunning) startIdleAnimation()
    }
}
