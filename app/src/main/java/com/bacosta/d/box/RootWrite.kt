package com.bacosta.d.box

import android.util.Base64
import com.bacosta.d.box.core.BoxShell

/**
 * root 写文件的统一出口。
 *
 * `echo '...' > file` 遇到多行、单引号或中文都会出问题，这里一律走
 * base64 管道：内容先在内存里编码，root 端 `base64 -d` 写进目标文件，
 * 再回读字节数校验，写坏了就把原文件换回去。hosts 与 CPU 开机脚本都用它。
 */
internal object RootWrite {

    /** 写入成功返回 null，失败返回可读原因。 */
    fun text(path: String, content: String, timeoutMs: Long = 30_000): String? {
        val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val tmp = "/data/local/tmp/.box_write.tmp"
        // 单引号包 b64：它只有 A-Za-z0-9+/=，不用做别的转义。
        val cmd = buildString {
            append("echo '").append(b64).append("' | base64 -d > ").append(BoxShell.quote(tmp))
            append(" || { echo TMP_FAIL; exit 3; }; ")
            append("[ -s ").append(BoxShell.quote(tmp)).append(" ] || { echo EMPTY; exit 3; }; ")
            append("cp -f ").append(BoxShell.quote(path)).append(' ').append(BoxShell.quote("$path.boxbak"))
            append(" 2>/dev/null; ")
            append("cat ").append(BoxShell.quote(tmp)).append(" > ").append(BoxShell.quote(path))
            append(" || { cp -f ").append(BoxShell.quote("$path.boxbak")).append(' ')
            append(BoxShell.quote(path)).append(" 2>/dev/null; echo WRITE_FAIL; exit 4; }; ")
            append("a=\$(wc -c < ").append(BoxShell.quote(tmp)).append(" | tr -d ' '); ")
            append("b=\$(wc -c < ").append(BoxShell.quote(path)).append(" | tr -d ' '); ")
            append("if [ \"\$a\" != \"\$b\" ]; then cp -f ").append(BoxShell.quote("$path.boxbak")).append(' ')
            append(BoxShell.quote(path)).append(" 2>/dev/null; echo VERIFY_FAIL; exit 5; fi; ")
            append("rm -f ").append(BoxShell.quote(tmp)).append("; echo WRITE_OK")
        }
        val out = Root.exec(cmd, timeoutMs)
        return if (out.contains("WRITE_OK")) null else "写入失败：${out.trim().takeLast(120).ifEmpty { "root 无输出" }}"
    }
}
