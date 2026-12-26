package com.nsun5.app.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.nsun5.app.R
import com.nsun5.app.ui.theme.Colors
import com.nsun5.app.ui.theme.dpF
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * High-refresh-rate (up to 120fps) GPU-accelerated 3D parallax background
 * with gyroscope/accelerometer tilt, crisp HD artwork rendering, layered
 * floating ambient particles, and zero per-frame allocations.
 */
class LauncherBackgroundView(context: Context) : FrameLayout(context), SensorEventListener {

    private val artworkView: ImageView
    private val particleView = ParticleOverlayView(context)
    private val scrimView = ScrimOverlayView(context)
    private val dimView = View(context).apply {
        setBackgroundColor(Colors.SubScreenDim)
        alpha = 0f
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var targetTiltX = 0f
    private var targetTiltY = 0f
    private var currentTiltX = 0f
    private var currentTiltY = 0f
    private var isRunning = false
    private var startTimeNs = 0L
    private var lastFrameNs = 0L

    private val maxShiftX = context.dpF(12f)
    private val maxShiftY = context.dpF(8f)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            if (startTimeNs == 0L) startTimeNs = frameTimeNanos
            val dt = if (lastFrameNs == 0L) 0.008f else ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastFrameNs = frameTimeNanos
            val elapsed = (frameTimeNanos - startTimeNs) / 1_000_000_000f

            // Silky exponential smoothing toward sensor input
            val lerp = (1.0f - Math.exp((-6.5 * dt)).toFloat()).coerceIn(0f, 1f)
            currentTiltX += (targetTiltX - currentTiltX) * lerp
            currentTiltY += (targetTiltY - currentTiltY) * lerp

            // Subtle continuous auto-drift
            val autoX = sin(elapsed * 0.45f) * 0.28f
            val autoY = cos(elapsed * 0.34f) * 0.20f
            val cx = (currentTiltX + autoX).coerceIn(-1.1f, 1.1f)
            val cy = (currentTiltY + autoY).coerceIn(-1.1f, 1.1f)

            // Tighter zoom preserves crisp native 2560x1440 HD detail
            val scale = 1.07f + sin(elapsed * 0.30f) * 0.012f
            artworkView.scaleX = scale
            artworkView.scaleY = scale
            artworkView.translationX = -cx * maxShiftX
            artworkView.translationY = -cy * maxShiftY
            artworkView.rotationY = cx * 2.6f
            artworkView.rotationX = -cy * 1.8f

            particleView.updateAndInvalidate(dt, elapsed, cx, cy)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        setBackgroundColor(Colors.MidnightDeep)

        artworkView = ImageView(context).apply {
            setImageResource(R.drawable.bg_artwork)
            scaleType = ImageView.ScaleType.CENTER_CROP
            scaleX = 1.07f
            scaleY = 1.07f
            cameraDistance = resources.displayMetrics.density * 3200f
            // GPU hardware layer keeps 3D matrix transforms locked at 120fps
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
        addView(artworkView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(particleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.FILL))
    }

    fun startMotion() {
        if (isRunning) return
        isRunning = true
        lastFrameNs = 0L
        sensorManager?.let { sm ->
            val sensor = rotationSensor ?: accelSensor
            if (sensor != null) {
                sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    fun stopMotion() {
        if (!isRunning) return
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        sensorManager?.unregisterListener(this)
    }

    fun refreshTheme() {
        particleView.refreshTheme()
    }

    fun setDimmed(dimmed: Boolean, animate: Boolean = true) {
        val target = if (dimmed) 1f else 0f
        dimView.animate().cancel()
        if (animate) {
            dimView.animate().alpha(target).setDuration(220L).start()
        } else {
            dimView.alpha = target
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startMotion()
    }

    override fun onDetachedFromWindow() {
        stopMotion()
        super.onDetachedFromWindow()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                val matrix = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                targetTiltX = (orientation[1] / 0.42f).coerceIn(-1f, 1f)
                targetTiltY = (orientation[2] / 0.42f).coerceIn(-1f, 1f)
            }

            Sensor.TYPE_ACCELEROMETER -> {
                targetTiltX = (event.values[1] / 5.5f).coerceIn(-1f, 1f)
                targetTiltY = ((event.values[2] - 4.0f) / 6.0f).coerceIn(-1f, 1f)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed
    }

    private class ParticleOverlayView(context: Context) : View(context) {
        private class Particle(
            var x: Float,
            var y: Float,
            val depth: Float,
            val radiusPx: Float,
            val speedY: Float,
            val phase: Float,
            val baseAlpha: Float,
        )

        private val particles = ArrayList<Particle>(28)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private var timeSec = 0f
        private var tiltX = 0f
        private var tiltY = 0f
        private var glowColor = Colors.AccentCyanGlow
        private var coreColor = Colors.AccentCyanEdge

        init {
            val rng = Random(77)
            for (i in 0 until 28) {
                val depth = 0.35f + rng.nextFloat() * 0.65f
                particles.add(
                    Particle(
                        x = rng.nextFloat(),
                        y = rng.nextFloat(),
                        depth = depth,
                        radiusPx = context.dpF(1.0f + depth * 2.4f),
                        speedY = 0.014f + depth * 0.025f,
                        phase = rng.nextFloat() * 6.283f,
                        baseAlpha = 0.14f + depth * 0.30f,
                    ),
                )
            }
        }

        fun refreshTheme() {
            glowColor = Colors.AccentCyanGlow
            coreColor = Colors.AccentCyanEdge
            invalidate()
        }

        fun updateAndInvalidate(dt: Float, elapsed: Float, tx: Float, ty: Float) {
            timeSec = elapsed
            tiltX = tx
            tiltY = ty
            for (i in 0 until particles.size) {
                val p = particles[i]
                p.y -= p.speedY * dt
                if (p.y < -0.05f) {
                    p.y = 1.05f
                    p.x = (p.x + 0.37f) % 1.0f
                }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val shiftScaleX = context.dpF(22f)
            val shiftScaleY = context.dpF(14f)
            val swayScale = context.dpF(8f)

            for (i in 0 until particles.size) {
                val p = particles[i]
                val sway = sin(timeSec * (0.7f + p.depth * 0.45f) + p.phase) * swayScale * p.depth
                val px = p.x * w + sway + tiltX * shiftScaleX * p.depth
                val py = p.y * h + tiltY * shiftScaleY * p.depth
                val pulse = 0.65f + 0.35f * sin(timeSec * 1.4f + p.phase)
                val alpha = p.baseAlpha * pulse

                paint.color = Colors.withAlpha(glowColor, alpha * 0.36f)
                canvas.drawCircle(px, py, p.radiusPx * 2.2f, paint)
                paint.color = Colors.withAlpha(coreColor, alpha * 0.92f)
                canvas.drawCircle(px, py, p.radiusPx * 0.68f, paint)
            }
        }
    }

    private class ScrimOverlayView(context: Context) : View(context) {
        private val horizPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val vertPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return

            // Slightly clearer center/right scrim so HD characters stay razor sharp and vibrant
            horizPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    Color.parseColor("#E0020612"),
                    Color.parseColor("#73040C24"),
                    Color.parseColor("#18040C24"),
                    Color.parseColor("#10020612"),
                ),
                floatArrayOf(0f, 0.30f, 0.64f, 1f),
                Shader.TileMode.CLAMP,
            )

            vertPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    Color.parseColor("#4D020714"),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.parseColor("#80020714"),
                ),
                floatArrayOf(0f, 0.16f, 0.82f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, horizPaint)
            canvas.drawRect(0f, 0f, w, h, vertPaint)
        }
    }
}
