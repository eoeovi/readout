package com.lj.nce.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 方向二 · 大号主句
 * 白底 · 靛蓝单强调色 · 当前句/当前题字号最大，其余降级
 * 配色与 app.src.html 的 T 常量一一对应。
 */
object NceColors {
    val Bg = Color(0xFFFFFFFF)
    val Panel = Color(0xFFF5F5F7)
    val PanelHi = Color(0xFFEBEBEF)
    val Ink = Color(0xFF1D1D1F)
    val Ink2 = Color(0xFF5C6068)
    val Ink3 = Color(0xFF6B6F77)
    val Rule = Color(0xFFE5E5EA)
    val Accent = Color(0xFF1D5FD4)
    val AccentSoft = Color(0xFFEAF1FD)
    val Good = Color(0xFF1F7A3D)
    val GoodSoft = Color(0xFFE8F5EC)
    val Bad = Color(0xFFB3382A)
    val BadSoft = Color(0xFFFDEDEA)
    val Warn = Color(0xFF8A6100)
    val WarnSoft = Color(0xFFFFF6E0)
}

private val Serif = FontFamily.Serif

private val NceTypography = Typography(
    bodyLarge = TextStyle(
        fontFamily = Serif, fontSize = 19.sp, lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp
    ),
    bodyMedium = TextStyle(
        fontFamily = Serif, fontSize = 14.5.sp, lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp, lineHeight = 17.sp, color = NceColors.Ink3
    ),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = NceColors.Ink2),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp, color = NceColors.Ink3)
)

@Composable
fun NewConceptEnglishTheme(content: @Composable () -> Unit) {
    androidx.compose.material3.MaterialTheme(
        colorScheme = lightColorScheme(
            primary = NceColors.Accent,
            onPrimary = Color.White,
            background = NceColors.Bg,
            onBackground = NceColors.Ink,
            surface = NceColors.Bg,
            onSurface = NceColors.Ink,
            surfaceVariant = NceColors.Panel,
            onSurfaceVariant = NceColors.Ink2,
            outline = NceColors.Rule,
            outlineVariant = NceColors.Rule
        ),
        typography = NceTypography,
        content = content
    )
}
