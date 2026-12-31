package nsun5.port.touch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.core.content.res.ResourcesCompat
import nsun5.port.R
import nsun5.port.engine.TouchBridge
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@SuppressLint("ViewConstructor")
class NinjaPadView(context: Context, initial: TouchConfig, editing: Boolean = false) : View(context), TouchSurface {

    override var listener: TouchListener? = null

    override var config: TouchConfig = initial
        set(v) {
            field = v
            rebuild()
        }

    override var editing: Boolean = editing
        set(v) {
            if (field == v) return
            field = v
            selected = null
            releaseAll()
            rebuild()
        }

    override var hiddenForPad = false
        set(v) {
            if (field != v) {
                field = v
                if (v) releaseAll()
                invalidate()
            }
        }

    override var suppressed = false
        set(v) {
            if (field != v) {
                field = v
                if (v) releaseAll()
                invalidate()
            }
        }

    override var previewScene: PadScene? = null
        set(v) {
            field = v
            if (v != null) scene = v
        }

    
    private var scene: PadScene = PadScene.FIGHT
        set(v) {
            if (field != v) {
                field = v
                selected = null
                releaseAll()
                rebuild()
            }
        }

    private class El(
        val key: String,
        val ctl: Ctl?,
        val macro: Macro?,
        val kind: CtlKind,
        var cx: Float,
        var cy: Float,
        var w: Float,
        var h: Float,
        var scale: Float,
        var visible: Boolean,
        var opacity: Int,
        var cacheK: Float = -1f,
        var cacheDown: Boolean = false,
        var cacheGlass: Boolean = false,
        var cacheCol: Int = 0,
        var bodyShader: Shader? = null,
        var rimShader: Shader? = null,
        var dpadPath: Path? = null,
        var dpadCx: Float = Float.NaN,
        var dpadCy: Float = Float.NaN,
        var dpadW: Float = Float.NaN,
    ) {
        val round: Boolean get() = kind != CtlKind.DPAD && kind != CtlKind.CROSS && kind != CtlKind.PILL && kind != CtlKind.SHOULDER && kind != CtlKind.SYSTEM
        fun hit(x: Float, y: Float, slack: Float): Boolean =
            if (round) hypot(x - cx, y - cy) <= w / 2 * slack
            else abs(x - cx) <= w / 2 * slack && abs(y - cy) <= h / 2 * slack
    }

    private val dp = resources.displayMetrics.density
    private val els = mutableListOf<El>()
    private var insetL = 0f
    private var insetT = 0f
    private var insetR = 0f
    private var insetB = 0f
    private val safeW get() = (width - insetL - insetR).coerceAtLeast(1f)
    private val safeH get() = (height - insetT - insetB).coerceAtLeast(1f)

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val cut = insets.displayCutout
        insetL = (cut?.safeInsetLeft ?: 0).toFloat()
        insetT = (cut?.safeInsetTop ?: 0).toFloat()
        insetR = (cut?.safeInsetRight ?: 0).toFloat()
        insetB = (cut?.safeInsetBottom ?: 0).toFloat()
        rebuild()
        return super.onApplyWindowInsets(insets)
    }

    private fun baseSize(kind: CtlKind, size: Float): Pair<Float, Float> = when (kind) {
        CtlKind.SHOULDER -> size * 0.67f to size * 0.67f
        CtlKind.PILL, CtlKind.SYSTEM -> size to size * 0.515f
        else -> size to size
    }

    private fun rebuild() {
        val selectedKey = selected?.key
        els.clear()
        if (width <= 0 || height <= 0) return
        val all = config.scale
        fun place(key: String, ctl: Ctl?, macro: Macro?, kind: CtlKind, size: Float, p: Placement) {
            val (bw, bh) = baseSize(kind, size)
            val w = bw * dp * all * p.scale
            val h = bh * dp * all * p.scale
            val mx = (w / 2 + 8 * dp).coerceAtMost(safeW / 2)
            val my = (h / 2 + 6 * dp).coerceAtMost(safeH / 2)
            val cx = (insetL + p.x * safeW).coerceIn(insetL + mx, width - insetR - mx)
            val cy = (insetT + p.y * safeH).coerceIn(insetT + my, height - insetB - my)
            els += El(key, ctl, macro, kind, cx, cy, w, h, p.scale, p.visible, p.opacity)
        }
        val padK = if (config.pro.on && scene == PadScene.FIGHT) config.pro.padSize / 100f else 1f
        for (c in Ctl.entries) {
            if (c == Ctl.OPTIONS || c == Ctl.SCENE) continue
            val p = config.placeOf(scene, c) ?: continue
            if (skinRes(c) == 0 && c.kind != CtlKind.STICK) continue
            if (c == Ctl.SELECT) continue
            val size = if (c.kind == CtlKind.DPAD) c.size * padK else c.size
            place("${scene.name}.${c.name}", c, null, c.kind, size, p)
        }
        selected = selectedKey?.let { k -> els.firstOrNull { it.key == k } }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    private class Track(var el: El?, val downX: Float, val downY: Float, var originX: Float, var originY: Float, var moved: Boolean = false)

    private val tracks = HashMap<Int, Track>()
    private var dpadBits = 0
    private var crossBits = 0
    private var knobX = 0f
    private var knobY = 0f
    private var lx = 128
    private var ly = 128
    private var lastSent = -1L
    private val pressed = HashSet<El>()
    private val pressedAt = HashMap<El, Long>()
    private val players = HashMap<String, Player>()
    private val handler = Handler(Looper.getMainLooper())

    
    private inner class Player(val steps: List<MacroStep>, val repeat: Boolean, val holdLast: Boolean = false) {
        var held = false
        var mask = 0
        private var holdingLast = false
        private val hasDirs = steps.any { it.buttons and Ps2.DIRECTIONS != 0 }
        val ownsDirs get() = hasDirs && !holdingLast
        private var index = 0
        var running = false
            private set
        private val step = object : Runnable {
            override fun run() {
                if (steps.isEmpty()) return finish()
                if (index >= steps.size) {
                    if (holdLast && held) {
                        holdingLast = true
                        mask = steps.last().buttons
                        recompute()
                        return
                    }
                    if (repeat && held) index = 0 else return finish()
                }
                val s = steps[index++]
                mask = s.buttons
                recompute()
                handler.postDelayed(this, s.ms.toLong().coerceAtLeast(16))
            }
        }

        fun start() {
            held = true
            if (running) return
            running = true
            holdingLast = false
            index = 0
            handler.post(step)
        }

        fun release() {
            held = false
            if (holdingLast) finish()
        }

        fun cancel() {
            handler.removeCallbacks(step)
            finish()
        }

        private fun finish() {
            running = false
            holdingLast = false
            mask = 0
            recompute()
        }
    }

    private var lastEngineScene = 0
    private var candidateScene = 0
    private var candidateSince = 0L
    private var talkEndedAt = 0L
    private var engineScene = 0

    private val scenePoll = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            // Menu touch follows the game even though the button layout does not change by itself.
            if (!editing) TouchBridge.scene().let { if (it != 0) engineScene = it }
            if (false && !editing && previewScene == null && config.autoMode) {
                val s = TouchBridge.scene()
                val now = android.os.SystemClock.uptimeMillis()
                if (s != candidateScene) {
                    candidateScene = s
                    candidateSince = now
                }
                val hold = if (s == 1 && lastEngineScene > 1) SCENE_LEAVE_MS else SCENE_HOLD_MS
                if (s != 0 && s != lastEngineScene && now - candidateSince >= hold) {
                    if (lastEngineScene == 4 && s == 3) talkEndedAt = now
                    lastEngineScene = s
                    android.util.Log.i("nsun5", "touch: scene $s")
                    releaseAll()
                    scene = when (s) {
                        1, 4 -> PadScene.MENU
                        3 -> PadScene.CAMPAIGN
                        else -> PadScene.FIGHT
                    }
                }
            }
            handler.postDelayed(this, 100L)
        }
    }

    private fun releaseAll() {
        handler.removeCallbacks(gRepeat); handler.removeCallbacks(gHold); gActive = false; gDir = 0; gPulse = 0
        tracks.clear()
        pressed.clear()
        dpadBits = 0
        crossBits = 0
        knobX = 0f; knobY = 0f
        lx = 128; ly = 128
        players.values.forEach { it.cancel() }
        players.clear()
        recompute()
        invalidate()
    }

    private fun recompute() {
        val macroOwnsDirs = players.values.any { it.running && it.ownsDirs }
        var b = if (macroOwnsDirs) 0 else dpadBits or crossBits
        val sx = if (macroOwnsDirs) 128 else lx
        val sy = if (macroOwnsDirs) 128 else ly
        for (e in pressed) if (e.ctl != null && e.kind != CtlKind.MACRO && e.kind != CtlKind.SYSTEM) b = b or e.ctl.bit
        for (p in players.values) b = b or p.mask
        val packed = (b.toLong() shl 16) or (sx.toLong() shl 8) or sy.toLong()
        if (packed != lastSent) {
            lastSent = packed
            listener?.onPad(b, sx, sy, 128, 128)
        }
        invalidate()
    }

    private fun buzz() {
        if (config.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (suppressed && !editing) return false
        if (config.mode == TouchMode.OFF && !editing) return false
        if (hiddenForPad && !editing) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) hiddenForPad = false
            return true
        }
        if (editing) return editTouch(ev)
        if (config.menuTouch && scene == PadScene.MENU && menuGesture(ev)) return true
        tapWatch(ev) // only watches: the buttons and the stick get every event as usual
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                down(ev.getPointerId(i), ev.getX(i), ev.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) move(ev.getPointerId(i), ev.getX(i), ev.getY(i))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = ev.actionIndex
                up(ev.getPointerId(i), ev.getX(i), ev.getY(i))
            }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    private fun shown(e: El) = e.ctl != Ctl.OUGI && e.ctl != Ctl.SPECIAL_UP && e.ctl != Ctl.SPECIAL_DOWN &&
        e.ctl != Ctl.AWAKEN && (editing || e.visible)

    private var gDownX = 0f
    private var gDownY = 0f
    private var gFingers = 0
    private var gDir = 0
    private var gDone = false
    private var gActive = false
    private var gPulse = 0
    private val gRelease = Runnable { gPulse = 0; if (scene == PadScene.MENU) recomputeMenu() else recompute() }
    private val gRepeat = object : Runnable {
        override fun run() {
            if (gDir == 0) return
            pulse(gDir)
            handler.postDelayed(this, MENU_REPEAT_MS)
        }
    }
    private val gHold = Runnable {
        if (gDone || gDir != 0) return@Runnable
        gDone = true
        pulse(if (gFingers >= 2) Ps2.SQUARE else Ps2.CIRCLE)
    }

    private fun recomputeMenu() {
        val packed = (gPulse.toLong() shl 16) or (128L shl 8) or 128L
        if (packed != lastSent) {
            lastSent = packed
            listener?.onPad(gPulse, 128, 128, 128, 128)
        }
    }

    
    private fun pulse(bits: Int) {
        handler.removeCallbacks(gRelease)
        gPulse = bits
        buzz()
        recomputeMenu()
        handler.postDelayed(gRelease, MENU_PRESS_MS)
    }

    private var tapId = -1
    private var tapX = 0f
    private var tapY = 0f

    // A short, still tap on empty screen outside a fight selects, like the menu gesture does.
    private fun tapWatch(ev: MotionEvent) {
        if (!config.menuTouch || engineScene == 0 || engineScene == 2) { tapId = -1; return }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapId = if (find(ev.x, ev.y) == null) ev.getPointerId(0) else -1
                tapX = ev.x; tapY = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tapId = -1
            MotionEvent.ACTION_UP -> {
                if (ev.getPointerId(0) == tapId && ev.eventTime - ev.downTime < 300 &&
                    hypot(ev.x - tapX, ev.y - tapY) < 18 * dp) {
                    pulse(when (TouchBridge.menuTap(ev.x / width.coerceAtLeast(1), ev.y / height.coerceAtLeast(1))) {
                        1 -> Ps2.UP
                        3 -> Ps2.DOWN
                        else -> Ps2.CROSS
                    })
                }
                tapId = -1
            }
        }
    }

    private fun menuGesture(ev: MotionEvent): Boolean {
        val slide = 18 * dp
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (find(ev.x, ev.y) != null) return false // the buttons keep working
                gActive = true; gDownX = ev.x; gDownY = ev.y; gFingers = 1; gDir = 0; gDone = false
                handler.postDelayed(gHold, MENU_HOLD_MS)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!gActive) return false
                gFingers = maxOf(gFingers, ev.pointerCount)
                gDownX = (0 until ev.pointerCount).map { ev.getX(it) }.average().toFloat()
                gDownY = (0 until ev.pointerCount).map { ev.getY(it) }.average().toFloat()
                handler.removeCallbacks(gHold)
                handler.postDelayed(gHold, MENU_HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gActive) return false
                val x = (0 until ev.pointerCount).map { ev.getX(it) }.average().toFloat()
                val y = (0 until ev.pointerCount).map { ev.getY(it) }.average().toFloat()
                val dx = x - gDownX
                val dy = y - gDownY
                if (gFingers >= 2) {
                    if (!gDone && abs(dx) > slide * 1.5f && abs(dx) > abs(dy)) {
                        gDone = true
                        handler.removeCallbacks(gHold)
                        pulse(if (dx < 0) Ps2.L1 else Ps2.R1)
                    }
                } else if (hypot(dx, dy) > slide) {
                    val dir = if (abs(dx) > abs(dy)) (if (dx < 0) Ps2.LEFT else Ps2.RIGHT) else (if (dy < 0) Ps2.UP else Ps2.DOWN)
                    handler.removeCallbacks(gHold)
                    gDone = true
                    gDownX = x; gDownY = y
                    pulse(dir)
                    if (dir != gDir) {
                        gDir = dir
                        handler.removeCallbacks(gRepeat)
                        handler.postDelayed(gRepeat, MENU_REPEAT_FIRST_MS)
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {}
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!gActive) return false
                gActive = false
                handler.removeCallbacks(gHold)
                handler.removeCallbacks(gRepeat)
                gDir = 0
                if (!gDone && ev.actionMasked == MotionEvent.ACTION_UP) {
                    pulse(when {
                        gFingers >= 3 -> Ps2.START
                        gFingers == 2 -> Ps2.TRIANGLE
                        else -> when (TouchBridge.menuTap(ev.x / width.coerceAtLeast(1), ev.y / height.coerceAtLeast(1))) {
                            1 -> Ps2.UP
                            3 -> Ps2.DOWN
                            else -> Ps2.CROSS
                        }
                    })
                }
            }
        }
        return true
    }

    private fun find(x: Float, y: Float, slack: Float = touchSlack(), kinds: Set<CtlKind>? = null): El? =
        els.filter { shown(it) && (kinds == null || it.kind in kinds) && it.hit(x, y, if (it.kind == CtlKind.DPAD) dpadSlack(slack) else slack) }
            .minByOrNull { hypot(x - it.cx, y - it.cy) }

    private val pro: ProTouch? get() = config.pro.takeIf { it.on }

    
    private fun touchSlack(): Float = pro?.let { it.hit / 100f } ?: 1.12f

    
    private fun slideKinds(): Set<CtlKind> = if (pro?.slideAll == true) SLIDE_ALL else SLIDE_FACE

    
    private fun dpadSlack(slack: Float): Float =
        if (pro != null && scene == PadScene.FIGHT) max(slack, ProTouch.PRO_DPAD_HIT) else slack

    private fun down(id: Int, x: Float, y: Float) {
        var e = find(x, y)
        val t = Track(e, x, y, e?.cx ?: x, e?.cy ?: y)
        val stick = els.firstOrNull { it.kind == CtlKind.STICK && it.visible }
        if (e == null && stick != null && config.sticksFloat && x < width * 0.45f && y > height * 0.3f) {
            e = stick; t.el = stick; t.originX = x; t.originY = y
        }
        if (e != null && e.kind == CtlKind.BUTTON && scene == PadScene.CAMPAIGN &&
            SystemClock.uptimeMillis() - talkEndedAt < TALK_END_GUARD_MS
        ) {
            t.el = null; e = null
        }
        tracks[id] = t
        if (e == null) return
        when (e.kind) {
            CtlKind.DPAD -> {
                steer(e, t, x, y); buzz(); recompute()
            }
            CtlKind.CROSS -> {
                crossBits = crossDir(e, x, y); buzz(); recompute()
            }
            CtlKind.STICK -> stick(e, t, x, y)
            else -> press(e)
        }
    }

    
    private fun press(e: El) {
        if (e.kind == CtlKind.MACRO) {
            val steps = e.macro?.steps ?: e.ctl?.steps ?: return
            val holdLast = e.ctl?.holdLast ?: false
            players.forEach { (k, p) -> if (k != e.key && p.running) p.cancel() }
            players.getOrPut(e.key) { Player(steps, e.macro?.repeat ?: false, holdLast) }.start()
        } else {
            pressedAt[e] = SystemClock.uptimeMillis()
        }
        pressed += e
        buzz()
        recompute()
    }

    
    private fun letGo(t: Track, e: El) {
        when (e.kind) {
            CtlKind.MACRO -> {
                players[e.key]?.release()
                if (tracks.values.none { it !== t && it.el === e }) pressed -= e
                invalidate()
            }
            else -> {
                val left = MIN_HOLD_MS - (SystemClock.uptimeMillis() - (pressedAt[e] ?: 0L))
                if (left > 0L) {
                    handler.postDelayed({
                        if (tracks.values.none { it.el === e } && pressed.remove(e)) recompute()
                    }, left)
                } else if (tracks.values.none { it !== t && it.el === e }) {
                    pressed -= e
                }
                recompute()
            }
        }
    }

    private fun move(id: Int, x: Float, y: Float) {
        val t = tracks[id] ?: return
        val e = t.el
        val kinds = slideKinds()
        if (e == null) {
            find(x, y, 1.0f, kinds)?.takeIf { it.ctl != Ctl.GUARD && it.ctl != Ctl.JUTSU && it.ctl != Ctl.OUGI }?.let { n ->
                t.el = n; press(n)
            }
            return
        }
        when (e.kind) {
            CtlKind.DPAD -> {
                steer(e, t, x, y); recompute()
            }
            CtlKind.CROSS -> {
                val bits = crossDir(e, x, y)
                if (bits != crossBits) {
                    crossBits = bits; buzz(); recompute()
                }
            }
            CtlKind.STICK -> stick(e, t, x, y)
            in kinds -> if (!e.hit(x, y, max(1.25f, touchSlack() + 0.13f))) {
                letGo(t, e)
                val n = find(x, y, 1.0f, kinds)?.takeIf { it.ctl != Ctl.GUARD && it.ctl != Ctl.JUTSU && it.ctl != Ctl.OUGI }
                t.el = n
                if (n != null) press(n)
            }
            else -> {}
        }
    }

    private fun up(id: Int, x: Float, y: Float) {
        val t = tracks.remove(id) ?: return
        val e = t.el ?: return
        when (e.kind) {
            CtlKind.DPAD -> {
                dpadBits = 0; knobX = 0f; knobY = 0f; lx = 128; ly = 128; recompute()
            }
            CtlKind.STICK -> {
                lx = 128; ly = 128; recompute()
            }
            CtlKind.CROSS -> {
                crossBits = 0; recompute()
            }
            CtlKind.SYSTEM -> {
                pressed -= e; invalidate()
                if (e.hit(x, y, 1.3f)) when (e.ctl) {
                    Ctl.MENU -> listener?.onMenu()
                    Ctl.SCENE -> scene = PadScene.entries[(scene.ordinal + 1) % PadScene.entries.size]
                    else -> listener?.onOptions()
                }
            }
            else -> letGo(t, e)
        }
    }

    
    private fun dpadDir(e: El, t: Track, x: Float, y: Float): Int {
        val p = pro
        val r = e.w / 2
        val dx = x - t.originX
        val dy = y - t.originY
        val dead = if (p != null) r * p.dead / 100f else e.w * 0.12f
        if (hypot(dx, dy) < dead) return 0
        return angleBits(dx, dy)
    }

    // The d-pad reads the finger from its own centre, not from where the finger landed.
    private fun crossDir(e: El, x: Float, y: Float): Int {
        val dx = x - e.cx
        val dy = y - e.cy
        return if (hypot(dx, dy) < e.w * 0.08f) 0 else angleBits(dx, dy)
    }

    private fun angleBits(dx: Float, dy: Float): Int {
        val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).let { if (it < 0) it + 360 else it }
        return when {
            a < 30 || a >= 330 -> Ps2.RIGHT
            a < 60 -> Ps2.RIGHT or Ps2.UP
            a < 120 -> Ps2.UP
            a < 150 -> Ps2.UP or Ps2.LEFT
            a < 210 -> Ps2.LEFT
            a < 240 -> Ps2.LEFT or Ps2.DOWN
            a < 300 -> Ps2.DOWN
            else -> Ps2.DOWN or Ps2.RIGHT
        }
    }

    
    private fun steer(e: El, t: Track, x: Float, y: Float) {
        dpadBits = dpadDir(e, t, x, y)
        val r = e.w * 0.40f
        var dx = (x - t.originX) / r
        var dy = (y - t.originY) / r
        val m = hypot(dx, dy)
        if (m > 1f) {
            dx /= m; dy /= m
        }
        val mm = min(m, 1f)
        val dead = pro?.let { it.dead / 100f } ?: 0.15f
        val k = if (mm <= dead || mm <= 0f) 0f else (mm - dead) / (1f - dead) / mm
        dx *= k; dy *= k
        knobX = dx; knobY = dy
        lx = (128 + dx * 127).roundToInt().coerceIn(0, 255)
        ly = (128 + dy * 127).roundToInt().coerceIn(0, 255)
    }

    private fun stick(e: El, t: Track, x: Float, y: Float) {
        val r = e.w * 0.40f
        val p = pro
        var dx = (x - t.originX) / r
        var dy = (y - t.originY) / r
        val m = hypot(dx, dy)
        if (m > 1f) {
            dx /= m; dy /= m
        }
        if (p != null) {
            val dead = p.dead / 100f
            val mm = min(m, 1f)
            val k = if (mm <= dead || mm <= 0f) 0f else (mm - dead) / (1f - dead) / mm
            dx *= k; dy *= k
        }
        lx = (128 + dx * 127).roundToInt().coerceIn(0, 255)
        ly = (128 + dy * 127).roundToInt().coerceIn(0, 255)
        recompute()
    }

    private var selected: El? = null
    private var dragging: Track? = null
    private val toolRects = Array(7) { RectF() }

    private fun editTouch(ev: MotionEvent): Boolean {
        val x = ev.x
        val y = ev.y
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val ti = toolRects.indexOfFirst { it.contains(x, y) }
                if (ti >= 0) {
                    tool(ti); return true
                }
                val e = els.filter { it.hit(x, y, 1.1f) }.minByOrNull { hypot(x - it.cx, y - it.cy) }
                selected = e
                dragging = e?.let { Track(it, x, y, it.cx, it.cy) }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> dragging?.let { t ->
                val e = t.el ?: return true
                val mx = e.w / 2 + 8 * dp
                val my = e.h / 2 + 6 * dp
                e.cx = (t.originX + x - t.downX).coerceIn(insetL + mx, max(insetL + mx, width - insetR - mx))
                e.cy = (t.originY + y - t.downY).coerceIn(insetT + my, max(insetT + my, height - insetB - my))
                // snap to the grid drawn in the editor (measured from the middle, so both sides match)
                e.cx = width / 2f + ((e.cx - width / 2f) / gridStep).roundToInt() * gridStep
                e.cy = height / 2f + ((e.cy - height / 2f) / gridStep).roundToInt() * gridStep
                t.moved = true
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val t = dragging
                dragging = null
                if (t?.moved == true) t.el?.let { store(it) }
            }
        }
        return true
    }

    private val gridStep get() = 24f * dp

    private fun drawGrid(c: Canvas) {
        stroke.strokeWidth = 1f
        for (axis in 0..1) {
            val size = if (axis == 0) width else height
            val mid = size / 2f
            val n = (mid / gridStep).toInt()
            for (i in -n..n) {
                val v = mid + i * gridStep
                stroke.color = if (i == 0) ORANGE else Color.argb(60, 255, 255, 255)
                if (axis == 0) c.drawLine(v, 0f, v, height.toFloat(), stroke)
                else c.drawLine(0f, v, width.toFloat(), v, stroke)
            }
        }
    }

    private fun tool(i: Int) {
        val e = selected
        when (i) {
            0, 1 -> {
                val f = if (i == 0) 1f / 1.1f else 1.1f
                if (e == null) {
                    config = config.copy(scale = (config.scale * f).coerceIn(minOf(0.5f, TouchConfig.DEFAULT_SCALE), TouchConfig.DEFAULT_SCALE))
                    listener?.onConfigChanged(config)
                } else {
                    e.scale = (e.scale * f).coerceIn(0.4f, 1f)
                    store(e)
                }
            }
            2, 3 -> {
                val delta = if (i == 2) -10 else 10
                if (e == null) {
                    config = config.copy(opacity = (config.opacity + delta).coerceIn(10, 100))
                    listener?.onConfigChanged(config)
                } else {
                    e.opacity = (e.opacity + delta).coerceIn(10, 100)
                    store(e)
                }
            }
            4 -> if (e != null) {
                e.visible = !e.visible
                store(e)
            }
            5 -> {
                val prefix = "${scene.name}."
                config = when {
                    e == null -> config.copy(places = config.places.filterKeys { !it.startsWith(prefix) }, scale = TouchConfig.DEFAULT_SCALE, opacity = 50,
                        macros = if (scene == PadScene.MENU) config.macros else config.macros.map { it.copy(place = null) })
                    e.ctl != null -> config.copy(places = config.places - e.key)
                    else -> config.copy(macros = config.macros.map { if ("M:" + it.id == e.key) it.copy(place = null) else it })
                }
                selected = null
                listener?.onConfigChanged(config)
            }
            6 -> {
                selected = null
                listener?.onEditDone()
            }
        }
        invalidate()
    }

    
    private fun store(e: El) {
        val p = Placement(((e.cx - insetL) / safeW).coerceIn(0f, 1f), ((e.cy - insetT) / safeH).coerceIn(0f, 1f), e.scale, e.visible, e.opacity)
        val key = e.key
        config = if (e.ctl != null) config.copy(places = config.places + (key to p))
        else config.copy(macros = config.macros.map { if ("M:" + it.id == key) it.copy(place = p) else it })
        selected = els.firstOrNull { it.key == key }
        listener?.onConfigChanged(config)
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val kanit: Typeface = runCatching { nsun5.port.AppRes.font(context, "kanit_semibold") }.getOrNull() ?: Typeface.DEFAULT_BOLD
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = kanit }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ORANGE
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val path = Path()
    private val rect = RectF()

    private fun a(c: Int, k: Float): Int = Color.argb((Color.alpha(c) * k).roundToInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    override fun onDraw(canvas: Canvas) {
        if (!editing && (suppressed || hiddenForPad || config.mode == TouchMode.OFF)) return
        val alpha = config.opacity / 100f
        if (editing) drawGrid(canvas)
        for (e in els) {
            if (!shown(e)) continue
            val k = if (!e.visible) 0.3f else alpha * (e.opacity / 100f)
            val down = e in pressed || players[e.key]?.held == true
            drawEl(canvas, e, k, down)
            if (editing && e === selected) {
                dash.strokeWidth = 2.5f * dp
                if (e.round) canvas.drawCircle(e.cx, e.cy, e.w / 2 + 6 * dp, dash)
                else canvas.drawRect(e.cx - e.w / 2 - 6 * dp, e.cy - e.h / 2 - 6 * dp, e.cx + e.w / 2 + 6 * dp, e.cy + e.h / 2 + 6 * dp, dash)
            }
        }
        if (editing) drawToolbar(canvas)
    }

    
    private fun drawEl(c: Canvas, e: El, k: Float, down: Boolean) {
        val art = if (sceneNow == PadScene.MENU) null else skinBitmap(e.ctl)
        when (e.kind) {
            CtlKind.DPAD -> drawDpad(c, e, k)
            CtlKind.STICK -> drawStick(c, e, k)
            CtlKind.CROSS -> drawCross(c, e, k)
            CtlKind.SHOULDER, CtlKind.PILL -> if (art != null) drawSkinButton(c, e, art, k, down) else drawPlate(c, e, k, down)
            CtlKind.SYSTEM -> if (art != null) drawSkinButton(c, e, art, k, down) else drawButton(c, e, k, down)
            else -> drawButton(c, e, k, down)
        }
    }

    
    private fun colorOf(e: El): Int = when (e.ctl) {
        Ctl.ATTACK -> ORANGE
        Ctl.JUMP -> SASUKE_LIGHT
        Ctl.CHAKRA -> CHAKRA
        Ctl.ITEM -> LEE
        Ctl.JUTSU -> AMBER
        Ctl.OUGI -> RED
        Ctl.GUARD -> WOOD
        Ctl.AWAKEN -> PURPLE
        Ctl.SPECIAL_UP -> TEAL
        Ctl.SPECIAL_DOWN -> PINK
        null -> AMBER
        else -> STEEL
    }

    

    private val skinArt = HashMap<Int, Bitmap?>()
    private val skinPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun skinRes(ctl: Ctl?): Int = when (ctl) {
        Ctl.ATTACK -> R.drawable.skin_attack
        Ctl.JUMP -> R.drawable.skin_jump
        Ctl.CHAKRA -> R.drawable.skin_chakra
        Ctl.ITEM -> R.drawable.skin_item
        Ctl.JUTSU -> R.drawable.skin_jutsu
        Ctl.GUARD -> R.drawable.skin_guard
        Ctl.ITEM_PREV -> R.drawable.skin_l1
        Ctl.ITEM_NEXT -> R.drawable.skin_r1
        Ctl.DPAD -> R.drawable.skin_dpad
        Ctl.CROSS_PAD -> R.drawable.skin_cross
        Ctl.START -> R.drawable.skin_start
        Ctl.MENU -> R.drawable.skin_menu
        else -> 0
    }

    private fun skinBitmap(ctl: Ctl?): Bitmap? {
        val id = skinRes(ctl)
        if (id == 0) return null
        return skinArt.getOrPut(id) { runCatching { BitmapFactory.decodeResource(resources, id) }.getOrNull() }
    }

    private fun drawSkinButton(c: Canvas, e: El, bmp: Bitmap, k: Float, down: Boolean) {
        val f = if (down) 0.94f else 1f
        skinPaint.alpha = (255 * k).roundToInt().coerceIn(0, 255)
        skinPaint.colorFilter = if (down) android.graphics.PorterDuffColorFilter(Color.argb(90, 255, 160, 40), android.graphics.PorterDuff.Mode.SRC_ATOP) else null
        rect.set(e.cx - e.w / 2 * f, e.cy - e.h / 2 * f, e.cx + e.w / 2 * f, e.cy + e.h / 2 * f)
        c.drawBitmap(bmp, null, rect, skinPaint)
        skinPaint.colorFilter = null
    }

    private fun drawBadge(c: Canvas, e: El, r: Float, k: Float, col: Int, badge: String) {
        val br = r * 0.27f
        val bx = e.cx + r * 0.70f
        val by = e.cy + r * 0.70f
        text.textSize = br * (if (badge.length > 2) 0.85f else 1.15f)
        val bw = max(br * 2, text.measureText(badge) + br * 0.8f)
        rect.set(bx - bw / 2, by - br, bx + bw / 2, by + br)
        fill.color = a(Color.argb(235, 12, 13, 18), k)
        c.drawRoundRect(rect, br, br, fill)
        stroke.color = a(col, 0.8f * k)
        stroke.strokeWidth = 1.2f * dp
        c.drawRoundRect(rect, br, br, stroke)
        text.color = a(Color.WHITE, k)
        val fm = text.fontMetrics
        c.drawText(badge, bx, by - (fm.ascent + fm.descent) / 2, text)
    }

    private fun drawButton(c: Canvas, e: El, k: Float, down: Boolean) {
        val col = colorOf(e)
        val r = e.w / 2 * (if (down) 0.94f else 1f)
        val art = if (sceneNow == PadScene.MENU || e.kind == CtlKind.SYSTEM || e.macro != null) null else skinBitmap(e.ctl)
        if (art != null) {
            drawSkinButton(c, e, art, k, down)
            return
        }
        val glass = config.style == PadStyle.GLASS
        if (editing || e.bodyShader == null || e.cacheK != k || e.cacheDown != down || e.cacheGlass != glass || e.cacheCol != col) {
            e.cacheK = k
            e.cacheDown = down
            e.cacheGlass = glass
            e.cacheCol = col
            e.bodyShader = RadialGradient(
                e.cx - r * 0.3f, e.cy - r * 0.35f, r * 1.3f,
                if (down) a(col, 0.75f * k) else if (glass) a(Color.argb(70, 255, 255, 255), k) else a(Color.argb(200, 30, 33, 44), k),
                if (down) a(col, 0.45f * k) else if (glass) a(Color.argb(25, 255, 255, 255), k) else a(Color.argb(170, 10, 12, 18), k),
                Shader.TileMode.CLAMP,
            )
            e.rimShader = LinearGradient(e.cx, e.cy - r, e.cx, e.cy + r, a(lighten(col), k), a(col, 0.55f * k), Shader.TileMode.CLAMP)
        }
        fill.shader = e.bodyShader
        c.drawCircle(e.cx, e.cy, r, fill)
        fill.shader = null
        stroke.shader = e.rimShader
        stroke.strokeWidth = max(2f * dp, r * 0.07f)
        c.drawCircle(e.cx, e.cy, r - stroke.strokeWidth / 2, stroke)
        stroke.shader = null
        val ink = if (down) Color.rgb(20, 18, 16) else col
        val menuLook = sceneNow == PadScene.MENU && e.ctl != null && e.ctl.bit != 0 && e.kind == CtlKind.BUTTON
        val name = nameOf(e)
        val showName = config.showNames && r >= 26 * dp && !menuLook && e.kind != CtlKind.SYSTEM && e.macro == null
        val iconY = if (showName) e.cy - r * 0.12f else e.cy
        val iconR = r * (if (showName) 0.42f else 0.5f)
        when {
            menuLook -> psSymbol(c, e.ctl!!.bit, e.cx, e.cy, r * 0.42f, a(if (down) ink else Color.WHITE, k))
            e.kind == CtlKind.SYSTEM -> {
                systemIcon(c, e.ctl, e.cx, e.cy, r * 0.5f, a(if (down) ink else Color.WHITE, k))
                if (e.ctl == Ctl.SCENE) {
                    text.textSize = r * 0.42f
                    text.color = a(Color.WHITE, k)
                    c.drawText(sceneName(scene), e.cx, e.cy + r + text.textSize * 1.05f, text)
                }
            }
            else -> icon(c, e, e.cx, iconY, iconR, a(if (down) ink else Color.WHITE, k), a(ink, k))
        }
        if (showName) {
            text.color = a(if (down) Color.rgb(20, 18, 16) else Color.rgb(236, 230, 222), k)
            text.textSize = min(r * 0.25f, r * 1.9f / max(5, name.length))
            c.drawText(name, e.cx, e.cy + r * 0.62f, text)
        }
        val badge = when {
            e.kind == CtlKind.MACRO && e.ctl != null -> e.ctl.steps.filter { it.buttons != 0 }.joinToString("") { Ps2.label(config.skin, it.buttons) }
            e.kind == CtlKind.BUTTON && e.ctl != null && !menuLook -> Ps2.label(config.skin, e.ctl.bit)
            else -> null
        }
        if (badge != null) {
            val br = r * 0.27f
            val bx = e.cx + r * 0.70f
            val by = e.cy + r * 0.70f
            text.textSize = br * (if (badge.length > 2) 0.85f else 1.15f)
            val bw = max(br * 2, text.measureText(badge) + br * 0.8f)
            rect.set(bx - bw / 2, by - br, bx + bw / 2, by + br)
            fill.color = a(Color.argb(235, 12, 13, 18), k)
            c.drawRoundRect(rect, br, br, fill)
            stroke.color = a(col, 0.8f * k)
            stroke.strokeWidth = 1.2f * dp
            c.drawRoundRect(rect, br, br, stroke)
            text.color = a(Color.WHITE, k)
            val fm = text.fontMetrics
            c.drawText(badge, bx, by - (fm.ascent + fm.descent) / 2, text)
        }
    }

    
    private fun drawPlate(c: Canvas, e: El, k: Float, down: Boolean) {
        val col = if ((e.ctl == Ctl.ITEM_PREV || e.ctl == Ctl.ITEM_NEXT) && sceneNow != PadScene.MENU) LEE else STEEL
        val l = e.cx - e.w / 2
        val t = e.cy - e.h / 2
        val rgt = e.cx + e.w / 2
        val b = e.cy + e.h / 2
        val cut = e.h * 0.35f
        path.reset()
        path.moveTo(l + cut, t); path.lineTo(rgt, t); path.lineTo(rgt, b - cut); path.lineTo(rgt - cut, b); path.lineTo(l, b); path.lineTo(l, t + cut); path.close()
        fill.color = if (down) a(col, 0.8f * k) else a(Color.argb(190, 18, 20, 28), k)
        c.drawPath(path, fill)
        stroke.color = a(col, 0.9f * k)
        stroke.strokeWidth = 1.6f * dp
        c.drawPath(path, stroke)
        val label = when (e.ctl) {
            Ctl.ITEM_PREV -> "◀ " + Ps2.label(config.skin, Ps2.L1)
            Ctl.ITEM_NEXT -> Ps2.label(config.skin, Ps2.R1) + " ▶"
            else -> Ps2.label(config.skin, e.ctl?.bit ?: 0)
        }
        text.color = a(if (down) Color.rgb(20, 18, 16) else Color.WHITE, k)
        text.textSize = e.h * 0.42f
        val fm = text.fontMetrics
        val sub = if ((e.ctl == Ctl.ITEM_PREV || e.ctl == Ctl.ITEM_NEXT) && sceneNow != PadScene.MENU && config.showNames) {
            context.getString(R.string.pad_item)
        } else {
            null
        }
        if (sub != null) {
            c.drawText(label, e.cx, e.cy - e.h * 0.06f - (fm.ascent + fm.descent) / 2 - e.h * 0.12f, text)
            text.textSize = e.h * 0.26f
            text.color = a(if (down) Color.rgb(20, 18, 16) else LEE, k)
            c.drawText(sub, e.cx, e.cy + e.h * 0.34f, text)
        } else {
            c.drawText(label, e.cx, e.cy - (fm.ascent + fm.descent) / 2, text)
        }
    }

    
    private fun drawDpad(c: Canvas, e: El, k: Float) {
        val ox = e.cx
        val oy = e.cy
        val s = e.w / 2
        val dpadArt = if (sceneNow == PadScene.MENU) null else skinBitmap(Ctl.DPAD)
        if (dpadArt != null) {
            skinPaint.alpha = (255 * k).roundToInt().coerceIn(0, 255)
            skinPaint.colorFilter = null
            rect.set(ox - s, oy - s, ox + s, oy + s)
            c.drawBitmap(dpadArt, null, rect, skinPaint)
            val tilted = knobX != 0f || knobY != 0f
            val kx = ox + knobX * s * 0.8f
            val ky = oy + knobY * s * 0.8f
            fill.color = a(if (tilted) ORANGE else Color.WHITE, (if (tilted) 0.65f else 0.28f) * k)
            c.drawCircle(kx, ky, s * 0.30f, fill)
            stroke.color = a(Color.WHITE, 0.75f * k)
            stroke.strokeWidth = s * 0.04f
            c.drawCircle(kx, ky, s * 0.30f, stroke)
            return
        }
        val arm = s * 0.36f
        fill.color = a(Color.argb(60, 0, 0, 0), k)
        c.drawCircle(ox, oy, s * 1.02f, fill)
        var v = e.dpadPath
        if (v == null || e.dpadCx != ox || e.dpadCy != oy || e.dpadW != e.w) {
            val vert = Path().apply { addRoundRect(ox - arm, oy - s, ox + arm, oy + s, arm * 0.45f, arm * 0.45f, Path.Direction.CW) }
            val hz = Path().apply { addRoundRect(ox - s, oy - arm, ox + s, oy + arm, arm * 0.45f, arm * 0.45f, Path.Direction.CW) }
            vert.op(hz, Path.Op.UNION)
            e.dpadPath = vert
            e.dpadCx = ox; e.dpadCy = oy; e.dpadW = e.w
            v = vert
        }
        fill.color = a(if (config.style == PadStyle.GLASS) Color.argb(60, 255, 255, 255) else Color.argb(190, 18, 20, 28), k)
        c.drawPath(v, fill)
        stroke.color = a(STEEL, 0.55f * k)
        stroke.strokeWidth = 1.4f * dp
        c.drawPath(v, stroke)
        fun arrow(bit: Int, dx: Float, dy: Float) {
            val on = dpadBits and bit != 0
            val cx = ox + dx * s * 0.68f
            val cy = oy + dy * s * 0.68f
            if (on) {
                fill.color = a(ORANGE, 0.85f * k)
                c.drawCircle(cx, cy, arm * 0.95f, fill)
            }
            val t = arm * 0.5f
            path.reset()
            path.moveTo(cx + dx * t, cy + dy * t)
            path.lineTo(cx - dx * t * 0.6f + dy * t, cy - dy * t * 0.6f + dx * t)
            path.lineTo(cx - dx * t * 0.6f - dy * t, cy - dy * t * 0.6f - dx * t)
            path.close()
            fill.color = a(if (on) Color.rgb(20, 18, 16) else Color.WHITE, k)
            c.drawPath(path, fill)
        }
        arrow(Ps2.UP, 0f, -1f); arrow(Ps2.DOWN, 0f, 1f); arrow(Ps2.LEFT, -1f, 0f); arrow(Ps2.RIGHT, 1f, 0f)
        leaf(c, ox, oy, arm * 1.1f, -40f, a(LEE, 0.8f * k))
    }

    
    private fun drawCross(c: Canvas, e: El, k: Float) {
        val bmp = skinBitmap(Ctl.CROSS_PAD) ?: return
        val s = e.w / 2
        skinPaint.alpha = (255 * k).roundToInt().coerceIn(0, 255)
        skinPaint.colorFilter = null
        rect.set(e.cx - s, e.cy - s, e.cx + s, e.cy + s)
        c.drawBitmap(bmp, null, rect, skinPaint)
        if (crossBits == 0 || editing) return
        // Redraw only the pressed arms with an orange tint (arm areas as fractions of the image).
        skinPaint.colorFilter = android.graphics.PorterDuffColorFilter(Color.argb(150, 255, 140, 30), android.graphics.PorterDuff.Mode.SRC_ATOP)
        fun arm(bit: Int, l: Float, t: Float, r: Float, b: Float) {
            if (crossBits and bit == 0) return
            c.save()
            c.clipRect(rect.left + e.w * l, rect.top + e.w * t, rect.left + e.w * r, rect.top + e.w * b)
            c.drawBitmap(bmp, null, rect, skinPaint)
            c.restore()
        }
        arm(Ps2.UP, 0.33f, 0.08f, 0.67f, 0.47f)
        arm(Ps2.DOWN, 0.33f, 0.53f, 0.67f, 0.92f)
        arm(Ps2.LEFT, 0.08f, 0.33f, 0.47f, 0.67f)
        arm(Ps2.RIGHT, 0.53f, 0.33f, 0.92f, 0.67f)
        skinPaint.colorFilter = null
    }

    private fun drawStick(c: Canvas, e: El, k: Float) {
        val t = tracks.values.firstOrNull { it.el === e }
        val ox = t?.originX ?: e.cx
        val oy = t?.originY ?: e.cy
        val r = e.w / 2
        fill.color = a(if (config.style == PadStyle.GLASS) Color.argb(45, 255, 255, 255) else Color.argb(140, 14, 16, 24), k)
        c.drawCircle(ox, oy, r, fill)
        stroke.color = a(SASUKE_LIGHT, 0.55f * k)
        stroke.strokeWidth = 1.8f * dp
        c.drawCircle(ox, oy, r - stroke.strokeWidth, stroke)
        for (i in 0 until 8) {
            val ang = i * PI / 4
            val x1 = ox + (cos(ang) * r * 0.80f).toFloat()
            val y1 = oy + (sin(ang) * r * 0.80f).toFloat()
            val x2 = ox + (cos(ang) * r * 0.90f).toFloat()
            val y2 = oy + (sin(ang) * r * 0.90f).toFloat()
            c.drawLine(x1, y1, x2, y2, stroke)
        }
        val kx = ox + (lx - 128) / 127f * r * 0.40f
        val ky = oy + (ly - 128) / 127f * r * 0.40f
        fill.shader = RadialGradient(kx - r * 0.12f, ky - r * 0.14f, r * 0.5f, a(Color.rgb(70, 80, 120), k), a(Color.rgb(28, 32, 52), k), Shader.TileMode.CLAMP)
        c.drawCircle(kx, ky, r * 0.42f, fill)
        fill.shader = null
        stroke.color = a(SASUKE_LIGHT, 0.9f * k)
        c.drawCircle(kx, ky, r * 0.42f, stroke)
        leaf(c, kx, ky, r * 0.42f, -40f, a(LEE, 0.9f * k))
    }

    private fun icon(c: Canvas, e: El, x: Float, y: Float, r: Float, color: Int, accent: Int) {
        stroke.color = color
        stroke.strokeWidth = max(1.6f * dp, r * 0.14f)
        fill.color = color
        when (e.ctl) {
            Ctl.ATTACK -> kunai(c, x, y, r, color)
            Ctl.JUMP -> {
                for (i in 0..1) {
                    val oy = y + r * (0.25f - 0.55f * i)
                    path.reset()
                    path.moveTo(x - r * 0.7f, oy + r * 0.35f); path.lineTo(x, oy - r * 0.3f); path.lineTo(x + r * 0.7f, oy + r * 0.35f)
                    c.drawPath(path, stroke)
                }
            }
            Ctl.CHAKRA -> {
                path.reset()
                var first = true
                var ang = 0.0
                while (ang < 4.2 * PI) {
                    val rr = r * (0.08f + 0.9f * (ang / (4.2 * PI)).toFloat())
                    val px = x + (cos(ang) * rr).toFloat()
                    val py = y + (sin(ang) * rr).toFloat()
                    if (first) path.moveTo(px, py) else path.lineTo(px, py)
                    first = false
                    ang += 0.18
                }
                c.drawPath(path, stroke)
            }
            Ctl.ITEM -> shuriken(c, x, y, r, color)
            Ctl.JUTSU -> {
                c.drawCircle(x, y, r * 0.85f, stroke)
                rect.set(x - r * 0.55f, y - r * 0.55f, x + r * 0.55f, y + r * 0.55f)
                for (i in 0 until 3) {
                    c.drawArc(rect, i * 120f, 80f, false, stroke)
                }
                c.drawCircle(x, y, r * 0.14f, fill)
            }
            Ctl.OUGI -> {
                path.reset()
                for (i in 0 until 16) {
                    val ang = i * PI / 8 - PI / 2
                    val rr = if (i % 2 == 0) r else r * 0.45f
                    val px = x + (cos(ang) * rr).toFloat()
                    val py = y + (sin(ang) * rr).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                c.drawPath(path, fill)
            }
            Ctl.GUARD -> {
                val w = r * 1.5f
                val h = r * 0.8f
                rect.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
                c.drawRoundRect(rect, h / 2, h / 2, stroke)
                rect.set(x + w / 2 - h * 0.55f, y - h / 2, x + w / 2 + h * 0.05f, y + h / 2)
                c.drawOval(rect, stroke)
                c.drawLine(x - w * 0.3f, y - h * 0.1f, x + w * 0.05f, y - h * 0.1f, stroke)
            }
            Ctl.SPECIAL_UP, Ctl.SPECIAL_DOWN -> {
                val dir = if (e.ctl == Ctl.SPECIAL_UP) -1f else 1f
                c.drawCircle(x, y, r * 0.95f, stroke)
                for (i in 0..1) {
                    val tip = y + dir * (r * 0.46f - r * 0.5f * i)
                    val base = tip - dir * r * 0.42f
                    path.reset()
                    path.moveTo(x, tip)
                    path.lineTo(x + r * 0.44f, base)
                    path.lineTo(x - r * 0.44f, base)
                    path.close()
                    c.drawPath(path, fill)
                }
            }
            Ctl.AWAKEN -> {
                path.reset()
                path.moveTo(x, y - r)
                path.cubicTo(x + r * 0.9f, y - r * 0.2f, x + r * 0.8f, y + r, x, y + r)
                path.cubicTo(x - r * 0.8f, y + r, x - r * 0.9f, y + r * 0.1f, x - r * 0.25f, y - r * 0.35f)
                path.cubicTo(x - r * 0.1f, y + r * 0.05f, x + r * 0.15f, y - r * 0.4f, x, y - r)
                path.close()
                c.drawPath(path, fill)
            }
            else -> if (e.macro != null) {
                text.color = color
                text.textSize = r * 0.75f
                val fm = text.fontMetrics
                c.drawText(e.macro.name.take(3), x, y - (fm.ascent + fm.descent) / 2, text)
            }
        }
    }

    private fun systemIcon(c: Canvas, ctl: Ctl?, x: Float, y: Float, r: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = max(1.5f * dp, r * 0.16f)
        fill.color = color
        when (ctl) {
            Ctl.MENU -> for (i in -1..1) c.drawLine(x - r * 0.6f, y + i * r * 0.45f, x + r * 0.6f, y + i * r * 0.45f, stroke)
            Ctl.OPTIONS -> {
                c.drawLine(x - r * 0.7f, y - r * 0.35f, x + r * 0.7f, y - r * 0.35f, stroke)
                c.drawLine(x - r * 0.7f, y + r * 0.35f, x + r * 0.7f, y + r * 0.35f, stroke)
                c.drawCircle(x + r * 0.25f, y - r * 0.35f, r * 0.2f, fill)
                c.drawCircle(x - r * 0.3f, y + r * 0.35f, r * 0.2f, fill)
            }
            Ctl.SCENE -> when (scene) {
                PadScene.FIGHT -> {
                    kunai(c, x, y, r * 0.95f, color)
                    c.save(); c.rotate(-90f, x, y); kunai(c, x, y, r * 0.95f, color); c.restore()
                }
                PadScene.CAMPAIGN -> {
                    c.drawLine(x - r, y - r * 0.6f, x + r, y - r * 0.6f, stroke)
                    c.drawLine(x - r * 0.75f, y - r * 0.2f, x + r * 0.75f, y - r * 0.2f, stroke)
                    c.drawLine(x - r * 0.5f, y - r * 0.6f, x - r * 0.5f, y + r * 0.8f, stroke)
                    c.drawLine(x + r * 0.5f, y - r * 0.6f, x + r * 0.5f, y + r * 0.8f, stroke)
                }
                PadScene.MENU -> {
                    rect.set(x - r * 0.75f, y - r * 0.8f, x + r * 0.75f, y + r * 0.8f)
                    c.drawRect(rect, stroke)
                    c.drawLine(x - r * 0.4f, y - r * 0.25f, x + r * 0.4f, y - r * 0.25f, stroke)
                    c.drawLine(x - r * 0.4f, y + r * 0.2f, x + r * 0.2f, y + r * 0.2f, stroke)
                }
            }
            else -> {}
        }
    }

    private fun kunai(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        c.save()
        c.rotate(45f, x, y)
        fill.color = color
        stroke.color = color
        path.reset()
        path.moveTo(x, y - r * 1.05f)
        path.lineTo(x + r * 0.32f, y - r * 0.1f)
        path.lineTo(x, y + r * 0.05f)
        path.lineTo(x - r * 0.32f, y - r * 0.1f)
        path.close()
        c.drawPath(path, fill)
        val sw = stroke.strokeWidth
        stroke.strokeWidth = r * 0.16f
        c.drawLine(x, y + r * 0.05f, x, y + r * 0.62f, stroke)
        stroke.strokeWidth = r * 0.11f
        c.drawCircle(x, y + r * 0.82f, r * 0.2f, stroke)
        stroke.strokeWidth = sw
        c.restore()
    }

    private fun shuriken(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        path.reset()
        for (i in 0 until 4) {
            val ang = i * PI / 2 - PI / 2
            val tip = (x + cos(ang) * r).toFloat() to (y + sin(ang) * r).toFloat()
            val l = ang + PI / 4
            val rr = r * 0.3
            val side = (x + cos(l) * rr).toFloat() to (y + sin(l) * rr).toFloat()
            val b = ang - PI / 4
            val side2 = (x + cos(b) * rr).toFloat() to (y + sin(b) * rr).toFloat()
            val q = (x + cos(ang - 0.35) * r * 0.75).toFloat() to (y + sin(ang - 0.35) * r * 0.75).toFloat()
            path.moveTo(side2.first, side2.second)
            path.quadTo(q.first, q.second, tip.first, tip.second)
            path.lineTo(side.first, side.second)
            path.lineTo(x, y)
            path.close()
        }
        fill.color = color
        c.drawPath(path, fill)
        fill.color = Color.argb(Color.alpha(color), 20, 22, 30)
        c.drawCircle(x, y, r * 0.16f, fill)
    }

    private fun leaf(c: Canvas, x: Float, y: Float, len: Float, deg: Float, color: Int) {
        c.save()
        c.rotate(deg, x, y)
        val h = len / 2
        val w = len * 0.42f
        path.reset()
        path.moveTo(x - h, y)
        path.quadTo(x - h * 0.1f, y - w, x + h, y)
        path.quadTo(x - h * 0.1f, y + w * 0.9f, x - h, y)
        path.close()
        fill.color = color
        c.drawPath(path, fill)
        c.restore()
    }

    private fun psSymbol(c: Canvas, bit: Int, x: Float, y: Float, r: Float, color: Int) {
        if (config.skin != PadSkin.PLAYSTATION) {
            text.color = color
            text.textSize = r * 1.7f
            val fm = text.fontMetrics
            c.drawText(Ps2.label(config.skin, bit), x, y - (fm.ascent + fm.descent) / 2, text)
            return
        }
        stroke.color = color
        stroke.strokeWidth = max(2.5f * dp, r * 0.22f)
        when (bit) {
            Ps2.CROSS -> {
                c.drawLine(x - r, y - r, x + r, y + r, stroke)
                c.drawLine(x - r, y + r, x + r, y - r, stroke)
            }
            Ps2.CIRCLE -> c.drawCircle(x, y, r, stroke)
            Ps2.SQUARE -> c.drawRect(x - r * 0.9f, y - r * 0.9f, x + r * 0.9f, y + r * 0.9f, stroke)
            else -> {
                path.reset()
                path.moveTo(x, y - r * 1.05f)
                path.lineTo(x + r * 1.05f, y + r * 0.75f)
                path.lineTo(x - r * 1.05f, y + r * 0.75f)
                path.close()
                c.drawPath(path, stroke)
            }
        }
    }

    private fun lighten(col: Int): Int = Color.argb(Color.alpha(col), min(255, Color.red(col) + 60), min(255, Color.green(col) + 60), min(255, Color.blue(col) + 60))

    private fun nameOf(e: El): String = e.macro?.name ?: when (e.ctl) {
        Ctl.ATTACK -> context.getString(R.string.pad_attack)
        Ctl.JUMP -> context.getString(R.string.pad_jump)
        Ctl.CHAKRA -> context.getString(R.string.pad_chakra)
        Ctl.ITEM -> context.getString(R.string.pad_item)
        Ctl.JUTSU -> context.getString(R.string.pad_jutsu)
        Ctl.OUGI -> context.getString(R.string.pad_ougi)
        Ctl.GUARD -> context.getString(R.string.pad_guard)
        Ctl.AWAKEN -> context.getString(R.string.pad_awaken)
        Ctl.SPECIAL_UP -> context.getString(R.string.tc_special_up)
        Ctl.SPECIAL_DOWN -> context.getString(R.string.tc_special_down)
        Ctl.ITEM_PREV, Ctl.ITEM_NEXT -> context.getString(R.string.pad_item)
        Ctl.DPAD -> context.getString(R.string.pad_stick)
        Ctl.CROSS_PAD -> "D-pad"
        Ctl.STICK -> context.getString(R.string.pad_stick)
        Ctl.MENU -> context.getString(R.string.touch_ctl_menu)
        Ctl.OPTIONS -> context.getString(R.string.touch_ctl_options)
        Ctl.SCENE -> sceneName(scene)
        Ctl.START -> "Start"
        Ctl.SELECT -> "Select"
        null -> ""
    }

    private fun sceneName(s: PadScene) = context.getString(when (s) {
        PadScene.FIGHT -> R.string.pad_scene_fight
        PadScene.CAMPAIGN -> R.string.pad_scene_campaign
        PadScene.MENU -> R.string.pad_scene_menu
    })

    private fun drawToolbar(c: Canvas) {
        val sel = selected
        val sizePct = if (sel == null) (config.scale / TouchConfig.DEFAULT_SCALE * 100f).roundToInt() else (sel.scale * 100f).roundToInt()
        val alphaPct = if (sel == null) config.opacity else sel.opacity
        val title = if (sel == null) "SEMUA TOMBOL" else nameOf(sel).take(14).uppercase()
        val visLabel = if (sel?.visible == false) "TAMPIL" else "SEMBUNYI"
        val resetLabel = "RESET"
        val doneLabel = "SELESAI"

        val padX = 14f * dp
        val padY = 10f * dp
        val btnH = 38f * dp
        val btnW = 38f * dp
        val gap = 6f * dp
        val groupGap = 14f * dp

        text.textSize = 12f * dp
        val sizeLabelW = 46f * dp
        val alphaLabelW = 46f * dp
        val visW = max(78f * dp, text.measureText(visLabel) + 22f * dp)
        val resetW = max(62f * dp, text.measureText(resetLabel) + 20f * dp)
        val doneW = max(74f * dp, text.measureText(doneLabel) + 24f * dp)

        val rawW = padX * 2 + (btnW * 2 + sizeLabelW + gap * 2) + groupGap + (btnW * 2 + alphaLabelW + gap * 2) + groupGap + visW + gap + resetW + gap + doneW
        val avail = (width - insetL - insetR - 20f * dp).coerceAtLeast(1f)
        val fit = min(1f, avail / rawW)

        val fPadX = padX * fit
        val fPadY = padY * fit
        val fBtnH = btnH * fit
        val fBtnW = btnW * fit
        val fGap = gap * fit
        val fGroupGap = groupGap * fit
        val fSizeLblW = sizeLabelW * fit
        val fAlphaLblW = alphaLabelW * fit
        val fVisW = visW * fit
        val fResetW = resetW * fit
        val fDoneW = doneW * fit
        val headerH = 22f * dp * fit

        val cardW = rawW * fit
        val cardH = headerH + fBtnH + fPadY * 2 + 4f * dp * fit
        val cardX = (width - cardW) / 2f
        val cardY = insetT + 12f * dp

        // Frosted dark glass card docked cleanly at top-center (never covers buttons in center).
        rect.set(cardX, cardY, cardX + cardW, cardY + cardH)
        fill.color = Color.argb(232, 16, 20, 30)
        c.drawRoundRect(rect, 16f * dp * fit, 16f * dp * fit, fill)
        stroke.color = Color.argb(110, 120, 195, 255)
        stroke.strokeWidth = 1.2f * dp
        c.drawRoundRect(rect, 16f * dp * fit, 16f * dp * fit, stroke)

        // Top caption row: target name + group labels
        val capY = cardY + fPadY + 12f * dp * fit
        text.textAlign = Paint.Align.LEFT
        text.color = Color.rgb(120, 210, 255)
        text.textSize = 11f * dp * fit
        c.drawText(title, cardX + fPadX, capY, text)

        var x = cardX + fPadX
        val btnY = cardY + fPadY + headerH

        fun drawPill(index: Int, w: Float, label: String, bg: Int, fg: Int, big: Boolean) {
            toolRects[index].set(x, btnY, x + w, btnY + fBtnH)
            fill.color = bg
            c.drawRoundRect(toolRects[index], 10f * dp * fit, 10f * dp * fit, fill)
            stroke.color = Color.argb(45, 255, 255, 255)
            stroke.strokeWidth = 1f * dp
            c.drawRoundRect(toolRects[index], 10f * dp * fit, 10f * dp * fit, stroke)
            text.textAlign = Paint.Align.CENTER
            text.color = fg
            text.textSize = (if (big) 20f else 11.5f) * dp * fit
            val fm = text.fontMetrics
            c.drawText(label, toolRects[index].centerX(), toolRects[index].centerY() - (fm.ascent + fm.descent) / 2, text)
            x += w + fGap
        }

        fun drawReadout(w: Float, label: String, value: String) {
            val cx = x + w / 2f
            text.textAlign = Paint.Align.CENTER
            text.color = Color.rgb(170, 185, 205)
            text.textSize = 8.5f * dp * fit
            c.drawText(label, cx, btnY + 12f * dp * fit, text)
            text.color = Color.WHITE
            text.textSize = 13f * dp * fit
            c.drawText(value, cx, btnY + fBtnH - 8f * dp * fit, text)
            x += w + fGap
        }

        val btnBg = Color.argb(245, 38, 46, 66)
        // Group 1: Ukuran (Size)
        drawPill(0, fBtnW, "−", btnBg, Color.WHITE, true)
        drawReadout(fSizeLblW, "UKURAN", "$sizePct%")
        drawPill(1, fBtnW, "+", btnBg, Color.WHITE, true)

        x += fGroupGap - fGap
        // Group 2: Opasitas (Opacity)
        drawPill(2, fBtnW, "−", btnBg, Color.WHITE, true)
        drawReadout(fAlphaLblW, "OPASITAS", "$alphaPct%")
        drawPill(3, fBtnW, "+", btnBg, Color.WHITE, true)

        x += fGroupGap - fGap
        // Group 3: Hide/Show, Reset, Done
        val visBg = if (sel != null) ORANGE else Color.argb(140, 38, 46, 66)
        val visFg = if (sel != null) Color.rgb(20, 18, 16) else Color.argb(160, 220, 225, 235)
        drawPill(4, fVisW, visLabel, visBg, visFg, false)
        drawPill(5, fResetW, resetLabel, Color.argb(235, 58, 42, 48), Color.rgb(255, 196, 196), false)
        drawPill(6, fDoneW, doneLabel, Color.rgb(40, 168, 86), Color.WHITE, false)
        text.textAlign = Paint.Align.CENTER
    }

    private var paintScene: PadScene? = null
    private val sceneNow: PadScene get() = paintScene ?: scene

    
    fun paintSample(c: Canvas, ctl: Ctl?, macro: Macro?, cx: Float, cy: Float, size: Float, inScene: PadScene = PadScene.FIGHT) {
        val kind = ctl?.kind ?: CtlKind.MACRO
        val (bw, bh) = baseSize(kind, ctl?.size ?: 58f)
        val k = size / max(bw, bh)
        val e = El("sample", ctl, macro, kind, cx, cy, bw * k, bh * k, 1f, true, 100)
        paintScene = inScene
        try {
            drawEl(c, e, 1f, false)
        } finally {
            paintScene = null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuild()
        handler.removeCallbacks(scenePoll)
        handler.post(scenePoll)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        players.values.forEach { it.cancel() }
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val SCENE_HOLD_MS = 500L
        private const val SCENE_LEAVE_MS = 2500L
        private const val TALK_END_GUARD_MS = 700L
        private const val MIN_HOLD_MS = 80L
        private const val MENU_PRESS_MS = 90L
        private const val MENU_HOLD_MS = 550L
        private const val MENU_REPEAT_FIRST_MS = 380L
        private const val MENU_REPEAT_MS = 150L
        private val ORANGE = Color.rgb(255, 122, 26)
        private val AMBER = Color.rgb(255, 177, 59)
        private val SASUKE_LIGHT = Color.rgb(169, 182, 255)
        private val PURPLE = Color.rgb(124, 92, 196)
        private val CHAKRA = Color.rgb(111, 200, 255)
        private val LEE = Color.rgb(47, 162, 74)
        private val RED = Color.rgb(215, 38, 61)
        private val WOOD = Color.rgb(185, 131, 82)
        private val STEEL = Color.rgb(185, 194, 208)
        private val TEAL = Color.rgb(64, 204, 170)
        private val PINK = Color.rgb(232, 112, 186)

        
        private val SLIDE_FACE = setOf(CtlKind.BUTTON)
        private val SLIDE_ALL = setOf(CtlKind.BUTTON, CtlKind.MACRO, CtlKind.SHOULDER)
    }
}
