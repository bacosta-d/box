package com.bacosta.d.box.lan.ui.components

import androidx.compose.ui.text.font.FontWeight
import io.github.prism.ui.PrismType

/**
 * 字体规范（四级，都取自 prism 的 iOS Dynamic Type 刻度，字距恒 0）：
 *
 * | 角色 | 字阶 | 用途 |
 * |---|---|---|
 * | [Primary] | Headline 17/22 **w600** | 主要信息：会话名、文件名、设置项标题 |
 * | [Body]    | Body 17/22 w400 | 正文：聊天气泡、说明段落 |
 * | [Secondary] | Footnote 13/18 w400 | 次要信息：会话预览、传输详情、行副标题 |
 * | [Meta]    | Caption2 11/13 w400 | 元信息：时间、状态词、计数 |
 *
 * 规则：同一屏里只用这四级；主信息永远比次信息更大更粗，
 * 不要把副标题写成 17 号，也不要用 w500 这种中间值。
 */
object MxType {
    val Primary = PrismType.Headline
    val Body = PrismType.Body
    val Secondary = PrismType.Footnote
    val Meta = PrismType.Caption2

    /** 需要强调的次要信息（比如「待确认」这类状态词），只在字号不变的前提下加半粗。 */
    val SecondaryEmphasized = PrismType.Footnote.copy(fontWeight = FontWeight.SemiBold)
}
