package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val InterFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Light),
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold)
)

@Immutable
object PulseType {
    val displayTitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Light,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    )
    val title = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.25).sp
    )
    val heading = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp
    )
    val body = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    )
    val bodyStrong = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp
    )
    val label = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    )
    val caption = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
    val tabularLabel = label.copy(fontFeatureSettings = "tnum")
    val tabularCaption = caption.copy(fontFeatureSettings = "tnum")
}

// Inter-only Material 3 typography mapping matching PulseType tokens
val AppTypography = Typography(
    displaySmall = PulseType.displayTitle,
    headlineMedium = PulseType.title,
    headlineSmall = PulseType.title,
    titleLarge = PulseType.heading,
    titleMedium = PulseType.bodyStrong,
    titleSmall = PulseType.label,
    bodyLarge = PulseType.body,
    bodyMedium = PulseType.label,
    bodySmall = PulseType.caption,
    labelLarge = PulseType.label,
    labelMedium = PulseType.tabularCaption,
    labelSmall = PulseType.caption
)

val TabularTimeStyle = PulseType.tabularCaption
val BadgeChipStyle = PulseType.label.copy(fontSize = 11.sp, lineHeight = 14.sp)
val SmallInfoTextStyle = PulseType.caption
