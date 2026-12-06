package com.bacosta.d.box.wall

/**
 * wallpaper-gallery 数据包的解码器。
 *
 * 上游把分类 / 条目数据编码成一段 `v1.` 前缀的字符串再塞进 JSON 的 `blob` 字段：
 * Base64 → 打乱字符表 → 反转。表和算法来自
 * `IT-NuanxinPro/wallpaper-gallery` 的 `src/utils/common/codec.js` 与 `codec-config.js`。
 *
 * 这里按同样的规则还原，让 box 能直接吃上游同一份数据源，
 * 不必在本地再维护一份图片清单。
 *
 * ★ 解码表由编码表**自动求逆**得到，不要手写逆表：
 * 这张表里有 `l↔s`、`a↔k` 这类互换，手写极易写重或漏写，
 * 一旦错一个字符，整条 Base64 流就会错位，JSON 直接解析失败。
 */
object WallpaperCodec {

    private const val PREFIX = "v1."

    /** 编码表：Base64 字符 → 打乱后的字符。 */
    private val ENCODE_MAP: Map<Char, Char> = buildMap {
        // 大写
        put('A', 'Q'); put('B', 'W'); put('C', 'E'); put('D', 'R'); put('E', 'T')
        put('F', 'Y'); put('G', 'U'); put('H', 'I'); put('I', 'O'); put('J', 'P')
        put('K', 'A'); put('L', 'S'); put('M', 'D'); put('N', 'F'); put('O', 'G')
        put('P', 'H'); put('Q', 'J'); put('R', 'K'); put('S', 'L'); put('T', 'Z')
        put('U', 'X'); put('V', 'C'); put('W', 'V'); put('X', 'B'); put('Y', 'N')
        put('Z', 'M')
        // 小写
        put('a', 'q'); put('b', 'w'); put('c', 'e'); put('d', 'r'); put('e', 't')
        put('f', 'y'); put('g', 'u'); put('h', 'i'); put('i', 'o'); put('j', 'p')
        put('k', 'a'); put('l', 's'); put('m', 'd'); put('n', 'f'); put('o', 'g')
        put('p', 'h'); put('q', 'j'); put('r', 'k'); put('s', 'l'); put('t', 'z')
        put('u', 'x'); put('v', 'c'); put('w', 'v'); put('x', 'b'); put('y', 'n')
        put('z', 'm')
        // 数字
        put('0', '5'); put('1', '6'); put('2', '7'); put('3', '8'); put('4', '9')
        put('5', '0'); put('6', '1'); put('7', '2'); put('8', '3'); put('9', '4')
        // 特殊字符
        put('+', '-'); put('/', '_'); put('=', '.')
    }

    /** 解码表：打乱后的字符 → 原字符（由 [ENCODE_MAP] 自动求逆）。 */
    private val DECODE_MAP: Map<Char, Char> = buildMap {
        ENCODE_MAP.forEach { (plain, shuffled) -> put(shuffled, plain) }
    }

    /**
     * 解出一段编码数据。
     *
     * @throws IllegalArgumentException 前缀不对或内容不是合法 Base64。
     */
    fun decode(encoded: String): String {
        require(encoded.startsWith(PREFIX)) { "数据格式不对" }
        val body = encoded.substring(PREFIX.length)
        val restored = buildString(body.length) {
            // 上游是整体反转，这里倒着取。
            for (index in body.indices.reversed()) {
                val ch = body[index]
                append(DECODE_MAP[ch] ?: ch)
            }
        }
        val padding = (4 - restored.length % 4) % 4
        val bytes = try {
            java.util.Base64.getDecoder().decode(restored + "=".repeat(padding))
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("数据解码失败", e)
        }
        return String(bytes, Charsets.UTF_8)
    }
}
