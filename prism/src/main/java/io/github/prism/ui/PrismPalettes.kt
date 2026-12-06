package io.github.prism.ui

import androidx.compose.ui.graphics.Color

/**
 * FlClash 主题页上的色板：iOS 27 的系统色，按 macOS 强调色的顺序排列。
 *
 * 来源是 `FlClash/lib/common/constant.dart` 的 `defaultPrimaryColors`（8 枚），
 * 第一个 `#007AFF` 就是 `defaultPrimaryColor`，也是本 App 的默认色。
 *
 * 每枚色板不再保存成表的 36 个 ARGB：亮 / 暗 / 纯黑三套都由 [PrismSeedColors]
 * 在首次访问时按 FlClash 的 `seededColorScheme` 现算（`by lazy`），所以色板与
 * 自定义种子走的是同一条路径，也不会出现「表里的值和现算的不一样」。
 */
object PrismPalettes {

    /** `defaultPrimaryColor`：iOS 蓝。 */
    val iOSBlue = PrismPalette("iOSBlue", Color(0xFF007AFF))
    val Magenta = PrismPalette("Magenta", Color(0xFFCB30E0))
    val Rose = PrismPalette("Rose", Color(0xFFFF2D55))
    val Red = PrismPalette("Red", Color(0xFFFF383C))
    val Orange = PrismPalette("Orange", Color(0xFFFF8D28))
    val Yellow = PrismPalette("Yellow", Color(0xFFFFCC00))
    val Green = PrismPalette("Green", Color(0xFF34C759))
    val Gray = PrismPalette("Gray", Color(0xFF8E8E93))

    /** `defaultPrimaryColors` 的顺序。 */
    val all: List<PrismPalette> = listOf(
        iOSBlue,
        Magenta,
        Rose,
        Red,
        Orange,
        Yellow,
        Green,
        Gray,
    )

    /** 本 App 的默认色板：灰（配 `PrismColorStyle.Monochrome` 就是一套中性界面）。 */
    val default: PrismPalette = Gray
}
