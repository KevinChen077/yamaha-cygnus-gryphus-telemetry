package com.cygnus.telemetry

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

enum class ClusterThemeId(val id: Int, val displayName: String, val subtitleRes: Int) {
    THEME_1(0, "Theme 1", R.string.theme_1_sub),
    THEME_2(1, "Theme 2", R.string.theme_2_sub),
    THEME_3(2, "Theme 3", R.string.theme_3_sub),
    THEME_4(3, "Theme 4", R.string.theme_4_sub);

    companion object {
        fun fromId(id: Int): ClusterThemeId = entries.firstOrNull { it.id == id } ?: THEME_1
    }
}

data class ClusterThemeTokens(
    val id: ClusterThemeId,
    val bgBase: Int,
    val bgSurface: Int,
    val hairline: Int,
    val track: Int,
    val trackRed: Int,
    val accent: Int,
    val redline: Int,
    val coldBlue: Int,
    val warmMid: Int,
    val amber: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val tickColor: Int,
    val numBold: Typeface,
    val numSemi: Typeface,
    val numMed: Typeface,
) {
    companion object {
        fun of(context: Context, themeId: ClusterThemeId): ClusterThemeTokens {
            val dinBold = ResourcesCompat.getFont(context, R.font.barlow_condensed_bold) ?: Typeface.DEFAULT_BOLD
            val dinSemi = ResourcesCompat.getFont(context, R.font.barlow_condensed_semibold) ?: Typeface.DEFAULT_BOLD
            val dinMed = ResourcesCompat.getFont(context, R.font.barlow_condensed_medium) ?: Typeface.DEFAULT

            val sansBold = Typeface.create("sans-serif", Typeface.BOLD)
            val sansMed = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val sansReg = Typeface.create("sans-serif", Typeface.NORMAL)

            return when (themeId) {
                ClusterThemeId.THEME_1 -> ClusterThemeTokens(
                    id = themeId,
                    bgBase = Color.parseColor("#101214"),
                    bgSurface = Color.parseColor("#16191D"),
                    hairline = Color.parseColor("#252A31"),
                    track = Color.parseColor("#1F242B"),
                    trackRed = Color.parseColor("#3B1B1D"),
                    accent = Color.parseColor("#2E7CF6"),
                    redline = Color.parseColor("#E53935"),
                    coldBlue = Color.parseColor("#4EA8DE"),
                    warmMid = Color.parseColor("#C5CCD6"),
                    amber = Color.parseColor("#E69F00"),
                    textPrimary = Color.parseColor("#F2F4F7"),
                    textSecondary = Color.parseColor("#8A939E"),
                    textMuted = Color.parseColor("#5A626E"),
                    tickColor = Color.parseColor("#444C56"),
                    numBold = dinBold,
                    numSemi = dinSemi,
                    numMed = dinMed,
                )

                ClusterThemeId.THEME_2 -> ClusterThemeTokens(
                    id = themeId,
                    bgBase = Color.parseColor("#0B0E13"),
                    bgSurface = Color.parseColor("#11161F"),
                    hairline = Color.parseColor("#2A3340"),
                    track = Color.parseColor("#1A222E"),
                    trackRed = Color.parseColor("#3B1B1D"),
                    accent = Color.parseColor("#0066B1"),
                    redline = Color.parseColor("#E53935"),
                    coldBlue = Color.parseColor("#4EA8DE"),
                    warmMid = Color.parseColor("#C6D0DC"),
                    amber = Color.parseColor("#E69F00"),
                    textPrimary = Color.parseColor("#F0F4F8"),
                    textSecondary = Color.parseColor("#8B98AA"),
                    textMuted = Color.parseColor("#556070"),
                    tickColor = Color.parseColor("#3D4858"),
                    numBold = sansBold,
                    numSemi = sansMed,
                    numMed = sansReg,
                )

                ClusterThemeId.THEME_3 -> ClusterThemeTokens(
                    id = themeId,
                    bgBase = Color.parseColor("#000000"),
                    bgSurface = Color.parseColor("#0B0D10"),
                    hairline = Color.parseColor("#22262C"),
                    track = Color.parseColor("#1A1E24"),
                    trackRed = Color.parseColor("#3B1B1D"),
                    accent = Color.parseColor("#00ADEF"),
                    redline = Color.parseColor("#E53935"),
                    coldBlue = Color.parseColor("#4EA8DE"),
                    warmMid = Color.parseColor("#C8CDD4"),
                    amber = Color.parseColor("#E69F00"),
                    textPrimary = Color.parseColor("#D8DDE3"),
                    textSecondary = Color.parseColor("#88909A"),
                    textMuted = Color.parseColor("#525860"),
                    tickColor = Color.parseColor("#464C54"),
                    numBold = sansBold,
                    numSemi = sansMed,
                    numMed = sansReg,
                )

                ClusterThemeId.THEME_4 -> ClusterThemeTokens(
                    id = themeId,
                    bgBase = Color.parseColor("#000000"),
                    bgSurface = Color.parseColor("#0C0D0F"),
                    hairline = Color.parseColor("#26282C"),
                    track = Color.parseColor("#1C1E22"),
                    trackRed = Color.parseColor("#3D181A"),
                    accent = Color.parseColor("#F2F4F7"),
                    redline = Color.parseColor("#E53935"),
                    coldBlue = Color.parseColor("#4EA8DE"),
                    warmMid = Color.parseColor("#C6C9CE"),
                    amber = Color.parseColor("#E69F00"),
                    textPrimary = Color.parseColor("#F4F5F7"),
                    textSecondary = Color.parseColor("#8B8E94"),
                    textMuted = Color.parseColor("#54575D"),
                    tickColor = Color.parseColor("#70747B"),
                    numBold = sansBold,
                    numSemi = sansMed,
                    numMed = sansReg,
                )
            }
        }
    }
}
