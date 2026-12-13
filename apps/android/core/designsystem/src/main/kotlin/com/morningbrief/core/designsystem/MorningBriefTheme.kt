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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 品牌色只在这里定义，feature 层必须引用令牌，禁止硬编码（G10）。
 * 旧字段保持兼容；V2 页面统一使用 [MorningBriefPalette] / [LocalMorningBriefColors]。
 */
object MorningBriefColors {
    val BrandBlue = Color(0xFF3F6C8F)
    val BrandBlueDark = Color(0xFF24485F)
    val BrandSoft = Color(0xFFEAF1F5)
    val Sunrise = Color(0xFFF5C16C)
    val SunriseSoft = Color(0xFFFFF3DD)
    val Ink = Color(0xFF1A1A1A)
    val Muted = Color(0xFF6B6B6B)
    val Paper = Color(0xFFEDEDED)
    val Surface = Color(0xFFFFFFFF)
    val Success = Color(0xFF07C160)
    val SuccessInk = Color(0xFF0B7A43)
    val SuccessSoft = Color(0xFFE8F8EF)
    val Danger = Color(0xFFC62828)
    val GuestBanner = Color(0xFFFFF4D9)
    val DarkSurface = Color(0xFF1B1D1E)
    val DarkPaper = Color(0xFF111213)
    val Divider = Color(0xFFE7E7E7)
    val DividerStrong = Color(0xFFDCDCDC)
    val HeroStart = Color(0xFF24485F)
    val HeroEnd = Color(0xFF3F6C8F)
    val HeroInk = Color(0xFFF2F5F7)

    /** 图片/视频上的纯黑遮罩与纯白文字，不随动态色变化。 */
    val Scrim = Color(0xFF000000)
    val OnScrim = Color(0xFFFFFFFF)
}

/**
 * T07188：频道封面占位的固定渐变。
 * 保持每个垂类可识别的色调，同时把十六进制集中到主题层，页面不再直接写颜色。
 */
object MorningBriefCoverColors {
    val CityStart = Color(0xFF6B4C36)
    val CityMid = Color(0xFFA8734A)
    val CityEnd = Color(0xFFD9A56F)
    val BusinessStart = Color(0xFF3B4C3A)
    val BusinessMid = Color(0xFF5D7658)
    val BusinessEnd = Color(0xFFA4B384)
    val ScienceStart = Color(0xFF1F4A55)
    val ScienceMid = Color(0xFF2D7280)
    val ScienceEnd = Color(0xFF6FB3B2)
}

object MorningBriefSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 40.dp
    /** 12dp 是 V2 页面卡片内边距与紧凑分组的常用值。 */
    val compact = 12.dp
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
    val capsuleHeight = 32.dp
    val capsuleTouch = 48.dp
    val navHeight = 68.dp
    val progressRing = 44.dp
    val progressRingStroke = 3.dp
    val pagePadding = 16.dp
    val v2HeroHeight = 320.dp
    val profileHeroHeight = 328.dp

    // 页面内一次性布局尺寸也收敛到令牌，避免 feature 层散落数字（G10）。
    val zero = 0.dp
    val space3 = 3.dp
    val space6 = 6.dp
    val iconMd = 18.dp
    val iconLg20 = 20.dp
    val iconLg22 = 22.dp
    val cornerSmall = 10.dp
    val cornerXs = 8.dp
    val continueArtwork = 52.dp
    val listTextIndent = 56.dp
    val iconButtonMin = 34.dp
    val brandMarkSm = 40.dp
    val pillMinWidthWide = 224.dp
    val ctaMinWidthCompact = 56.dp
    val rowMinHeight = 64.dp
    val detailSwipeDismiss = 64.dp
    val detailSwipeBack = 82.dp
    val detailMediaHeight = 200.dp
    val inlineImageMinHeight = 120.dp
    val heroMinHeight = 176.dp
    val storyAvatar = 28.dp
    val storyCover = 104.dp
    val playerCoverLarge = 200.dp
    val playerContentBottom = 88.dp
    val queueRowHeight = 76.dp
    val playerSheetMaxHeight = 460.dp
}

/** 字重单一来源：Feature 层只引用令牌，禁止直接写 FontWeight.*（G10）。 */
object MorningBriefFontWeights {
    val normal = FontWeight.Normal
    val medium = FontWeight.Medium
    val semiBold = FontWeight.SemiBold
    val bold = FontWeight.Bold
}

/** 字体族与排版单一来源：Feature 层通过 MaterialTheme.typography 使用。 */
val MorningBriefTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    ),
)

/**
 * V2 语义色板：页面底、卡片、分隔线、品牌色与状态色都有独立语义。
 * 组件只允许消费这些语义，不直接写十六进制颜色。
 */
data class MorningBriefSemanticColors(
    val page: Color,
    val card: Color,
    val paper: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val dividerStrong: Color,
    val brand: Color,
    val onBrand: Color,
    val brandDeep: Color,
    val brandSoft: Color,
    val sunrise: Color,
    val sunriseSoft: Color,
    val green: Color,
    val greenInk: Color,
    val greenSoft: Color,
    val danger: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroInk: Color,
    val skyline: Color,
)

val LightMorningBriefColors = MorningBriefSemanticColors(
    page = Color(0xFFEDEDED),
    card = Color(0xFFFFFFFF),
    paper = Color(0xFFF7F5F0),
    textPrimary = Color(0xFF1A1A1A),
    textSecondary = Color(0xFF6B6B6B),
    divider = Color(0xFFE7E7E7),
    dividerStrong = Color(0xFFDCDCDC),
    brand = Color(0xFF3F6C8F),
    onBrand = Color(0xFFFFFFFF),
    brandDeep = Color(0xFF24485F),
    brandSoft = Color(0xFFEAF1F5),
    sunrise = Color(0xFFF5C16C),
    sunriseSoft = Color(0xFFFFF3DD),
    green = Color(0xFF07C160),
    greenInk = Color(0xFF0B7A43),
    greenSoft = Color(0xFFE8F8EF),
    danger = Color(0xFFC62828),
    heroStart = Color(0xFF16283A),
    heroEnd = Color(0xFF24485F),
    heroInk = Color(0xFFF2F5F7),
    skyline = Color(0xFF2E4A63),
)

val DarkMorningBriefColors = MorningBriefSemanticColors(
    page = Color(0xFF111213),
    card = Color(0xFF1B1D1E),
    paper = Color(0xFF151718),
    textPrimary = Color(0xFFF2F3F4),
    textSecondary = Color(0xFF9A9FA3),
    divider = Color(0xFF2A2D2F),
    dividerStrong = Color(0xFF363A3D),
    brand = Color(0xFF9CC7E8),
    onBrand = Color(0xFF0E1A22),
    brandDeep = Color(0xFFC7E2F5),
    brandSoft = Color(0xFF1C2A33),
    sunrise = Color(0xFFF5C16C),
    sunriseSoft = Color(0xFF3D3322),
    green = Color(0xFF34D399),
    greenInk = Color(0xFF6FD3A8),
    greenSoft = Color(0xFF123326),
    danger = Color(0xFFFFB4AB),
    heroStart = Color(0xFF0B1B29),
    heroEnd = Color(0xFF16283A),
    heroInk = Color(0xFFF2F5F7),
    skyline = Color(0xFF35536A),
)

val LocalMorningBriefColors = staticCompositionLocalOf { LightMorningBriefColors }

internal val LightColors = lightColorScheme(
    primary = MorningBriefColors.BrandBlue,
    onPrimary = Color.White,
    primaryContainer = MorningBriefColors.BrandSoft,
    onPrimaryContainer = MorningBriefColors.BrandBlueDark,
    secondary = MorningBriefColors.Sunrise,
    onSecondary = MorningBriefColors.Ink,
    background = Color(0xFFEDEDED),
    onBackground = Color(0xFF1A1A1A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFF1F2F3),
    onSurfaceVariant = Color(0xFF6B6B6B),
    outline = Color(0xFFDCDCDC),
    error = Color(0xFFC62828),
    onError = Color.White,
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF9CC7E8),
    onPrimary = Color(0xFF102A3A),
    primaryContainer = Color(0xFF1C2A33),
    onPrimaryContainer = Color(0xFFC7E2F5),
    secondary = MorningBriefColors.Sunrise,
    onSecondary = MorningBriefColors.Ink,
    background = Color(0xFF111213),
    onBackground = Color(0xFFF2F3F4),
    surface = Color(0xFF1B1D1E),
    onSurface = Color(0xFFF2F3F4),
    surfaceVariant = Color(0xFF242728),
    onSurfaceVariant = Color(0xFF9A9FA3),
    outline = Color(0xFF363A3D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF3B0906),
)

@Composable
fun MorningBriefTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // 动态色只替换普通控件的主色；页面底、卡片、Hero 与 Sunrise 保持品牌语义，
    // 避免 Android 12+ 壁纸取色把 V2 的晨光层打散（T06555）。
    val colorScheme = remember(context, darkTheme, dynamicColor) {
        resolveDynamicColorScheme(
            darkTheme = darkTheme,
            dynamicColor = dynamicColor,
            sdkInt = Build.VERSION.SDK_INT,
            dynamicScheme = {
                // resolveDynamicColorScheme 已在 SDK < 31 时短路；这里再显式判断一次，
                // 既满足 lint 的 NewApi 检查，也避免未来重构把守卫挪走后出现运行时崩溃。
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                } else {
                    if (darkTheme) DarkColors else LightColors
                }
            },
            onFailure = ThemeDiagnostics::recordDynamicColorFallback,
        )
    }
    val semanticColors = if (darkTheme) DarkMorningBriefColors else LightMorningBriefColors
    CompositionLocalProvider(LocalMorningBriefColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MorningBriefTypography,
            content = content,
        )
    }
}

