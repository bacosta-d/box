package com.bacosta.d.box.wall

import android.content.Context
import com.bacosta.d.box.core.BoxPaths
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 壁纸工具的偏好设置与产物落盘。
 *
 * 落盘目录跟随 box 的统一输出路径（设置 → 输出路径），
 * 默认 `<输出根>/wallpaper/`，与其它工具同一套规则。
 */
class WallpaperSettings(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 主图卡片几何：顶部间距 / 宽 / 高 / 圆角 / 焦点。 */
    var geometry: WallpaperGeometry
        get() = WallpaperGeometry(
            topGap = sp.getInt("top_gap", WallpaperGeometry.DEFAULT_TOP_GAP),
            mainWidth = sp.getInt("main_width", WallpaperGeometry.DEFAULT_MAIN_WIDTH),
            mainHeight = sp.getInt("main_height", WallpaperGeometry.DEFAULT_MAIN_HEIGHT),
            cornerRadius = sp.getInt(
                "corner_radius",
                WallpaperGeometry.DEFAULT_CORNER_RADIUS,
            ),
            focusX = sp.getInt("focus_x", 50) / 100f,
            focusY = sp.getInt("focus_y", 50) / 100f,
        )
        set(value) {
            sp.edit()
                .putInt("top_gap", value.topGap.coerceAtLeast(0))
                .putInt("main_width", value.mainWidth.coerceAtLeast(0))
                .putInt("main_height", value.mainHeight.coerceAtLeast(0))
                .putInt("corner_radius", value.cornerRadius.coerceAtLeast(0))
                .putInt("focus_x", (value.focusX * 100).roundToInt().coerceIn(0, 100))
                .putInt("focus_y", (value.focusY * 100).roundToInt().coerceIn(0, 100))
                .apply()
        }

    /** 主图阴影不透明度 0–100。 */
    var shadowAlphaPercent: Int
        get() = sp.getInt("shadow_alpha", 100)
        set(value) = sp.edit().putInt("shadow_alpha", value.coerceIn(0, 100)).apply()

    /** 状态栏阴影不透明度 0–100。 */
    var statusShadeAlphaPercent: Int
        get() = sp.getInt("status_shade_alpha", 100)
        set(value) = sp.edit().putInt("status_shade_alpha", value.coerceIn(0, 100)).apply()

    /** 状态栏阴影样式 0–11（0 = 关闭）。 */
    var statusShadeStyle: Int
        get() = sp.getInt("status_shade_style", 1)
        set(value) = sp.edit().putInt(
            "status_shade_style",
            value.coerceIn(0, ShadeTextures.STYLE_COUNT),
        ).apply()

    /** 主图投影样式 0–11（0 = 关闭，回落到程序化投影）。 */
    var mainShadeStyle: Int
        get() = sp.getInt("main_shade_style", 1)
        set(value) = sp.edit().putInt(
            "main_shade_style",
            value.coerceIn(0, ShadeTextures.STYLE_COUNT),
        ).apply()

    /** 主图不透明度 0–255。 */
    var mainAlpha: Int
        get() = sp.getInt("main_alpha", 255)
        set(value) = sp.edit().putInt("main_alpha", value.coerceIn(0, 255)).apply()

    /** 是否把主图降采样后当作底图（原版默认关，铺纯色）。 */
    var mainAsBase: Boolean
        get() = sp.getBoolean("main_as_base", false)
        set(value) = sp.edit().putBoolean("main_as_base", value).apply()

    /** 底图模糊半径（0–50）。 */
    var blurRadius: Int
        get() = sp.getInt("blur_radius", 24)
        set(value) = sp.edit().putInt("blur_radius", value.coerceIn(0, 50)).apply()

    /** 自定义底色（ARGB；默认对齐原版 #EDEDED）。 */
    var baseColor: Int
        get() = sp.getInt("base_color", 0xFFEDEDED.toInt())
        set(value) = sp.edit().putInt("base_color", value).apply()

    /** 合成画布宽（0 = 跟随屏幕）。 */
    var canvasWidth: Int
        get() = sp.getInt("canvas_width", 0)
        set(value) = sp.edit().putInt("canvas_width", value.coerceAtLeast(0)).apply()

    /** 合成画布高（0 = 跟随屏幕）。 */
    var canvasHeight: Int
        get() = sp.getInt("canvas_height", 0)
        set(value) = sp.edit().putInt("canvas_height", value.coerceAtLeast(0)).apply()

    /** 组装合成选项。 */
    fun options(): WallpaperRender.Options = WallpaperRender.Options(
        mainAsBase = mainAsBase,
        blurRadius = blurRadius,
        shadowAlphaPercent = shadowAlphaPercent,
        statusShadeAlphaPercent = statusShadeAlphaPercent,
        mainAlpha = mainAlpha,
        statusShadeStyle = statusShadeStyle,
        baseColor = baseColor,
        mainShadeStyle = mainShadeStyle,
    )

    companion object {
        private const val PREFS = "box_wallpaper"

        /** 壁纸产物在输出根目录下的子目录名。 */
        const val SUB_DIR = "wallpaper"
    }
}

/**
 * 壁纸产物落盘。
 *
 * 写到 `<输出根>/wallpaper/`，文件名带时间戳，PNG 无损。
 */
object WallpaperOutput {

    /** 产物目录（绝对路径，已创建）。 */
    fun dir(context: Context): String {
        val path = BoxPaths.sub(context, WallpaperSettings.SUB_DIR)
        BoxPaths.ensureDir(path)
        return path
    }

    /** 生成一个新的产物文件名。 */
    fun newFileName(): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US).format(Date())
        return "wallpaper-$stamp.png"
    }

    /** 目标文件的绝对路径。 */
    fun targetPath(context: Context, fileName: String): String =
        File(dir(context), fileName).absolutePath
}
