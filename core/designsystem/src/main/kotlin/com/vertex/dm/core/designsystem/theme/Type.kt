package com.vertex.dm.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.vertex.dm.core.designsystem.R

/**
 * Vazirmatn (SIL OFL 1.1), bundled in res/font — the one UI font for the
 * Atelier theme (Persian + Latin coverage, so Persian renders with
 * consistent weight and metrics instead of falling back to whatever Persian
 * font the device happens to ship).
 *
 * ORDER MATTERS: this family must be declared BEFORE [VertexTypography].
 * Top-level initializers run in file order, and the type scale reads this
 * property while it initializes — reading a `by lazy` delegate whose field
 * is assigned later in the same <clinit> is an NPE (the Anvex v4.14.9 /
 * v4.15.0 launch crash). res/font keeps the family an eager plain val, so
 * the order is safe by construction, but it still stays above the scale.
 */
val VazirmatnFont = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_extrabold, FontWeight.ExtraBold),
)

/**
 * Atelier type scale (Anvex design spec section 4): Display 34/800,
 * Title 20/800, Headline 16/800, Body 14/500, Caption 12/500 — mapped
 * onto the Material slots the existing screens already read.
 */
val VertexTypography = Typography(
    displayLarge = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 44.sp),
    displayMedium = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, lineHeight = 40.sp),
    displaySmall = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 34.sp),
    headlineLarge = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 32.sp),
    headlineMedium = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, lineHeight = 30.sp),
    headlineSmall = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 27.sp),
    titleLarge = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = VazirmatnFont, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp),
)
