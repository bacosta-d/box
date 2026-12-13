package com.bacosta.d.box.radio

/**
 * 在线电台目录里的一台电台。
 *
 * 数据源是 radio-browser.info 的公开目录：条目带一个稳定 [uuid]、
 * 若干流地址，以及最后一次连通性检查的结果。我们只用 `url_resolved`
 * （目录已解析过的直链），并在解析时丢掉 HLS 流——本项目没引入
 * media3-hls 扩展，HLS 地址交给 ExoPlayer 只会播放失败。
 */
data class RadioStation(
    /** 目录唯一 id，用于收藏去重与点击上报。 */
    val uuid: String = "",
    val name: String = "",
    /** 可直接交给 ExoPlayer 的音频流地址。 */
    val streamUrl: String = "",
    val favicon: String = "",
    val homepage: String = "",
    val tags: String = "",
    val country: String = "",
    val countryCode: String = "",
    val language: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val votes: Int = 0,
    val clickCount: Int = 0,
) {
    /** 稳定标识：优先目录 uuid，缺失时退回流地址。 */
    val uid: String get() = uuid.ifBlank { streamUrl }

    /** 列表副标题：国家 · 码率 · 编码，缺字段时退回到语言或标签。 */
    val subtitle: String
        get() = buildString {
            if (country.isNotBlank()) append(country)
            if (bitrate > 0) {
                if (isNotEmpty()) append(" · ")
                append("${bitrate} kbps")
            }
            if (codec.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(codec.uppercase())
            }
            if (isEmpty() && language.isNotBlank()) append(language)
            if (isEmpty() && tags.isNotBlank()) append(tags.split(',').take(3).joinToString(" · "))
        }
}
