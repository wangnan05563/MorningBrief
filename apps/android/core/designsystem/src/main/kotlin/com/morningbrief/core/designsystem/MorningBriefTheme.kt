package com.morningbrief.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** 品牌色只在这里定义，feature 层必须引用令牌，禁止硬编码（G10）。 */
object MorningBriefColors {
    val BrandBlue = Color(0xFF3F6C8F)
    val BrandBlueDark = Color(0xFF24485F)
    val Sunrise = Color(0xFFF5C16C)
    val SunriseSoft = Color(0xFFFFE7B8)
    val Ink = Color(0xFF172027)
    val Muted = Color(0xFF5B6B76)
    val Paper = Color(0xFFF7F5F0)
    val Surface = Color(0xFFFFFFFF)
    val Success = Color(0xFF2E7D5B)
    val Danger = Color(0xFFB3261E)
    val GuestBanner = Color(0xFFFFF4D9)
    val DarkSurface = Color(0xFF141B20)
    val DarkPaper = Color(0xFF0D1216)
}

object MorningBriefSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
}

object MorningBriefDimensions {
    val playerCover = 180.dp
    val queueIndicator = 24.dp
    val driveControl = 112.dp
    val driveQueueRow = 64.dp
    val driveEntry = 56.dp
    val iconSm = 16.dp
    val icon = 24.dp
    val iconLg = 32.dp
    val avatar = 40.dp
    val avatarLg = 64.dp
    val coverSm = 56.dp
    val coverMd = 72.dp
    val coverLg = 240.dp
    val detailHeroHeight = 300.dp
    val detailCover = 96.dp
    val detailBlur = 24.dp
    val sourceChipMaxWidth = 240.dp
    val heroHeight = 220.dp
    val playButton = 56.dp
    val miniControl = 56.dp
    val miniPlayerHeight = 64.dp
    val progressHeight = 4.dp
    val divider = 1.dp
    val corner = 12.dp
    val cornerLarge = 20.dp
    val cornerPill = 999.dp
}

/** 字重单一来源：Feature 层只引用令牌，禁止直接写 FontWeight.*（G10）。 */
object MorningBriefFontWeights {
    val normal = FontWeight.Normal
    val medium = FontWeight.Medium
    val semiBold = FontWeight.SemiBold
    val bold = FontWeight.Bold
}

/** 字体族与排版单一来源：Feature 层通过 MaterialTheme.typography 使用。 */
val MorningBriefTypography = Typography()

private val LightColors = lightColorScheme(
    primary = MorningBriefColors.BrandBlue,
    onPrimary = Color.White,
    primaryContainer = MorningBriefColors.SunriseSoft,
    onPrimaryContainer = MorningBriefColors.Ink,
    secondary = MorningBriefColors.Sunrise,
    onSecondary = MorningBriefColors.Ink,
    background = MorningBriefColors.Paper,
    onBackground = MorningBriefColors.Ink,
    surface = MorningBriefColors.Surface,
    onSurface = MorningBriefColors.Ink,
    surfaceVariant = Color(0xFFE8EDF0),
    onSurfaceVariant = MorningBriefColors.Muted,
    error = MorningBriefColors.Danger,
)

private val DarkColors = darkColorScheme(
    primary = MorningBriefColors.Sunrise,
    onPrimary = MorningBriefColors.Ink,
    primaryContainer = MorningBriefColors.BrandBlueDark,
    onPrimaryContainer = Color.White,
    secondary = MorningBriefColors.BrandBlue,
    onSecondary = Color.White,
    background = MorningBriefColors.DarkPaper,
    onBackground = Color(0xFFE8EDF0),
    surface = MorningBriefColors.DarkSurface,
    onSurface = Color(0xFFE8EDF0),
    surfaceVariant = Color(0xFF26323A),
    onSurfaceVariant = Color(0xFFB8C4CC),
    error = Color(0xFFFFB4AB),
)

@Composable
fun MorningBriefTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = MorningBriefTypography,
        content = content,
    )
}
