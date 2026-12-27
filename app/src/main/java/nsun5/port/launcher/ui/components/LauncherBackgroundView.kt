package nsun5.port.launcher.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
import nsun5.port.R
import nsun5.port.launcher.ui.theme.Colors
import nsun5.port.launcher.ui.theme.dpF
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * True 3D perspective animated launcher background running smoothly up to 120fps:
 * - Layer 1 (Back): Crisp HD artwork with visible 3D perspective tilt (cameraDistance = 1100dp)
 *   and gentle breathing scale.
 * - Layer 2 (Mid-Back): Real 3D receding perspective horizon grid scrolling toward the camera
 *   and rotating with gyro/accelerometer + smooth orbital drift.
 * - Layer 3 (Mid-Front): True 3D tilted orbital energy rings + depth-projected floating chakra
 *   particles traveling along the Z axis toward the viewer with zero per-frame allocations.
 * - Layer 4: Cinematic directional scrim so launcher text stays razor legible.
 */
class LauncherBackgroundView(context: Context) : FrameLayout(context), SensorEventListener {

    private val artworkView: ImageView
    private val scrimView = ScrimOverlayView(context)
    private val scene3DView = Scene3DOverlayView(context)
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
    private var velTiltX = 0f
    private var velTiltY = 0f

    private var isRunning = false
    private var startTimeNs = 0L
    private var lastFrameNs = 0L

    private val maxShiftX = context.dpF(22f)
    private val maxShiftY = context.dpF(14f)

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            if (startTimeNs == 0L) startTimeNs = frameTimeNanos
            val dt = if (lastFrameNs == 0L) {
                0.0083f
            } else {
                ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
            }
            lastFrameNs = frameTimeNanos
            val elapsed = (frameTimeNanos - startTimeNs) / 1_000_000_000f

            // Critically damped spring smoothing for zero jitter at 60/90/120Hz
            val stiffness = 36f
            val damping = 11.5f
            val ax = (targetTiltX - currentTiltX) * stiffness - velTiltX * damping
            val ay = (targetTiltY - currentTiltY) * stiffness - velTiltY * damping
            velTiltX += ax * dt
            velTiltY += ay * dt
            currentTiltX += velTiltX * dt
            currentTiltY += velTiltY * dt

            // Continuous cinematic orbital camera drift even when device lies flat
            val orbitX = sin(elapsed * 0.52f) * 0.38f + sin(elapsed * 0.21f) * 0.16f
            val orbitY = cos(elapsed * 0.41f) * 0.26f

            val camX = (currentTiltX + orbitX).coerceIn(-1.25f, 1.25f)
            val camY = (currentTiltY + orbitY).coerceIn(-1.25f, 1.25f)

            // Back plane: unmistakable 3D perspective tilt via RenderNode (no bitmap re-upload!)
            val scale = 1.14f + sin(elapsed * 0.38f) * 0.015f
            artworkView.scaleX = scale
            artworkView.scaleY = scale
            artworkView.translationX = -camX * maxShiftX
            artworkView.translationY = -camY * maxShiftY
            artworkView.rotationY = camX * 6.8f
            artworkView.rotationX = -camY * 4.6f

            // Update true 3D perspective grid + orbital rings + Z-depth particles
            scene3DView.update(dt, elapsed, camX, camY)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        setBackgroundColor(Colors.MidnightDeep)
        clipChildren = true
        clipToPadding = true

        artworkView = ImageView(context).apply {
            setImageResource(R.drawable.bg_artwork)
            scaleType = ImageView.ScaleType.CENTER_CROP
            scaleX = 1.14f
            scaleY = 1.14f
            // Shorter cameraDistance gives genuine dramatic 3D perspective foreshortening
            cameraDistance = resources.displayMetrics.density * 1100f
        }
        addView(artworkView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scene3DView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
        scene3DView.refreshTheme()
    }

    fun setDimmed(dimmed: Boolean, animate: Boolean = true) {
        val target = if (dimmed) 1f else 0f
        dimView.animate().cancel()
        if (animate) {
            dimView.animate().alpha(target).setDuration(260L).start()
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

    private val rotMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                targetTiltX = (orientation[1] / 0.36f).coerceIn(-1f, 1f)
                targetTiltY = (orientation[2] / 0.36f).coerceIn(-1f, 1f)
            }

            Sensor.TYPE_ACCELEROMETER -> {
                targetTiltX = (event.values[1] / 5.0f).coerceIn(-1f, 1f)
                targetTiltY = ((event.values[2] - 4.0f) / 5.5f).coerceIn(-1f, 1f)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed
    }

    /**
     * Real-time 3D software projection renderer with zero allocations per frame:
     * 1) Scrolling 3D perspective floor grid (PlayStation / anime HUD vibe)
     * 2) 3 tilted 3D orbital energy rings with front/back depth dimming
     * 3) 42 Z-traveling 3D particles with perspective size, glow, and faint constellation lines
     */
    private class Scene3DOverlayView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density

        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.0f * density
        }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val linkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f * density
        }
        private val ringPathFront = Path()
        private val ringPathBack = Path()

        private var glowColor = Colors.AccentCyanGlow
        private var edgeColor = Colors.AccentCyanEdge

        private var timeSec = 0f
        private var camX = 0f
        private var camY = 0f

        // 3D particle arrays (zero GC allocation per frame)
        private val count = 42
        private val px = FloatArray(count)
        private val py = FloatArray(count)
        private val pz = FloatArray(count)
        private val pSpeed = FloatArray(count)
        private val pSize = FloatArray(count)
        private val pPhase = FloatArray(count)

        // Screen-projected cache for constellation links
        private val sx = FloatArray(count)
        private val sy = FloatArray(count)
        private val sVis = BooleanArray(count)
        private val sAlpha = FloatArray(count)

        init {
            val rng = Random(2026)
            for (i in 0 until count) {
                px[i] = (rng.nextFloat() * 2f - 1f) * 1.65f
                py[i] = (rng.nextFloat() * 2f - 1f) * 1.05f
                pz[i] = 0.35f + rng.nextFloat() * 2.45f
                pSpeed[i] = 0.16f + rng.nextFloat() * 0.28f
                pSize[i] = 1.1f + rng.nextFloat() * 2.2f
                pPhase[i] = rng.nextFloat() * 6.283f
            }
        }

        fun refreshTheme() {
            glowColor = Colors.AccentCyanGlow
            edgeColor = Colors.AccentCyanEdge
            invalidate()
        }

        fun update(dt: Float, elapsed: Float, cx: Float, cy: Float) {
            timeSec = elapsed
            camX = cx
            camY = cy

            // Move 3D particles continuously toward the camera along Z
            for (i in 0 until count) {
                pz[i] -= pSpeed[i] * dt
                if (pz[i] <= 0.28f) {
                    pz[i] = 2.80f
                    px[i] = (((px[i] + 1.37f) % 3.30f) - 1.65f)
                    py[i] = (((py[i] + 0.91f) % 2.10f) - 1.05f)
                }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val focal = w * 0.72f
            val vpX = w * 0.56f + camX * w * 0.055f
            val vpY = h * 0.56f + camY * h * 0.045f

            // --- 1. Real 3D receding perspective floor grid ---
            drawPerspectiveFloor(canvas, w, h, focal, vpX, vpY)

            // --- 2. Three tilted 3D orbital energy rings ---
            drawOrbitalRing(
                canvas = canvas,
                cx = w * 0.58f + camX * w * 0.032f,
                cy = h * 0.48f + camY * h * 0.024f,
                radius = h * 0.34f,
                tiltX = 1.12f + camY * 0.28f,
                tiltY = 0.25f + camX * 0.34f,
                spin = timeSec * 0.24f,
                focal = focal,
                strokePx = 1.3f * density,
                alphaScale = 0.28f,
            )
            drawOrbitalRing(
                canvas = canvas,
                cx = w * 0.58f + camX * w * 0.040f,
                cy = h * 0.48f + camY * h * 0.030f,
                radius = h * 0.46f,
                tiltX = -0.92f + camY * 0.24f,
                tiltY = -0.35f + camX * 0.30f,
                spin = -timeSec * 0.17f,
                focal = focal,
                strokePx = 1.0f * density,
                alphaScale = 0.20f,
            )
            drawOrbitalRing(
                canvas = canvas,
                cx = w * 0.58f + camX * w * 0.022f,
                cy = h * 0.48f + camY * h * 0.018f,
                radius = h * 0.58f,
                tiltX = 0.55f + camY * 0.18f,
                tiltY = 0.52f + camX * 0.22f,
                spin = timeSec * 0.11f,
                focal = focal,
                strokePx = 0.85f * density,
                alphaScale = 0.14f,
            )

            // --- 3. True Z-projected 3D floating particles + subtle depth links ---
            val yaw = camX * 0.18f
            val pitch = camY * 0.12f
            val cosYaw = cos(yaw)
            val sinYaw = sin(yaw)
            val cosPitch = cos(pitch)
            val sinPitch = sin(pitch)

            for (i in 0 until count) {
                val x0 = px[i]
                val y0 = py[i] + sin(timeSec * 0.8f + pPhase[i]) * 0.04f
                val z0 = pz[i]

                // Apply camera yaw / pitch rotation in 3D space
                val x1 = x0 * cosYaw - (z0 - 1.4f) * sinYaw
                val z1 = x0 * sinYaw + (z0 - 1.4f) * cosYaw + 1.4f
                val y2 = y0 * cosPitch - (z1 - 1.4f) * sinPitch
                val z2 = y0 * sinPitch + (z1 - 1.4f) * cosPitch + 1.4f

                if (z2 <= 0.20f) {
                    sVis[i] = false
                    continue
                }

                val invZ = 1.0f / z2
                val pxScreen = vpX + x1 * focal * 0.55f * invZ
                val pyScreen = vpY + y2 * focal * 0.55f * invZ

                if (pxScreen < -40f || pxScreen > w + 40f || pyScreen < -40f || pyScreen > h + 40f) {
                    sVis[i] = false
                    continue
                }

                val depthFade = (1.0f - (z2 / 2.95f)).coerceIn(0f, 1f)
                val nearFade = ((z2 - 0.20f) / 0.35f).coerceIn(0f, 1f)
                val twinkle = 0.72f + 0.28f * sin(timeSec * 1.9f + pPhase[i])
                val a = depthFade * nearFade * twinkle

                sx[i] = pxScreen
                sy[i] = pyScreen
                sVis[i] = true
                sAlpha[i] = a

                val rad = (pSize[i] * density * (1.25f * invZ)).coerceIn(0.8f * density, 6.5f * density)
                particlePaint.color = Colors.withAlpha(glowColor, a * 0.24f)
                canvas.drawCircle(pxScreen, pyScreen, rad * 2.5f, particlePaint)
                particlePaint.color = Colors.withAlpha(edgeColor, a * 0.82f)
                canvas.drawCircle(pxScreen, pyScreen, rad * 0.72f, particlePaint)
            }

            // Faint constellation lines between close foreground 3D points
            val maxDist = 110f * density
            val maxDistSq = maxDist * maxDist
            for (i in 0 until count) {
                if (!sVis[i] || sAlpha[i] < 0.28f) continue
                for (j in i + 1 until count) {
                    if (!sVis[j] || sAlpha[j] < 0.28f) continue
                    val dx = sx[i] - sx[j]
                    val dy = sy[i] - sy[j]
                    val dSq = dx * dx + dy * dy
                    if (dSq < maxDistSq) {
                        val frac = 1f - sqrt(dSq) / maxDist
                        val alpha = frac * sAlpha[i] * sAlpha[j] * 0.24f
                        if (alpha > 0.01f) {
                            linkPaint.color = Colors.withAlpha(edgeColor, alpha)
                            canvas.drawLine(sx[i], sy[i], sx[j], sy[j], linkPaint)
                        }
                    }
                }
            }
        }

        private fun drawPerspectiveFloor(
            canvas: Canvas,
            w: Float,
            h: Float,
            focal: Float,
            vpX: Float,
            vpY: Float,
        ) {
            val floorY = 0.72f
            val scroll = (timeSec * 0.55f) % 1.0f
            val zMin = 0.45f
            val zMax = 6.2f
            val halfCols = 7
            val colSpacing = 0.65f

            // Horizontal depth lines scrolling forward toward the camera
            val numRows = 10
            for (r in 0 until numRows) {
                val t = ((r + scroll) / numRows)
                // Quadratic spacing gives true optical perspective density near horizon
                val z = zMax - (t * t) * (zMax - zMin)
                val screenY = vpY + (floorY * focal * 0.62f) / z
                if (screenY < vpY || screenY > h + 20f) continue

                val alpha = (t * t * 0.24f).coerceIn(0.01f, 0.24f)
                gridPaint.color = Colors.withAlpha(glowColor, alpha)
                canvas.drawLine(0f, screenY, w, screenY, gridPaint)
            }

            // Longitudinal rays converging smoothly to the moving 3D vanishing point
            for (c in -halfCols..halfCols) {
                val wx = c * colSpacing - camX * 0.28f
                val xNear = vpX + (wx * focal * 0.62f) / zMin
                val yNear = vpY + (floorY * focal * 0.62f) / zMin
                val xFar = vpX + (wx * focal * 0.62f) / zMax
                val yFar = vpY + (floorY * focal * 0.62f) / zMax
                val edgeFade = 1f - (kotlin.math.abs(c).toFloat() / (halfCols + 1f)) * 0.6f
                gridPaint.color = Colors.withAlpha(edgeColor, 0.14f * edgeFade)
                canvas.drawLine(xFar, yFar, xNear, yNear, gridPaint)
            }
        }

        private fun drawOrbitalRing(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            radius: Float,
            tiltX: Float,
            tiltY: Float,
            spin: Float,
            focal: Float,
            strokePx: Float,
            alphaScale: Float,
        ) {
            ringPathFront.reset()
            ringPathBack.reset()
            val cosTx = cos(tiltX)
            val sinTx = sin(tiltX)
            val cosTy = cos(tiltY)
            val sinTy = sin(tiltY)
            val segments = 56
            var frontStarted = false
            var backStarted = false

            for (i in 0..segments) {
                val ang = spin + (i.toFloat() / segments) * (Math.PI * 2.0).toFloat()
                val rx = cos(ang) * radius
                val ry = sin(ang) * radius
                val rz = 0f

                // Rotate around X then Y
                val y1 = ry * cosTx - rz * sinTx
                val z1 = ry * sinTx + rz * cosTx
                val x2 = rx * cosTy + z1 * sinTy
                val z2 = -rx * sinTy + z1 * cosTy

                val persp = focal / (focal + z2 * 0.72f)
                val sxPt = cx + x2 * persp
                val syPt = cy + y1 * persp

                if (z2 >= 0f) {
                    if (!backStarted) {
                        ringPathBack.moveTo(sxPt, syPt)
                        backStarted = true
                    } else {
                        ringPathBack.lineTo(sxPt, syPt)
                    }
                    frontStarted = false
                } else {
                    if (!frontStarted) {
                        ringPathFront.moveTo(sxPt, syPt)
                        frontStarted = true
                    } else {
                        ringPathFront.lineTo(sxPt, syPt)
                    }
                    backStarted = false
                }
            }

            ringPaint.strokeWidth = strokePx * 0.75f
            ringPaint.color = Colors.withAlpha(glowColor, alphaScale * 0.42f)
            canvas.drawPath(ringPathBack, ringPaint)

            ringPaint.strokeWidth = strokePx * 1.15f
            ringPaint.color = Colors.withAlpha(edgeColor, alphaScale * 0.95f)
            canvas.drawPath(ringPathFront, ringPaint)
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
                    Color.parseColor("#E6020612"),
                    Color.parseColor("#80040C24"),
                    Color.parseColor("#1A040C24"),
                    Color.parseColor("#12020612"),
                ),
                floatArrayOf(0f, 0.30f, 0.64f, 1f),
                Shader.TileMode.CLAMP,
            )

            vertPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    Color.parseColor("#55020714"),
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.parseColor("#8A020714"),
                ),
                floatArrayOf(0f, 0.16f, 0.80f, 1f),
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
