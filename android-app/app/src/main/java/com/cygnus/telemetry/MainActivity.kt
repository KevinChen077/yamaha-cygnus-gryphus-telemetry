package com.cygnus.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var themeId: ClusterThemeId
    private lateinit var tokens: ClusterThemeTokens

    // Persistent BLE & Ride State (survives theme switches & Portrait <-> Landscape rotation)
    private var client: SccuBleClient? = null
    private var isConnected = false
    private var isRecording = false
    private var csvFile: File? = null
    private var savedMac: String = ""

    private var last6B: SccuProtocol.Telemetry6B? = null
    private var last6C: SccuProtocol.Can6C? = null
    private var lastUpdateTimeStr: String = ""
    private var crankCount: Int = 0
    private var prevCranking: Boolean = false
    private var currentPage: Int = 0

    // Live Hz measurement (1.5s sliding window)
    private val frameTimestamps = ArrayDeque<Long>()
    private var measuredHz: Float = 0f

    // Current View References (rebound on orientation or theme change)
    private var rootContainer: LinearLayout? = null
    private var gaugeView: ClusterGaugeView? = null
    private var tvCoolantVal: TextView? = null
    private var tvVoltVal: TextView? = null
    private var tvThrottleVal: TextView? = null
    private var tvOdoVal: TextView? = null
    private var tvStatusDot: View? = null
    private var tvStatusText: TextView? = null
    private var btnConnectBox: LinearLayout? = null
    private var btnConnectLabel: TextView? = null
    private var btnConnectIcon: ImageView? = null
    private var btnRecordBox: LinearLayout? = null
    private var btnRecordLabel: TextView? = null
    private var btnRecordIcon: ImageView? = null

    private var tabLabels = mutableListOf<TextView>()
    private var tabUnderlines = mutableListOf<View>()
    private var dotViews = mutableListOf<View>()
    private var viewPager: ViewPager2? = null
    private val pageRowHolders = Array<Array<RowHolder?>?>(3) { null }

    private data class RowHolder(val labelTv: TextView, val valueTv: TextView)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pillBg(fill: Int, stroke: Int = tokens.hairline, radiusDp: Int = 8): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            setStroke(dp(1), stroke)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun hairlineH(): View = View(this).apply {
        setBackgroundColor(tokens.hairline)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun hairlineV(): View = View(this).apply {
        setBackgroundColor(tokens.hairline)
        layoutParams = LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Allow drawing into display cutout area; we explicitly pad content around the punch-hole.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val prefs = getSharedPreferences("cygnus_local", MODE_PRIVATE)
        savedMac = prefs.getString("mac", "") ?: ""
        themeId = ClusterThemeId.fromId(prefs.getInt("theme_id", ClusterThemeId.THEME_1.id))
        tokens = ClusterThemeTokens.of(this, themeId)

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        enableHighRefreshRate()
        applyImmersiveAndBrightness(isLandscape)
        buildLayout(isLandscape)
        renderAll(immediateArc = true)

        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
            100,
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        applyImmersiveAndBrightness(isLandscape)
        buildLayout(isLandscape)
        renderAll(immediateArc = true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            applyImmersiveAndBrightness(true)
        }
    }

    private fun enableHighRefreshRate() {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else null
        val activeMode = currentDisplay?.mode ?: return
        val bestMode = currentDisplay.supportedModes
            .filter { it.physicalWidth == activeMode.physicalWidth && it.physicalHeight == activeMode.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: return
        window.attributes = window.attributes.apply {
            preferredDisplayModeId = bestMode.modeId
            preferredRefreshRate = bestMode.refreshRate
        }
    }

    private fun applyImmersiveAndBrightness(isLandscape: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false

        if (isLandscape) {
            // Fullscreen immersive: hide status & nav bars; edge-swipe temporarily reveals
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())

            // Keep screen on + lock brightness so auto-brightness doesn't fluctuate while riding
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val sysBri = try {
                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
            } catch (_: Exception) {
                0.75f
            }
            window.attributes = window.attributes.apply {
                screenBrightness = sysBri.coerceIn(0.40f, 1.0f)
            }
        } else {
            // Portrait: restore normal system bars and system auto-brightness
            controller.show(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    private fun switchTheme(newId: ClusterThemeId) {
        if (newId == themeId) return
        themeId = newId
        tokens = ClusterThemeTokens.of(this, themeId)
        getSharedPreferences("cygnus_local", MODE_PRIVATE).edit()
            .putInt("theme_id", themeId.id)
            .apply()
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        buildLayout(isLandscape)
        renderAll(immediateArc = true)
    }

    private fun showThemePickerDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tokens.bgSurface)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        lateinit var dialog: AlertDialog

        ClusterThemeId.entries.forEachIndexed { idx, item ->
            val selected = item == themeId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = pillBg(
                    if (selected) tokens.bgBase else tokens.bgSurface,
                    if (selected) tokens.accent else Color.TRANSPARENT,
                    8,
                )
                setOnClickListener {
                    dialog.dismiss()
                    switchTheme(item)
                }
            }

            val swatch = View(this).apply {
                val itemTok = ClusterThemeTokens.of(this@MainActivity, item)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(itemTok.accent)
                }
                layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) }
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this).apply {
                text = item.displayName
                textSize = 15f
                setTextColor(if (selected) tokens.textPrimary else tokens.textSecondary)
            })
            textCol.addView(TextView(this).apply {
                text = getString(item.subtitleRes)
                textSize = 11f
                setTextColor(tokens.textMuted)
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(swatch)
            row.addView(textCol)
            box.addView(row)
            if (idx < ClusterThemeId.entries.lastIndex) {
                box.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
                })
            }
        }

        // Divider + In-app Language switcher (System / 繁體中文 / English)
        box.addView(View(this).apply {
            setBackgroundColor(tokens.hairline)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(10); bottomMargin = dp(10)
            }
        })
        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = pillBg(tokens.bgBase, tokens.hairline, 8)
            setOnClickListener {
                dialog.dismiss()
                showLanguageDialog()
            }
        }
        langRow.addView(TextView(this).apply {
            text = getString(R.string.row_language)
            textSize = 14f
            setTextColor(tokens.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val curTag = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().toLanguageTags()
        langRow.addView(TextView(this).apply {
            text = when {
                curTag.startsWith("zh") -> getString(R.string.lang_zh_tw)
                curTag.startsWith("en") -> getString(R.string.lang_en)
                else -> getString(R.string.lang_system)
            }
            textSize = 12f
            setTextColor(tokens.textSecondary)
        })
        box.addView(langRow)

        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.dlg_settings_title))
            .setView(box)
            .setNegativeButton(getString(R.string.dlg_close), null)
            .create()
        dialog.show()
    }

    private fun showLanguageDialog() {
        val labels = arrayOf(
            getString(R.string.lang_system),
            getString(R.string.lang_zh_tw),
            getString(R.string.lang_en),
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.row_language))
            .setItems(labels) { _, which ->
                val locales = when (which) {
                    1 -> androidx.core.os.LocaleListCompat.forLanguageTags("zh-TW")
                    2 -> androidx.core.os.LocaleListCompat.forLanguageTags("en")
                    else -> androidx.core.os.LocaleListCompat.getEmptyLocaleList()
                }
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(locales)
            }
            .setNegativeButton(getString(R.string.dlg_cancel), null)
            .show()
    }

    private fun buildLayout(isLandscape: Boolean) {
        tabLabels.clear()
        tabUnderlines.clear()
        dotViews.clear()
        for (i in 0..2) pageRowHolders[i] = null

        window.decorView.setBackgroundColor(tokens.bgBase)

        val root = LinearLayout(this).apply {
            setBackgroundColor(tokens.bgBase)
            orientation = if (isLandscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        rootContainer = root

        // Cutout & System bar safe padding (strictly avoids punch-hole camera in landscape!)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            if (isLandscape) {
                v.setPadding(cutout.left, cutout.top, cutout.right, cutout.bottom)
            } else {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(
                    maxOf(bars.left, cutout.left),
                    maxOf(bars.top, cutout.top),
                    maxOf(bars.right, cutout.right),
                    maxOf(bars.bottom, cutout.bottom),
                )
            }
            insets
        }

        val gaugeSection = buildGaugeSection(isLandscape)
        val dataSection = buildDataSection(isLandscape)
        val bottomBar = buildBottomBar(isLandscape)

        if (isLandscape) {
            gaugeSection.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.52f)
            root.addView(gaugeSection)
            root.addView(hairlineV())

            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.48f)
            }
            dataSection.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            rightCol.addView(dataSection)
            rightCol.addView(bottomBar)
            root.addView(rightCol)
        } else {
            gaugeSection.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.47f)
            dataSection.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.53f)
            root.addView(gaugeSection)
            root.addView(hairlineH())
            root.addView(dataSection)
            root.addView(bottomBar)
        }

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun buildGaugeSection(isLandscape: Boolean): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tokens.bgBase)
        }

        val gauge = ClusterGaugeView(this, tokens).apply {
            setLandscapeMode(isLandscape)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        gaugeView = gauge
        col.addView(gauge)
        col.addView(hairlineH())

        // 3-metric strip: 水溫 | 電壓 | 油門開度
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(tokens.bgSurface)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(if (isLandscape) 54 else 62),
            )
        }

        fun makeStripItem(label: String): Pair<LinearLayout, TextView> {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
            val valTv = TextView(this).apply {
                typeface = tokens.numSemi
                fontFeatureSettings = "tnum"
                textSize = if (isLandscape) 20f else 23f
                setTextColor(tokens.textMuted)
                text = "--"
                includeFontPadding = false
            }
            val lblTv = TextView(this).apply {
                text = label
                textSize = 11f
                setTextColor(tokens.textSecondary)
                setPadding(0, dp(2), 0, 0)
            }
            box.addView(valTv)
            box.addView(lblTv)
            return box to valTv
        }

        val (coolBox, coolTv) = makeStripItem(getString(R.string.lbl_coolant))
        val (voltBox, voltTv) = makeStripItem(getString(R.string.lbl_voltage))
        val (thrBox, thrTv) = makeStripItem(getString(R.string.lbl_throttle))
        tvCoolantVal = coolTv
        tvVoltVal = voltTv
        tvThrottleVal = thrTv

        strip.addView(coolBox)
        strip.addView(hairlineV())
        strip.addView(voltBox)
        strip.addView(hairlineV())
        strip.addView(thrBox)
        col.addView(strip)
        col.addView(hairlineH())

        // ODO sub-row directly below 3-metric strip
        val odoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(tokens.bgBase)
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(if (isLandscape) 28 else 34),
            )
        }
        odoRow.addView(TextView(this).apply {
            text = getString(R.string.lbl_odo)
            textSize = 12f
            setTextColor(tokens.textSecondary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        tvOdoVal = TextView(this).apply {
            typeface = tokens.numMed
            fontFeatureSettings = "tnum"
            textSize = 15f
            setTextColor(tokens.textMuted)
            text = "--.- km"
        }
        odoRow.addView(tvOdoVal)
        col.addView(odoRow)

        return col
    }

    private fun buildDataSection(isLandscape: Boolean): LinearLayout {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tokens.bgBase)
        }

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(if (isLandscape) 34 else 42),
            )
        }
        val titles = arrayOf(
            getString(R.string.tab_engine),
            getString(R.string.tab_fuel),
            getString(R.string.tab_electrical),
        )
        titles.forEachIndexed { idx, title ->
            val tabItem = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener { viewPager?.setCurrentItem(idx, true) }
            }
            val tv = TextView(this).apply {
                text = title
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val line = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(2))
            }
            tabLabels.add(tv)
            tabUnderlines.add(line)
            tabItem.addView(tv)
            tabItem.addView(line)
            tabBar.addView(tabItem)
        }
        col.addView(tabBar)
        col.addView(hairlineH())

        val pager = ViewPager2(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            offscreenPageLimit = 3
            adapter = DataPagesAdapter(isLandscape)
            setCurrentItem(currentPage, false)
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    currentPage = position
                    updateTabSelection()
                }
            })
        }
        viewPager = pager
        col.addView(pager)

        val dotsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(if (isLandscape) 18 else 24),
            )
        }
        repeat(3) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
            }
            dotViews.add(dot)
            dotsRow.addView(dot)
        }
        col.addView(dotsRow)

        updateTabSelection()
        return col
    }

    private fun buildBottomBar(isLandscape: Boolean): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(tokens.bgSurface)
        }
        wrapper.addView(hairlineH())

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(if (isLandscape) 46 else 54),
            )
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) }
        }
        tvStatusDot = dot

        val statusTv = TextView(this).apply {
            textSize = 12f
            setTextColor(tokens.textSecondary)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvStatusText = statusTv

        val (connBox, connIcon, connLbl) = makeActionButton(R.drawable.ic_bluetooth, getString(R.string.btn_connect)) {
            if (isConnected) disconnectCcu() else connectCcu()
        }
        val (recBox, recIcon, recLbl) = makeActionButton(R.drawable.ic_record, getString(R.string.btn_record)) {
            toggleRecording()
        }
        val themeBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = pillBg(tokens.bgBase, tokens.hairline, 8)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { showThemePickerDialog() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_tune)
                setColorFilter(tokens.textSecondary)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
        }

        btnConnectBox = connBox
        btnConnectIcon = connIcon
        btnConnectLabel = connLbl
        btnRecordBox = recBox
        btnRecordIcon = recIcon
        btnRecordLabel = recLbl

        (connBox.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)
        (recBox.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)

        bar.addView(dot)
        bar.addView(statusTv)
        bar.addView(connBox)
        bar.addView(recBox)
        bar.addView(themeBtn)
        wrapper.addView(bar)
        return wrapper
    }

    private fun makeActionButton(
        iconRes: Int,
        label: String,
        onClick: () -> Unit,
    ): Triple<LinearLayout, ImageView, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = pillBg(tokens.bgBase, tokens.hairline, 8)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36),
            )
            setOnClickListener { onClick() }
        }
        val iv = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(tokens.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(5) }
        }
        val tv = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(tokens.textPrimary)
        }
        box.addView(iv)
        box.addView(tv)
        return Triple(box, iv, tv)
    }

    private fun updateTabSelection() {
        for (i in 0..2) {
            val active = i == currentPage
            tabLabels.getOrNull(i)?.setTextColor(if (active) tokens.textPrimary else tokens.textSecondary)
            tabUnderlines.getOrNull(i)?.setBackgroundColor(if (active) tokens.accent else Color.TRANSPARENT)
            dotViews.getOrNull(i)?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (active) tokens.accent else tokens.hairline)
            }
        }
    }

    private inner class DataPagesAdapter(private val isLandscape: Boolean) :
        RecyclerView.Adapter<DataPagesAdapter.PageVH>() {

        private val pageLabels = arrayOf(
            arrayOf(
                getString(R.string.row_rpm),
                getString(R.string.row_iat),
                getString(R.string.row_ign),
                getString(R.string.row_load),
                getString(R.string.row_map),
            ),
            arrayOf(
                getString(R.string.row_fuel_rate),
                getString(R.string.row_fuel_econ),
                getString(R.string.row_stft),
                getString(R.string.row_ltft),
                getString(R.string.row_o2_fb),
            ),
            arrayOf(
                getString(R.string.row_ccu_hz),
                getString(R.string.row_starter),
                getString(R.string.row_crank_count),
                getString(R.string.row_throttle_pct),
                getString(R.string.row_o2_flow),
            ),
        )

        inner class PageVH(val container: LinearLayout) : RecyclerView.ViewHolder(container)

        override fun getItemCount(): Int = 3

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH {
            val col = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            return PageVH(col)
        }

        override fun onBindViewHolder(holder: PageVH, position: Int) {
            holder.container.removeAllViews()
            val labels = pageLabels[position]
            val holders = arrayOfNulls<RowHolder>(labels.size)
            val rowH = dp(if (isLandscape) 38 else 46)

            labels.forEachIndexed { idx, lbl ->
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), 0, dp(16), 0)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rowH)
                }
                val lTv = TextView(this@MainActivity).apply {
                    text = lbl
                    textSize = 13.5f
                    setTextColor(tokens.textSecondary)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val vTv = TextView(this@MainActivity).apply {
                    typeface = tokens.numMed
                    fontFeatureSettings = "tnum"
                    textSize = if (isLandscape) 18f else 20f
                    setTextColor(tokens.textMuted)
                    text = "--"
                }
                row.addView(lTv)
                row.addView(vTv)
                holder.container.addView(row)
                if (idx < labels.lastIndex) {
                    val div = View(this@MainActivity).apply {
                        setBackgroundColor(tokens.hairline)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(1),
                        ).apply { marginStart = dp(16); marginEnd = dp(16) }
                    }
                    holder.container.addView(div)
                }
                holders[idx] = RowHolder(lTv, vTv)
            }
            pageRowHolders[position] = holders
            renderDataPages()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectCcu() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            updateConnectionUi(false, getString(R.string.status_no_bt_perm))
            return
        }
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        val mac = savedMac.ifBlank {
            adapter.bondedDevices?.firstOrNull { d ->
                val n = d.name ?: ""
                n.startsWith("YCCU", ignoreCase = true) || n.contains("Yamaha", ignoreCase = true)
            }?.address ?: ""
        }
        if (mac.isBlank()) {
            updateConnectionUi(false, getString(R.string.status_no_ccu))
            return
        }
        savedMac = mac
        getSharedPreferences("cygnus_local", MODE_PRIVATE).edit().putString("mac", mac).apply()

        client?.disconnect()
        frameTimestamps.clear()
        measuredHz = 0f

        client = SccuBleClient(
            context = this,
            onState = { connected, _ ->
                runOnUiThread {
                    isConnected = connected
                    renderAll(immediateArc = false)
                }
            },
            onFrame = { frame -> handleFrame(frame) },
        )
        client?.connect(adapter.getRemoteDevice(mac))
    }

    private fun disconnectCcu() {
        client?.disconnect()
        isConnected = false
        measuredHz = 0f
        renderAll(immediateArc = false)
    }

    private fun toggleRecording() {
        isRecording = !isRecording
        if (isRecording) {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            csvFile = File(getExternalFilesDir(null), "cygnus_ride_$stamp.csv").apply {
                writeText("ts,rpm,speed_kmh,battery_v,throttle_pct,tps_adc,coolant_c,iat_c,map_raw,ign_adv,inj_pulse,stft_pct,ltft_pct,o2_fb,o2_flow,b8,b16,odo_km,fuel_ml_s,cranking\n")
            }
        }
        updateRecordButtonUi()
    }

    private fun handleFrame(frame: ByteArray) {
        val now = System.currentTimeMillis()
        val f6b = SccuProtocol.parse6B(frame)
        val f6c = SccuProtocol.parse6C(frame)

        if (f6c != null) {
            if (f6c.cranking && !prevCranking) {
                crankCount++
            }
            prevCranking = f6c.cranking
            last6C = f6c
            lastUpdateTimeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
            runOnUiThread { renderDataPages() }
            return
        }

        if (f6b != null) {
            last6B = f6b
            lastUpdateTimeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))

            frameTimestamps.addLast(now)
            while (frameTimestamps.isNotEmpty() && now - frameTimestamps.first() > 1500L) {
                frameTimestamps.removeFirst()
            }
            measuredHz = if (frameTimestamps.size >= 2) {
                val span = (frameTimestamps.last() - frameTimestamps.first()) / 1000f
                if (span > 0.1f) (frameTimestamps.size - 1) / span else 0f
            } else {
                0f
            }

            if (isRecording) {
                val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(now))
                val c = last6C
                csvFile?.appendText(
                    String.format(
                        Locale.US,
                        "%s,%d,%d,%.2f,%.1f,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%d,%d,%d,%d,%.1f,%.3f,%d\n",
                        ts, f6b.rpm, f6b.speedKmh, f6b.batteryV, f6b.throttlePct, f6b.tpsAdcRaw,
                        f6b.coolantTempC, f6b.intakeAirTempC, f6b.mapRaw, f6b.ignAdvanceRaw,
                        f6b.injPulseRaw, f6b.stftPct, f6b.ltftPct, f6b.o2FeedbackRaw,
                        f6b.o2FlowU16, f6b.ecuLoadB8, f6b.iscCorrB16, f6b.odoTenthsKm / 10f,
                        c?.fuelMlPerSec ?: 0f, if (c?.cranking == true) 1 else 0,
                    ),
                )
            }

            runOnUiThread { renderAll(immediateArc = false) }
        }
    }

    private fun renderAll(immediateArc: Boolean) {
        val t = last6B
        val live = isConnected

        gaugeView?.setConnected(live)
        gaugeView?.updateTelemetry(
            rpm = t?.rpm ?: 0,
            speed = t?.speedKmh ?: 0,
            coolant = t?.coolantTempC,
            voltage = t?.batteryV,
            immediate = immediateArc,
        )

        if (t != null) {
            tvCoolantVal?.text = "${t.coolantTempC}°C"
            tvCoolantVal?.setTextColor(
                when {
                    !live -> tokens.textMuted
                    t.coolantTempC >= 105 -> tokens.amber
                    t.coolantTempC >= 85 -> tokens.textPrimary
                    t.coolantTempC >= 65 -> tokens.warmMid
                    else -> tokens.coldBlue
                },
            )

            tvVoltVal?.text = String.format(Locale.US, "%.1fV", t.batteryV)
            tvVoltVal?.setTextColor(
                when {
                    !live -> tokens.textMuted
                    t.batteryV < 11.8f -> tokens.amber
                    else -> tokens.textPrimary
                },
            )

            tvThrottleVal?.text = String.format(Locale.US, "%.0f%%", t.throttlePct)
            tvThrottleVal?.setTextColor(if (live) tokens.textPrimary else tokens.textMuted)

            tvOdoVal?.text = String.format(Locale.US, "%.1f km", t.odoTenthsKm / 10f)
            tvOdoVal?.setTextColor(if (live) tokens.textPrimary else tokens.textMuted)
        } else {
            tvCoolantVal?.text = "--°C"
            tvCoolantVal?.setTextColor(tokens.textMuted)
            tvVoltVal?.text = "--.-V"
            tvVoltVal?.setTextColor(tokens.textMuted)
            tvThrottleVal?.text = "--%"
            tvThrottleVal?.setTextColor(tokens.textMuted)
            tvOdoVal?.text = "--.- km"
            tvOdoVal?.setTextColor(tokens.textMuted)
        }

        renderDataPages()
        updateConnectionUi(
            live,
            when {
                live && measuredHz > 0.5f -> getString(R.string.status_connected_hz, measuredHz)
                live -> getString(R.string.status_connected)
                lastUpdateTimeStr.isNotEmpty() -> getString(R.string.status_disconnected_last, lastUpdateTimeStr)
                else -> getString(R.string.status_not_connected)
            },
        )
        updateRecordButtonUi()
    }

    private fun renderDataPages() {
        val t = last6B
        val c = last6C
        val live = isConnected

        fun setRow(page: Int, row: Int, text: String, abnormal: Boolean = false) {
            val h = pageRowHolders[page]?.getOrNull(row) ?: return
            h.valueTv.text = text
            h.valueTv.setTextColor(
                when {
                    !live -> tokens.textMuted
                    abnormal -> tokens.amber
                    else -> tokens.textPrimary
                },
            )
        }

        if (t != null) {
            setRow(0, 0, "${t.rpm} rpm", abnormal = t.rpm >= 9000)
            setRow(0, 1, "${t.intakeAirTempC} °C", abnormal = t.intakeAirTempC >= 55)
            setRow(0, 2, "${t.ignAdvanceRaw}")
            setRow(0, 3, "${t.injPulseRaw}")
            setRow(0, 4, "${t.mapRaw}")
        } else {
            for (r in 0..4) setRow(0, r, "--")
        }

        if (c != null) {
            val kmL = if (t != null && c.fuelLPerHour > 0.01f && t.speedKmh > 0) t.speedKmh / c.fuelLPerHour else 0f
            setRow(1, 0, String.format(Locale.US, "%.2f mL/s", c.fuelMlPerSec))
            setRow(1, 1, if (kmL > 0f) String.format(Locale.US, "%.1f km/L", kmL) else "-- km/L")
        } else {
            setRow(1, 0, "-- mL/s")
            setRow(1, 1, "-- km/L")
        }
        if (t != null) {
            setRow(1, 2, "${t.stftRaw}", abnormal = kotlin.math.abs(t.stftRaw - 128) > 13)
            setRow(1, 3, "${t.ltftRaw}", abnormal = kotlin.math.abs(t.ltftRaw - 128) > 13)
            setRow(1, 4, "${t.o2FeedbackRaw}")
        } else {
            for (r in 2..4) setRow(1, r, "--")
        }

        setRow(
            2, 0,
            if (live) String.format(Locale.US, "%.1f Hz", measuredHz) else "0.0 Hz",
            abnormal = live && measuredHz > 0f && measuredHz < 5f,
        )
        setRow(
            2, 1,
            when {
                c == null -> "--"
                c.cranking -> getString(R.string.val_cranking)
                else -> getString(R.string.val_idle)
            },
            abnormal = c?.cranking == true,
        )
        setRow(2, 2, getString(R.string.fmt_count, crankCount))
        setRow(
            2, 3,
            if (t != null) String.format(Locale.US, "%.1f %%", t.throttlePct) else "-- %",
        )
        setRow(2, 4, if (t != null) "${t.o2FlowU16}" else "--")
    }

    private fun updateConnectionUi(connected: Boolean, statusLabel: String) {
        tvStatusText?.text = statusLabel
        tvStatusText?.setTextColor(if (connected) tokens.textSecondary else tokens.textMuted)
        tvStatusDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (connected) tokens.accent else tokens.textMuted)
        }
        btnConnectLabel?.text = getString(if (connected) R.string.btn_disconnect else R.string.btn_connect)
        val isWhiteAccent = themeId == ClusterThemeId.THEME_4
        btnConnectBox?.background = pillBg(
            if (connected) tokens.bgSurface else tokens.accent,
            if (connected) tokens.hairline else tokens.accent,
            8,
        )
        val fg = if (!connected && isWhiteAccent) Color.BLACK else tokens.textPrimary
        btnConnectLabel?.setTextColor(fg)
        btnConnectIcon?.setColorFilter(fg)
    }

    private fun updateRecordButtonUi() {
        btnRecordLabel?.text = getString(if (isRecording) R.string.btn_stop else R.string.btn_record)
        btnRecordIcon?.setImageResource(if (isRecording) R.drawable.ic_stop else R.drawable.ic_record)
        btnRecordIcon?.setColorFilter(if (isRecording) tokens.redline else tokens.textPrimary)
        btnRecordLabel?.setTextColor(if (isRecording) tokens.redline else tokens.textPrimary)
        btnRecordBox?.background = pillBg(
            tokens.bgBase,
            if (isRecording) tokens.redline else tokens.hairline,
            8,
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        client?.disconnect()
    }
}
