package com.cygnus.telemetry

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Choreographer
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Unified cluster gauge rendering all 4 themes with shared spring physics:
 *  - THEME_1: 240° single RPM arc wrapping Speed + ×1000 rpm
 *  - THEME_2: Horizontal segmented RPM bar + clean digital speed/rpm
 *  - THEME_3: Dual round dials (left RPM, right Speed) + center Coolant & Voltage
 *  - THEME_4: Center large RPM dial with crisp white pointer + left Coolant & right Voltage dials
 *
 * Strictly zero gradients, zero glow, tabular numerals, disconnected gray-out,
 * cold-engine coolant color, and amber abnormal warnings.
 */
class ClusterGaugeView(
    context: Context,
    private var tokens: ClusterThemeTokens,
) : View(context), Choreographer.FrameCallback {

    companion object {
        private const val MAX_RPM = 10000f
        private const val REDLINE_RPM = 9000f
        private const val MAX_SPEED = 140f
        private const val START_ANGLE = 150f
        private const val SWEEP_TOTAL = 240f
    }

    private var targetRpm = 0f
    private var currentRpm = 0f
    private var velocityRpm = 0f
    private var lastFrameNanos = 0L
    private var springRunning = false

    private var speedKmh = 0
    private var coolantC: Int? = null
    private var batteryV: Float? = null
    private var connected = false
    private var compactLandscape = false

    private val rect = RectF()
    private val rect2 = RectF()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        fontFeatureSettings = "tnum"
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density
    private fun sp(v: Float): Float = v * resources.displayMetrics.scaledDensity

    fun setThemeTokens(newTokens: ClusterThemeTokens) {
        tokens = newTokens
        invalidate()
    }

    fun setLandscapeMode(landscape: Boolean) {
        compactLandscape = landscape
        invalidate()
    }

    fun setConnected(isConn: Boolean) {
        if (connected != isConn) {
            connected = isConn
            invalidate()
        }
    }

    fun updateTelemetry(
        rpm: Int,
        speed: Int,
        coolant: Int? = null,
        voltage: Float? = null,
        immediate: Boolean = false,
    ) {
        speedKmh = speed
        coolantC = coolant
        batteryV = voltage
        val clamped = rpm.toFloat().coerceIn(0f, MAX_RPM)
        targetRpm = if (!immediate && targetRpm < 2100f && clamped < 2100f && abs(clamped - targetRpm) < 30f) {
            targetRpm * 0.85f + clamped * 0.15f
        } else {
            clamped
        }

        if (immediate) {
            currentRpm = targetRpm
            velocityRpm = 0f
            invalidate()
        } else if (!springRunning) {
            springRunning = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!springRunning) return
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameTimeNanos
            Choreographer.getInstance().postFrameCallback(this)
            return
        }
        val dt = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = frameTimeNanos

        val force = 190f * (targetRpm - currentRpm) - 26f * velocityRpm
        velocityRpm += force * dt
        currentRpm = (currentRpm + velocityRpm * dt).coerceIn(0f, MAX_RPM)
        invalidate()

        if (abs(targetRpm - currentRpm) < 3f && abs(velocityRpm) < 8f) {
            currentRpm = targetRpm
            velocityRpm = 0f
            springRunning = false
            invalidate()
        } else {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        springRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    private fun coolantColor(temp: Int?): Int = when {
        !connected || temp == null -> tokens.textMuted
        temp >= 105 -> tokens.amber
        temp >= 85 -> tokens.textPrimary
        temp >= 65 -> tokens.warmMid
        else -> tokens.coldBlue
    }

    private fun voltageColor(v: Float?): Int = when {
        !connected || v == null -> tokens.textMuted
        v < 11.8f -> tokens.amber
        else -> tokens.textPrimary
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        when (tokens.id) {
            ClusterThemeId.THEME_1 -> drawTheme1Arc(canvas)
            ClusterThemeId.THEME_2 -> drawTheme2Bar(canvas)
            ClusterThemeId.THEME_3 -> drawTheme3DualDial(canvas)
            ClusterThemeId.THEME_4 -> drawTheme4TripleDial(canvas)
        }
    }

    // -------------------------------------------------------------------------
    // 1. THEME 1: 240° arc wrapping Speed + ×1000 rpm
    // -------------------------------------------------------------------------
    private fun drawTheme1Arc(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val strokeW = dp(if (compactLandscape) 11f else 13f)
        val outerPad = dp(if (compactLandscape) 24f else 28f)
        val diameter = min(w - outerPad * 2f, h * 1.06f - outerPad)
        val radius = (diameter / 2f).coerceAtLeast(dp(40f))
        val cx = w / 2f
        val cy = h * (if (compactLandscape) 0.56f else 0.54f)

        rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
        val normalSweep = (REDLINE_RPM / MAX_RPM) * SWEEP_TOTAL
        val redStart = START_ANGLE + normalSweep

        strokePaint.strokeWidth = strokeW
        strokePaint.color = tokens.track
        canvas.drawArc(rect, START_ANGLE, normalSweep, false, strokePaint)
        strokePaint.color = tokens.trackRed
        canvas.drawArc(rect, redStart, SWEEP_TOTAL - normalSweep, false, strokePaint)

        val activeSweep = (currentRpm / MAX_RPM) * SWEEP_TOTAL
        if (activeSweep > 0.2f) {
            strokePaint.color = if (connected) tokens.accent else tokens.textMuted
            canvas.drawArc(rect, START_ANGLE, min(activeSweep, normalSweep), false, strokePaint)
            if (activeSweep > normalSweep) {
                strokePaint.color = if (connected) tokens.redline else tokens.textMuted
                canvas.drawArc(rect, redStart, activeSweep - normalSweep, false, strokePaint)
            }
        }

        // Ticks every 1000, numerals every 2000
        numPaint.typeface = tokens.numMed
        numPaint.textSize = sp(if (compactLandscape) 11f else 12f)
        val innerEdge = radius - strokeW / 2f
        val labelR = radius + strokeW / 2f + dp(if (compactLandscape) 13f else 15f)
        for (step in 0..10) {
            val isMajor = step % 2 == 0
            val rad = Math.toRadians((START_ANGLE + (step / 10f) * SWEEP_TOTAL).toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val r0 = innerEdge - dp(2f)
            val r1 = r0 - dp(if (isMajor) 9f else 5f)
            strokePaint.strokeWidth = dp(if (isMajor) 1.8f else 1.2f)
            strokePaint.color = if (step >= 9 && connected) tokens.redline else tokens.tickColor
            canvas.drawLine(cx + r0 * cosA, cy + r0 * sinA, cx + r1 * cosA, cy + r1 * sinA, strokePaint)

            if (isMajor) {
                numPaint.color = when {
                    step == 10 && connected -> tokens.redline
                    connected -> tokens.textSecondary
                    else -> tokens.textMuted
                }
                val ly = cy + labelR * sinA - (numPaint.ascent() + numPaint.descent()) / 2f
                canvas.drawText(step.toString(), cx + labelR * cosA, ly, numPaint)
            }
        }

        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = sp(11f)
        textPaint.color = tokens.textMuted
        canvas.drawText("×1000 rpm", cx, cy + radius * 0.72f, textPaint)

        // Center Speed & RPM
        numPaint.typeface = tokens.numBold
        numPaint.textSize = sp(if (compactLandscape) 60f else 74f)
        numPaint.color = if (connected) tokens.textPrimary else tokens.textMuted
        val speedY = cy + dp(if (compactLandscape) 6f else 10f)
        canvas.drawText(speedKmh.toString(), cx, speedY, numPaint)

        textPaint.textSize = sp(12f)
        textPaint.color = if (connected) tokens.textSecondary else tokens.textMuted
        canvas.drawText("km/h", cx, speedY + dp(18f), textPaint)

        numPaint.typeface = tokens.numMed
        numPaint.textSize = sp(if (compactLandscape) 16f else 18f)
        numPaint.color = when {
            !connected -> tokens.textMuted
            currentRpm >= REDLINE_RPM -> tokens.redline
            else -> tokens.textSecondary
        }
        canvas.drawText("${currentRpm.toInt()} rpm", cx, speedY + dp(40f), numPaint)
    }

    // -------------------------------------------------------------------------
    // 2. THEME 2: Horizontal RPM bar + sharp geometric readouts
    // -------------------------------------------------------------------------
    private fun drawTheme2Bar(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = dp(20f)
        val barW = (w - padX * 2f).coerceAtLeast(dp(80f))
        val barH = dp(if (compactLandscape) 20f else 26f)
        val barTop = h * (if (compactLandscape) 0.22f else 0.24f)
        val barBottom = barTop + barH

        // Scale numbers 0..10 above horizontal bar
        numPaint.typeface = tokens.numMed
        numPaint.textSize = sp(11f)
        numPaint.textAlign = Paint.Align.CENTER
        for (step in 0..10) {
            val x = padX + barW * (step / 10f)
            val isMajor = step % 2 == 0
            strokePaint.strokeWidth = dp(if (isMajor) 1.5f else 1f)
            strokePaint.color = if (step >= 9 && connected) tokens.redline else tokens.tickColor
            canvas.drawLine(x, barTop - dp(if (isMajor) 7f else 4f), x, barTop - dp(1f), strokePaint)
            if (isMajor) {
                numPaint.color = when {
                    step == 10 && connected -> tokens.redline
                    connected -> tokens.textSecondary
                    else -> tokens.textMuted
                }
                canvas.drawText(step.toString(), x, barTop - dp(11f), numPaint)
            }
        }

        // Bar track (0..9000 normal, 9000..10000 redline)
        val redX = padX + barW * (REDLINE_RPM / MAX_RPM)
        fillPaint.color = tokens.track
        canvas.drawRect(padX, barTop, redX, barBottom, fillPaint)
        fillPaint.color = tokens.trackRed
        canvas.drawRect(redX, barTop, padX + barW, barBottom, fillPaint)

        // Active horizontal fill (sharp rectangular segmented style, 1dp segment gaps per 1000 rpm)
        val fillEnd = padX + barW * (currentRpm / MAX_RPM)
        if (fillEnd > padX + 1f) {
            fillPaint.color = if (connected) tokens.accent else tokens.textMuted
            canvas.drawRect(padX, barTop, min(fillEnd, redX), barBottom, fillPaint)
            if (fillEnd > redX) {
                fillPaint.color = if (connected) tokens.redline else tokens.textMuted
                canvas.drawRect(redX, barTop, fillEnd, barBottom, fillPaint)
            }
        }

        // Crisp 1dp vertical cut lines at each 1000 rpm step
        strokePaint.strokeWidth = dp(1.5f)
        strokePaint.color = tokens.bgBase
        for (step in 1..9) {
            val x = padX + barW * (step / 10f)
            canvas.drawLine(x, barTop, x, barBottom, strokePaint)
        }

        // Scale unit under bar right
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = sp(11f)
        textPaint.color = tokens.textMuted
        canvas.drawText("×1000 rpm", padX + barW, barBottom + dp(15f), textPaint)
        textPaint.textAlign = Paint.Align.CENTER

        // Hairline under bar section
        val midY = barBottom + dp(if (compactLandscape) 26f else 34f)
        strokePaint.strokeWidth = dp(1f)
        strokePaint.color = tokens.hairline
        canvas.drawLine(padX, midY, padX + barW, midY, strokePaint)

        // Bottom half: Left huge Speed, Right RPM readout
        val readoutBaseY = midY + (h - midY) * 0.62f
        numPaint.textAlign = Paint.Align.LEFT
        numPaint.typeface = tokens.numBold
        numPaint.textSize = sp(if (compactLandscape) 56f else 70f)
        numPaint.color = if (connected) tokens.textPrimary else tokens.textMuted
        canvas.drawText(speedKmh.toString(), padX, readoutBaseY, numPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = sp(12f)
        textPaint.color = if (connected) tokens.textSecondary else tokens.textMuted
        canvas.drawText("km/h", padX + dp(2f), readoutBaseY + dp(18f), textPaint)

        numPaint.textAlign = Paint.Align.RIGHT
        numPaint.typeface = tokens.numSemi
        numPaint.textSize = sp(if (compactLandscape) 26f else 32f)
        numPaint.color = when {
            !connected -> tokens.textMuted
            currentRpm >= REDLINE_RPM -> tokens.redline
            else -> tokens.accent
        }
        canvas.drawText("${currentRpm.toInt()}", padX + barW, readoutBaseY - dp(4f), numPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = sp(12f)
        textPaint.color = tokens.textSecondary
        canvas.drawText("rpm", padX + barW, readoutBaseY + dp(16f), textPaint)

        numPaint.textAlign = Paint.Align.CENTER
        textPaint.textAlign = Paint.Align.CENTER
    }

    // -------------------------------------------------------------------------
    // 3. THEME 3: Dual round dials (Left RPM, Right Speed) + Center Temp & Volt
    // -------------------------------------------------------------------------
    private fun drawTheme3DualDial(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val strokeW = dp(if (compactLandscape) 6f else 7f)
        val dialR = min(w * 0.21f, h * 0.34f).coerceAtLeast(dp(38f))
        val cy = h * 0.52f
        val leftCx = w * 0.25f
        val rightCx = w * 0.75f

        // --- Left Dial: RPM (0..10, dense ticks every 500 rpm) ---
        drawDualDialGauge(
            canvas = canvas,
            cx = leftCx,
            cy = cy,
            r = dialR,
            strokeW = strokeW,
            fraction = currentRpm / MAX_RPM,
            redFraction = REDLINE_RPM / MAX_RPM,
            ticks = 20,
            majorEvery = 4,
            majorLabel = { idx -> (idx / 2).toString() },
            centerVal = "${currentRpm.toInt()}",
            centerUnit = "×1000 rpm",
            isRed = currentRpm >= REDLINE_RPM,
        )

        // --- Right Dial: Speed (0..140 km/h, dense ticks every 10 km/h) ---
        drawDualDialGauge(
            canvas = canvas,
            cx = rightCx,
            cy = cy,
            r = dialR,
            strokeW = strokeW,
            fraction = (speedKmh / MAX_SPEED).coerceIn(0f, 1f),
            redFraction = 1.1f,
            ticks = 14,
            majorEvery = 2,
            majorLabel = { idx -> (idx * 10).toString() },
            centerVal = speedKmh.toString(),
            centerUnit = "km/h",
            isRed = false,
        )

        // --- Center between dials: Coolant Temp & Battery Voltage ---
        val cx = w / 2f
        numPaint.textAlign = Paint.Align.CENTER
        numPaint.typeface = tokens.numSemi
        numPaint.textSize = sp(if (compactLandscape) 15f else 17f)
        numPaint.color = coolantColor(coolantC)
        canvas.drawText(coolantC?.let { "${it}°C" } ?: "--°C", cx, cy - dp(10f), numPaint)

        textPaint.textSize = sp(10f)
        textPaint.color = tokens.textSecondary
        canvas.drawText(context.getString(R.string.lbl_coolant), cx, cy + dp(3f), textPaint)

        strokePaint.strokeWidth = dp(1f)
        strokePaint.color = tokens.hairline
        canvas.drawLine(cx - dp(18f), cy + dp(10f), cx + dp(18f), cy + dp(10f), strokePaint)

        numPaint.color = voltageColor(batteryV)
        canvas.drawText(
            batteryV?.let { String.format(Locale.US, "%.1fV", it) } ?: "--.-V",
            cx,
            cy + dp(29f),
            numPaint,
        )
        textPaint.color = tokens.textSecondary
        canvas.drawText(context.getString(R.string.lbl_voltage), cx, cy + dp(42f), textPaint)
    }

    private fun drawDualDialGauge(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        strokeW: Float,
        fraction: Float,
        redFraction: Float,
        ticks: Int,
        majorEvery: Int,
        majorLabel: (Int) -> String,
        centerVal: String,
        centerUnit: String,
        isRed: Boolean,
    ) {
        rect.set(cx - r, cy - r, cx + r, cy + r)
        strokePaint.strokeWidth = strokeW
        strokePaint.color = tokens.track
        canvas.drawArc(rect, START_ANGLE, SWEEP_TOTAL, false, strokePaint)

        if (redFraction < 1f) {
            strokePaint.color = tokens.trackRed
            canvas.drawArc(
                rect,
                START_ANGLE + redFraction * SWEEP_TOTAL,
                (1f - redFraction) * SWEEP_TOTAL,
                false,
                strokePaint,
            )
        }

        val sweep = fraction.coerceIn(0f, 1f) * SWEEP_TOTAL
        if (sweep > 0.2f) {
            strokePaint.color = if (connected) tokens.accent else tokens.textMuted
            val normalMax = min(sweep, redFraction * SWEEP_TOTAL)
            canvas.drawArc(rect, START_ANGLE, normalMax, false, strokePaint)
            if (sweep > redFraction * SWEEP_TOTAL) {
                strokePaint.color = if (connected) tokens.redline else tokens.textMuted
                canvas.drawArc(
                    rect,
                    START_ANGLE + redFraction * SWEEP_TOTAL,
                    sweep - redFraction * SWEEP_TOTAL,
                    false,
                    strokePaint,
                )
            }
        }

        // Dense fine ticks
        val innerR = r - strokeW / 2f - dp(2f)
        val lblR = innerR - dp(12f)
        numPaint.typeface = tokens.numMed
        numPaint.textSize = sp(9f)
        for (i in 0..ticks) {
            val f = i.toFloat() / ticks
            val rad = Math.toRadians((START_ANGLE + f * SWEEP_TOTAL).toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val isMajor = i % majorEvery == 0
            strokePaint.strokeWidth = dp(if (isMajor) 1.4f else 0.8f)
            strokePaint.color = if (f >= redFraction && connected) tokens.redline else tokens.tickColor
            val len = dp(if (isMajor) 6f else 3.5f)
            canvas.drawLine(cx + innerR * cosA, cy + innerR * sinA, cx + (innerR - len) * cosA, cy + (innerR - len) * sinA, strokePaint)

            if (isMajor && r > dp(52f)) {
                numPaint.color = if (f >= redFraction && connected) tokens.redline else tokens.textMuted
                val ly = cy + lblR * sinA - (numPaint.ascent() + numPaint.descent()) / 2f
                canvas.drawText(majorLabel(i), cx + lblR * cosA, ly, numPaint)
            }
        }

        // Center readout
        numPaint.typeface = tokens.numBold
        numPaint.textSize = sp(if (compactLandscape) 22f else 26f)
        numPaint.color = when {
            !connected -> tokens.textMuted
            isRed -> tokens.redline
            else -> tokens.textPrimary
        }
        canvas.drawText(centerVal, cx, cy + dp(6f), numPaint)

        textPaint.textSize = sp(10f)
        textPaint.color = tokens.textMuted
        canvas.drawText(centerUnit, cx, cy + dp(21f), textPaint)
    }

    // -------------------------------------------------------------------------
    // 4. THEME 4: Center large RPM dial + white needle + Left Temp & Right Volt mini dials
    // -------------------------------------------------------------------------
    private fun drawTheme4TripleDial(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cy = h * 0.52f
        val cx = w / 2f
        val mainR = min(w * 0.25f, h * 0.40f).coerceAtLeast(dp(44f))
        val subR = mainR * 0.56f
        val leftCx = (cx - mainR - subR - dp(12f)).coerceAtLeast(subR + dp(12f))
        val rightCx = (cx + mainR + subR + dp(12f)).coerceAtMost(w - subR - dp(12f))

        // --- Left Aux Dial: Coolant Temp (40..120°C) ---
        val tempFrac = ((coolantC ?: 40) - 40f) / 80f
        drawAuxDial(
            canvas = canvas,
            cx = leftCx,
            cy = cy + dp(6f),
            r = subR,
            fraction = tempFrac.coerceIn(0f, 1f),
            valueText = coolantC?.let { "${it}°C" } ?: "--",
            label = context.getString(R.string.lbl_coolant),
            valColor = coolantColor(coolantC),
        )

        // --- Right Aux Dial: Battery Voltage (10..16V) ---
        val voltFrac = ((batteryV ?: 10f) - 10f) / 6f
        drawAuxDial(
            canvas = canvas,
            cx = rightCx,
            cy = cy + dp(6f),
            r = subR,
            fraction = voltFrac.coerceIn(0f, 1f),
            valueText = batteryV?.let { String.format(Locale.US, "%.1fV", it) } ?: "--",
            label = context.getString(R.string.lbl_voltage),
            valColor = voltageColor(batteryV),
        )

        // --- Center Main Dial: Large RPM with crisp white needle ---
        rect.set(cx - mainR, cy - mainR, cx + mainR, cy + mainR)
        strokePaint.strokeWidth = dp(2f)
        strokePaint.color = tokens.hairline
        canvas.drawArc(rect, START_ANGLE, SWEEP_TOTAL, false, strokePaint)

        // Redline arc segment (9000..10000)
        val normalSweep = (REDLINE_RPM / MAX_RPM) * SWEEP_TOTAL
        strokePaint.strokeWidth = dp(5f)
        strokePaint.color = if (connected) tokens.redline else tokens.textMuted
        canvas.drawArc(rect, START_ANGLE + normalSweep, SWEEP_TOTAL - normalSweep, false, strokePaint)

        // White crisp ticks every 1000, numerals every 2000
        numPaint.typeface = tokens.numMed
        numPaint.textSize = sp(if (compactLandscape) 10f else 11f)
        for (step in 0..10) {
            val isMajor = step % 2 == 0
            val rad = Math.toRadians((START_ANGLE + (step / 10f) * SWEEP_TOTAL).toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            strokePaint.strokeWidth = dp(if (isMajor) 2f else 1f)
            strokePaint.color = when {
                !connected -> tokens.textMuted
                step >= 9 -> tokens.redline
                else -> tokens.textPrimary
            }
            val r0 = mainR - dp(3f)
            val r1 = r0 - dp(if (isMajor) 10f else 5f)
            canvas.drawLine(cx + r0 * cosA, cy + r0 * sinA, cx + r1 * cosA, cy + r1 * sinA, strokePaint)

            if (isMajor) {
                val lr = r1 - dp(11f)
                numPaint.color = when {
                    !connected -> tokens.textMuted
                    step == 10 -> tokens.redline
                    else -> tokens.textPrimary
                }
                val ly = cy + lr * sinA - (numPaint.ascent() + numPaint.descent()) / 2f
                canvas.drawText(step.toString(), cx + lr * cosA, ly, numPaint)
            }
        }

        // Crisp white mechanical pointer needle (from hub ring to tick tip)
        val needleAngle = Math.toRadians((START_ANGLE + (currentRpm / MAX_RPM) * SWEEP_TOTAL).toDouble())
        val cosN = cos(needleAngle).toFloat()
        val sinN = sin(needleAngle).toFloat()
        strokePaint.strokeWidth = dp(2.4f)
        strokePaint.color = when {
            !connected -> tokens.textMuted
            currentRpm >= REDLINE_RPM -> tokens.redline
            else -> tokens.textPrimary
        }
        val hubR = mainR * 0.42f
        val tipR = mainR - dp(6f)
        canvas.drawLine(cx + hubR * cosN, cy + hubR * sinN, cx + tipR * cosN, cy + tipR * sinN, strokePaint)

        // Digital Speed centered inside hub + ×1000 rpm
        numPaint.typeface = tokens.numBold
        numPaint.textSize = sp(if (compactLandscape) 34f else 42f)
        numPaint.color = if (connected) tokens.textPrimary else tokens.textMuted
        canvas.drawText(speedKmh.toString(), cx, cy + dp(10f), numPaint)

        textPaint.textSize = sp(10f)
        textPaint.color = tokens.textSecondary
        canvas.drawText("km/h", cx, cy + dp(24f), textPaint)

        textPaint.textSize = sp(9.5f)
        textPaint.color = tokens.textMuted
        canvas.drawText("×1000 rpm", cx, cy + mainR * 0.72f, textPaint)
    }

    private fun drawAuxDial(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        fraction: Float,
        valueText: String,
        label: String,
        valColor: Int,
    ) {
        rect2.set(cx - r, cy - r, cx + r, cy + r)
        strokePaint.strokeWidth = dp(3f)
        strokePaint.color = tokens.track
        canvas.drawArc(rect2, START_ANGLE, SWEEP_TOTAL, false, strokePaint)

        val sweep = fraction * SWEEP_TOTAL
        if (sweep > 0.5f) {
            strokePaint.color = valColor
            canvas.drawArc(rect2, START_ANGLE, sweep, false, strokePaint)
        }

        numPaint.typeface = tokens.numSemi
        numPaint.textSize = sp(if (compactLandscape) 13f else 15f)
        numPaint.color = valColor
        canvas.drawText(valueText, cx, cy + dp(4f), numPaint)

        textPaint.textSize = sp(10f)
        textPaint.color = tokens.textSecondary
        canvas.drawText(label, cx, cy + dp(19f), textPaint)
    }
}
