package com.bacosta.d.box

import android.util.LruCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import com.bacosta.d.box.music.CoverCache
import io.github.prism.ui.PrismColors
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismSeedColors
import io.github.prism.ui.hct.Hct
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面莫奈取色：从封面图提取一个主色，生成播放卡片 / 播放器页面的渐变底色与配色。
 *
 * 主色结果按封面 URL 进程内缓存，切页、切歌回来不重复跑 Palette。
 * 纯黑白封面没有可用色相，返回 null，调用方回退到主题色。
 */
object CoverMonet {

    private val seedCache = LruCache<String, Color>(64)

    fun cachedSeed(url: String?): Color? =
        url?.takeIf { it.isNotBlank() }?.let { seedCache.get(it) }

    suspend fun loadSeed(url: String?): Color? = withContext(Dispatchers.IO) {
        val key = url?.takeIf { it.isNotBlank() } ?: return@withContext null
        seedCache.get(key)?.let { return@withContext it }
        val bitmap = CoverCache.load(key, full = false) ?: return@withContext null
        val extracted = runCatching {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val dominant = palette.dominantSwatch
            // 封面常见大片纯黑 / 纯白底，主色太灰时改用鲜明色强调。
            val swatch = if (dominant != null && dominant.hsl[1] >= 0.08f) {
                dominant
            } else {
                palette.vibrantSwatch ?: palette.mutedSwatch ?: dominant
            }
            swatch?.rgb?.let { Color(it) }
        }.getOrNull()
        if (extracted != null) seedCache.put(key, extracted)
        extracted
    }

    /**
     * 莫奈渐变：左上深色 → 中段紫调 → 右下高饱和亮色。
     * 亮 / 暗主题都走深底白字，贴近参考图里的播放器。
     */
    fun gradient(seed: Color?, dark: Boolean): Brush? {
        val hct = seed?.let { Hct.fromInt(it.toArgb()) } ?: return null
        if (hct.chroma < 8.0) return null
        val h = hct.hue
        val top = Color(Hct.from((h - 15 + 360) % 360, 44.0, if (dark) 8.0 else 13.0).toInt())
        val mid = Color(Hct.from((h + 8) % 360, 82.0, if (dark) 26.0 else 38.0).toInt())
        val end = Color(Hct.from((h + 32) % 360, 92.0, if (dark) 42.0 else 58.0).toInt())
        return Brush.linearGradient(listOf(top, mid, end))
    }

    /** 深色渐变上统一用白字 / 半透明白副标题，保证对比度。 */
    fun whiteInkScheme(seed: Color, dark: Boolean): PrismColors =
        PrismSeedColors.of(seed, dark, PrismColorStyle.Tinted).copy(
            onSurface = Color.White,
            onSurfaceVariant = Color.White.copy(alpha = 0.74f),
            primary = Color.White,
        )
}
