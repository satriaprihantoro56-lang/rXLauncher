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
 * Full-bleed HD background artwork with lightweight 3D parallax motion,
 * gyroscope/accelerometer tilt response, layered floating ambient particles,
 * subtle diagonal light sweep, and directional dark scrims.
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

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            if (startTimeNs == 0L) startTimeNs = frameTimeNanos
            val dt = if (lastFrameNs == 0L) 0.016f else ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastFrameNs = frameTimeNanos
            val elapsed = (frameTimeNanos - startTimeNs) / 1_000_000_000f

            // Smooth damping toward sensor tilt
            val lerp = (dt * 4.5f).coerceIn(0f, 1f)
            currentTiltX += (targetTiltX - currentTiltX) * lerp
            currentTiltY += (targetTiltY - currentTiltY) * lerp

            // Gentle continuous floating 3D drift so it moves smoothly even when phone is still
            val autoX = sin(elapsed * 0.42f) * 0.35f
            val autoY = cos(elapsed * 0.31f) * 0.25f
            val combinedX = (currentTiltX + autoX).coerceIn(-1.2f, 1.2f)
            val combinedY = (currentTiltY + autoY).coerceIn(-1.2f, 1.2f)

            val maxShiftX = context.dpF(18f)
            val maxShiftY = context.dpF(12f)
            val breatheScale = 1.11f + sin(elapsed * 0.28f) * 0.015f

            artworkView.scaleX = breatheScale
            artworkView.scaleY = breatheScale
            artworkView.translationX = -combinedX * maxShiftX
            artworkView.translationY = -combinedY * maxShiftY
            artworkView.rotationY = combinedX * 3.4f
            artworkView.rotationX = -combinedY * 2.4f

            particleView.updateAndInvalidate(dt, elapsed, combinedX, combinedY)

            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        setBackgroundColor(Colors.MidnightDeep)

        artworkView = ImageView(context).apply {
            setImageResource(R.drawable.bg_artwork)
            scaleType = ImageView.ScaleType.CENTER_CROP
            scaleX = 1.11f
            scaleY = 1.11f
            cameraDistance = resources.displayMetrics.density * 2400f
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
        particleView.invalidate()
    }

    fun setDimmed(dimmed: Boolean, animate: Boolean = true) {
        val target = if (dimmed) 1f else 0f
        dimView.animate().cancel()
        if (animate) {
            dimView.animate().alpha(target).setDuration(180L).start()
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
                // Landscape orientation mapping
                targetTiltX = (orientation[1] / 0.45f).coerceIn(-1f, 1f)
                targetTiltY = (orientation[2] / 0.45f).coerceIn(-1f, 1f)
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
            val depth: Float, // 0.35 (far) .. 1.0 (near)
            val radiusDp: Float,
            val speedY: Float,
            val phase: Float,
            val baseAlpha: Float,
        )

        private val particles = ArrayList<Particle>(34)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var timeSec = 0f
        private var tiltX = 0f
        private var tiltY = 0f

        init {
            val rng = Random(77)
            for (i in 0 until 34) {
                val depth = 0.32f + rng.nextFloat() * 0.68f
                particles.add(
                    Particle(
                        x = rng.nextFloat(),
                        y = rng.nextFloat(),
                        depth = depth,
                        radiusDp = 1.1f + depth * 2.9f,
                        speedY = 0.012f + depth * 0.026f,
                        phase = rng.nextFloat() * 6.283f,
                        baseAlpha = 0.16f + depth * 0.36f,
                    ),
                )
            }
        }

        fun updateAndInvalidate(dt: Float, elapsed: Float, tx: Float, ty: Float) {
            timeSec = elapsed
            tiltX = tx
            tiltY = ty
            for (p in particles) {
                p.y -= p.speedY * dt
                if (p.y < -0.06f) {
                    p.y = 1.06f
                    p.x = (p.x + 0.37f) % 1.0f
                }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            // Subtle sweeping diagonal aura light
            val sweepCenter = ((timeSec * 0.055f) % 1.6f) - 0.3f
            val sx = w * sweepCenter
            val sweepWidth = w * 0.36f
            sweepPaint.shader = LinearGradient(
                sx - sweepWidth, 0f, sx + sweepWidth, h,
                intArrayOf(
                    Color.TRANSPARENT,
                    Colors.withAlpha(Colors.AccentCyanGlow, 0.06f),
                    Color.TRANSPARENT,
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, sweepPaint)

            // Layered 3D depth floating particles matching active theme
            for (p in particles) {
                val sway = sin(timeSec * (0.7f + p.depth * 0.5f) + p.phase) * context.dpF(10f) * p.depth
                val px = p.x * w + sway + tiltX * context.dpF(26f) * p.depth
                val py = p.y * h + tiltY * context.dpF(16f) * p.depth
                val r = context.dpF(p.radiusDp)
                val pulse = 0.65f + 0.35f * sin(timeSec * 1.4f + p.phase)
                val alpha = p.baseAlpha * pulse

                // Soft outer halo
                paint.color = Colors.withAlpha(Colors.AccentCyanGlow, alpha * 0.38f)
                canvas.drawCircle(px, py, r * 2.4f, paint)
                // Bright core spark
                paint.color = Colors.withAlpha(Colors.AccentCyanEdge, alpha * 0.90f)
                canvas.drawCircle(px, py, r * 0.72f, paint)
            }
        }
    }

    private class ScrimOverlayView(context: Context) : View(context) {
        private val horizPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val vertPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return

            horizPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    Colors.MidnightScrimLeft,
                    Colors.MidnightScrimCenter,
                    Colors.MidnightScrimRight,
                    Colors.MidnightScrimFarRight,
                ),
                floatArrayOf(0f, 0.32f, 0.68f, 1f),
                Shader.TileMode.CLAMP,
            )

            vertPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    Colors.TopVignette,
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Colors.BottomVignette,
                ),
                floatArrayOf(0f, 0.18f, 0.80f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            canvas.drawRect(0f, 0f, w, h, horizPaint)
            canvas.drawRect(0f, 0f, w, h, vertPaint)
        }
    }
}
