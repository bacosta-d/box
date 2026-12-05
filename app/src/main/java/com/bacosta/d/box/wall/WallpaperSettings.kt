package com.bacosta.d.box.wall

import android.content.Context
import com.bacosta.d.box.core.BoxPaths
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 壁纸工具的偏好设置与产物落盘。
 *
 * 落盘目录跟随 box 的统一输出路径（设置 → 输出路径），
 * 默认 `<输出根>/wallpaper/`，与其它工具同一套规则。
 */
class WallpaperSettings(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 合成画布宽（0 = 跟随屏幕）。 */
    var canvasWidth: Int
        get() = sp.getInt("canvas_width", 0)
        set(value) = sp.edit().putInt("canvas_width", value.coerceAtLeast(0)).apply()

    /** 合成画布高（0 = 跟随屏幕）。 */
    var canvasHeight: Int
        get() = sp.getInt("canvas_height", 0)
        set(value) = sp.edit().putInt("canvas_height", value.coerceAtLeast(0)).apply()

    /** 主图显示宽（0 = 自动按 67/72 屏宽）。 */
    var mainWidth: Int
        get() = sp.getInt("main_width", 0)
        set(value) = sp.edit().putInt("main_width", value.coerceAtLeast(0)).apply()

    /** 主图显示高（0 = 自动按 1/3 屏高）。 */
    var mainHeight: Int
        get() = sp.getInt("main_height", 0)
        set(value) = sp.edit().putInt("main_height", value.coerceAtLeast(0)).apply()

    /** 主图顶边留白（0 = 自动）。 */
    var mainTop: Int
        get() = sp.getInt("main_top", 0)
        set(value) = sp.edit().putInt("main_top", value.coerceAtLeast(0)).apply()

    /** 主图圆角半径（像素）。 */
    var cornerRadius: Int
        get() = sp.getInt("corner_radius", 0)
        set(value) = sp.edit().putInt("corner_radius", value.coerceAtLeast(0)).apply()

    /** 状态栏压暗条高度（像素，0 = 不画）。 */
    var shadeHeight: Int
        get() = sp.getInt("shade_height", 0)
        set(value) = sp.edit().putInt("shade_height", value.coerceAtLeast(0)).apply()

    /** 压暗条不透明度 0–255。 */
    var shadeAlpha: Int
        get() = sp.getInt("shade_alpha", 120)
        set(value) = sp.edit().putInt("shade_alpha", value.coerceIn(0, 255)).apply()

    /** 主图不透明度 0–255。 */
    var mainAlpha: Int
        get() = sp.getInt("main_alpha", 255)
        set(value) = sp.edit().putInt("main_alpha", value.coerceIn(0, 255)).apply()

    /** 底图纯色（底图为空时用），ARGB。 */
    var baseColor: Int
        get() = sp.getInt("base_color", 0xFF101014.toInt())
        set(value) = sp.edit().putInt("base_color", value).apply()

    /** 是否把主图降采样后当作底图。 */
    var mainAsBase: Boolean
        get() = sp.getBoolean("main_as_base", true)
        set(value) = sp.edit().putBoolean("main_as_base", value).apply()

    /** 底图模糊半径（0–50）。 */
    var blurRadius: Int
        get() = sp.getInt("blur_radius", 24)
        set(value) = sp.edit().putInt("blur_radius", value.coerceIn(0, 50)).apply()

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
