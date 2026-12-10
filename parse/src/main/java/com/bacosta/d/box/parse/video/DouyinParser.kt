/*
 * box 解析层 —— 抖音解析器。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/DouyinParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 抖音解析器（视频 + 图文/图集）。
 *
 * - **数据来源手法**：隐藏 WebView 真跑一遍作品页，从 SSR 的 `app.videoDetail` 或页面自己发出的
 *   `aweme/v1/web/aweme/detail` 响应里取数据；纯 HTTP 拿不到（先要过 byted_acrawler 挑战）。
 * - **是否需要登录**：不需要。
 * - **产出形态**：视频 → 单条 VIDEO 直链；图文 → 多条 IMAGE 原图。
 *
 * 已知限制：抖音改版即失效；CDN 直链有时效性，解析后应尽快下载。
 */
object DouyinParser : VideoParser {

    /** Set-Cookie 里的 ttwid（匿名会话标识）。 */
    private val TTWID = Regex("""ttwid=([^;]+)""")

    override val platform: VideoPlatform = VideoPlatform.DOUYIN

    private const val TTWID_REGISTER_URL = "https://ttwid.bytedance.com/ttwid/union/register/"
    private const val IESDOUYIN_REFERER = "https://www.iesdouyin.com/"

    /** 探测无水印直链时依次尝试的清晰度（最终取体积最大的一路）。 */
    private val PLAY_RATIOS = listOf("1080p", "720p", "540p", "360p")

    /** 从原始链接里还原分享页类型（识别层把 video/note/slides 都压成了 kind=video）。 */
    private val TYPE_REGEX = Regex("""/(?:share/)?(video|note|slides)/""")

    /** 从 play_addr 直链里反查 video_id 查询参数。 */
    private val VIDEO_ID_REGEX = Regex("""[?&]video_id=([^&\s]+)""")

    /** 内容区间 `bytes 0-1/12345` 里的总长度。 */
    private val CONTENT_RANGE_TOTAL_REGEX = Regex("""/(\d+)\s*$""")

    /** 进程内缓存的匿名 ttwid。 */
    @Volatile
    private var cachedTtwid: String? = null

    private data class ResolvedMedia(val url: String, val size: Long, val headers: Map<String, String>)

    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult {
        // ★ 主路线：隐藏 WebView 真跑一遍页面。纯 HTTP 拿不到数据。
        fetchViaWebView(link)?.let { return buildFromWebView(link, it) }

        // 回退：老的 HTTP + SSR 路线。保留只为抖音万一回退回去。
        val shareUrl = buildShareUrl(link)
        val data = fetchWorkData(link, shareUrl, cookie)
        val mediaHeaders = buildMediaHeaders(shareUrl)

        val title = data.optStringAny("desc")
        val medias = mutableListOf<Media>()
        var cover = ""

        val images = data.optArrayAny("images")
        val video = data.optObjectAny("video")
        if (images != null && images.length() > 0) {
            for (i in 0 until images.length()) {
                val image = images.optJSONObject(i) ?: continue
                val url = firstUrl(image) ?: continue
                if (cover.isBlank()) cover = url
                medias += Media(
                    url = url,
                    kind = MediaKind.IMAGE,
                    fileName = imageFileName(link.id, title, i + 1),
                    quality = "原图",
                    headers = mediaHeaders,
                )
            }
        } else if (video != null) {
            val resolved = resolveVideo(video, mediaHeaders)
            if (resolved != null) {
                cover = firstUrl(video.optObjectAny("cover")).orEmpty()
                medias += Media(
                    url = resolved.url,
                    kind = MediaKind.VIDEO,
                    fileName = videoFileName(link.id, title),
                    size = resolved.size,
                    headers = resolved.headers,
                )
            }
        }

        val author = data.optObjectAny("author")
        return VideoResult(
            platform = platform,
            title = title,
            author = author?.optStringAny("nickname").orEmpty(),
            avatar = firstUrl(author?.optObjectAny("avatar_thumb", "avatar_medium")).orEmpty(),
            cover = cover,
            text = title,
            timestampSeconds = data.optLongAny("create_time", "createTime"),
            url = link.url,
            medias = medias,
        )
    }

    // ------------------------------------------------------------------ 分享页

    /**
     * 拉分享页并取出作品对象；**服务端没给作品数据时，换一枚新的匿名 ttwid 再试一次**。
     */
    private suspend fun fetchWorkData(
        link: DetectedVideoLink,
        shareUrl: String,
        cookie: String,
    ): JSONObject {
        for (attempt in 0..1) {
            val ttwid = if (attempt == 0) ensureTtwid() else renewTtwid()
            // 抖音无需登录，cookie 正常为空
            val cookieHeader = if (cookie.isBlank()) ttwid else "$ttwid; $cookie"
            try {
                val html = ParseHttp.getText(
                    url = shareUrl,
                    headers = mapOf(
                        "User-Agent" to ParseHttp.UA_IPHONE,
                        "Referer" to IESDOUYIN_REFERER,
                        "Cookie" to cookieHeader,
                    ),
                    what = "抖音分享页",
                )
                val routerJson = ParseHttp.extractInlineJson(html, "window._ROUTER_DATA")
                    ?: throw ParseException(
                        ParseErrorKind.UNKNOWN,
                        "抖音分享页里没有作品数据（页面结构可能变了）",
                    )
                return extractVideoData(routerJson, link.id)
            } catch (e: ParseException) {
                // 只有「页面/数据不对」这一类值得换 ttwid 重试
                if (e.kind != ParseErrorKind.UNKNOWN || attempt == 1) throw e
            }
        }
        throw ParseException(ParseErrorKind.UNKNOWN, "抖音解析失败")
    }

    // ------------------------------------------------------------------ 隐藏 WebView 路线

    /** 隐藏 WebView 从**页面自己的详情响应**里取回的作品事实。 */
    private data class WebPayload(
        val title: String,
        val author: String,
        val images: List<String>,
        val video: String,
        val cover: String,
        /** 与 [images] 一一对应的**动图资源**（Live Photo 的短视频）。 */
        val motions: List<String> = emptyList(),
        /** 详情接口里的文案原文（`desc`）。 */
        val text: String = "",
    )

    /**
     * 用隐藏 WebView 打开作品页并取回事实；拿不到返回 null。
     *
     * ★ 走 `www.douyin.com/{note|video}/{id}`：分享域 `iesdouyin.com/share/...` 只是 302 到这里。
     * ★ 用桌面 UA：站点是 PC 版详情页，桌面 UA 才走那条渲染分支。
     */
    private suspend fun fetchViaWebView(link: DetectedVideoLink): WebPayload? {
        val type = pathType(link)
        val url = "https://www.douyin.com/$type/${link.id}"
        val json = HeadlessWebView.loadAndExtract(
            url = url,
            userAgent = ParseHttp.UA_CHROME,
            readyCheckJs = READY_CHECK_JS,
            extractJs = EXTRACT_JS,
            // 页面要在 WebView 里跑完 acrawler 挑战 → 重载 → 挂载 → 再自己发详情请求才拿到数据
            timeoutMs = 40_000L,
            // 钩子必须在文档开始前挂上，才能拿到页面自己发出的详情响应
            extraDocumentStartJs = listOf(XHR_DETAIL_HOOK_JS),
        ) ?: return null
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        obj.optString("error").takeIf { it.isNotBlank() && it != "null" }?.let { return null }
        // 图片与动图资源由脚本**成对**产出（同一个数据源、下标一致）
        val images = obj.optJSONArray("images")?.toStringList().orEmpty()
        val motions = obj.optJSONArray("motions")?.toStringList().orEmpty()
        val video = obj.optString("video").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        if (images.isEmpty() && video.isBlank()) return null
        return WebPayload(
            title = obj.optString("title").takeIf { it != "null" }.orEmpty(),
            author = obj.optString("author").takeIf { it != "null" }.orEmpty(),
            images = images,
            video = video,
            cover = obj.optString("cover").takeIf { it != "null" }.orEmpty(),
            motions = motions,
            text = obj.optString("desc").takeIf { it != "null" }.orEmpty(),
        )
    }

    /** `JSONArray` → `List<String>`（丢掉空值）。 */
    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

    /** 把 WebView 取回的事实拼成解析结果（图文优先：详情里 `images` 有值就是图文）。 */
    private fun buildFromWebView(link: DetectedVideoLink, payload: WebPayload): VideoResult {
        val mediaHeaders = buildMediaHeaders("https://www.douyin.com/")
        val base = safeFileName(payload.title, "douyin_${link.id}")
        val medias = mutableListOf<Media>()
        if (payload.images.isNotEmpty()) {
            payload.images.forEachIndexed { index, url ->
                medias += Media(
                    url = url,
                    kind = MediaKind.IMAGE,
                    fileName = "${base}_${index + 1}.jpg",
                    headers = mediaHeaders,
                    quality = "原图",
                )
            }
        } else {
            medias += Media(
                url = payload.video,
                kind = MediaKind.VIDEO,
                fileName = "$base.mp4",
                headers = mediaHeaders,
            )
        }
        return VideoResult(
            platform = platform,
            title = payload.title,
            author = payload.author,
            cover = payload.cover,
            text = payload.text.ifBlank { payload.title },
            url = link.url,
            medias = medias,
        )
    }

    /**
     * 「文档开始前」注入的 XHR 钩子：把页面**自己发出的**作品详情响应原文存到 `window.__boxAwemeDetail`。
     *
     * ★ 详情接口的响应才是干净的结构化数据：图文页 `body.innerText` 只有 186 字
     *   （8 张图全在轮播里，`<img>` 上抓不到），视频页播放器还可能走 MSE 拿不到直链。
     */
    private const val XHR_DETAIL_HOOK_JS = """
(function () {
  try {
    if (window.__boxDetailHookInstalled) return;
    window.__boxDetailHookInstalled = true;
    var rawOpen = XMLHttpRequest.prototype.open;
    var rawSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function (method, url) {
      try { this.__boxUrl = String(url || ''); } catch (e) { this.__boxUrl = ''; }
      return rawOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function () {
      var xhr = this;
      try {
        xhr.addEventListener('load', function () {
          try {
            var url = xhr.__boxUrl || '';
            if (url.indexOf('aweme\/v1\/web\/aweme\/detail') < 0) return;
            if (xhr.status !== 200) return;
            // 不能只读 responseText：页面若把 responseType 设成 'json'，读它会抛 InvalidStateError
            var text = '';
            try { text = xhr.responseText || ''; } catch (e) { text = ''; }
            if (!text) {
              try {
                var r = xhr.response;
                if (r) text = (typeof r === 'string') ? r : JSON.stringify(r);
              } catch (e) { text = ''; }
            }
            if (text) window.__boxAwemeDetail = text;
          } catch (e) {}
        });
      } catch (e) {}
      return rawSend.apply(this, arguments);
    };
  } catch (e) {}
})()
"""

    /**
     * 就绪判断：**两条路任一条成立即可**。
     *
     * ★ 不能按链接里的类型分支：`/video/<id>`、`?modal_id=<id>` 这类链接抖音会自行 302 到
     *   真正的作品页（图文落到 `/note/<id>`），于是「按链接判类型」必然判错。
     * ★ DOM 那条判据只认**真正的作品图**：`biz_tag=aweme_images` 或 `tplv-dy-aweme-images`。
     */
    private const val READY_CHECK_JS = """
(function () {
  var raw = window.__boxAwemeDetail;
  if (typeof raw === 'string' && raw.length > 0) return 'true';
  var imgs = document.querySelectorAll('img');
  for (var i = 0; i < imgs.length; i++) {
    if (isWorkImage(imgs[i].src || '')) return 'true';
  }
  return 'false';
  function isWorkImage(s) {
    if (!s || s.indexOf('douyinpic.com') < 0) return false;
    if (s.indexOf('WEBPC_RELATED') >= 0) return false;
    return s.indexOf('biz_tag=aweme_images') >= 0 || s.indexOf('tplv-dy-aweme-images') >= 0;
  }
})()
"""

    /**
     * 取数：**多条数据源都试**，返回一个**小对象**（`evaluateJavascript` 会把它序列化成 JSON）。
     *
     * ★ 图片与动图资源必须成对、来自同一个源，否则下标会错位。优先级：
     *   1. **SSR**（`<script id="RENDER_DATA">` 里 URL 编码的 `app.videoDetail`）；
     *   2. **XHR 钩子**（`window.__boxAwemeDetail`）；
     *   3. **DOM** 里的作品图（最后兜底）。
     */
    private const val EXTRACT_JS = """
(function () {
  try {
    function firstUrl(node) {
      if (!node) return '';
      var list = node.url_list || node.urlList || null;
      if (list && list.length) return String(list[0] || '');
      return '';
    }

    // 动图资源：每张图各自的短视频（Live Photo 的「会动的那一半」）
    function motionUrl(item) {
      if (!item) return '';
      var v = item.video;
      if (!v) return '';
      var direct = firstUrl(v.playAddr) || firstUrl(v.play_addr)
          || firstUrl(v.playApi) || firstUrl(v.play_addr_h264)
          || firstUrl(v.downloadAddr) || firstUrl(v.download_addr);
      if (direct) return direct;
      var list = v.playAddr || v.play_addr || null;
      if (list && list.length) {
        var first = list[0];
        if (first) return String(first.src || first.url || '');
      }
      return '';
    }

    // 钩子那份详情
    function hookDetail() {
      var raw = window.__boxAwemeDetail || '';
      if (!raw) return null;
      try {
        var root = JSON.parse(raw);
        return root.aweme_detail || root.awemeDetail || (root.data && root.data.aweme_detail) || null;
      } catch (e) { return null; }
    }

    // SSR 详情：抖音把作品详情 URL 编码后塞在 <script id="RENDER_DATA"> 里（app.videoDetail）
    function readSsrDetail() {
      var node = document.querySelector('#RENDER_DATA');
      if (node && node.textContent) {
        try {
          var app = JSON.parse(decodeURIComponent(node.textContent)).app;
          if (app && app.videoDetail) return app.videoDetail;
        } catch (e) {}
      }
      try {
        var ssr = window.SSR_RENDER_DATA;
        if (ssr && ssr.app && ssr.app.videoDetail) return ssr.app.videoDetail;
      } catch (e) {}
      return null;
    }

    // 图片 + 动图资源**成对**抽取（保证下标一致）
    function imagesFrom(node) {
      if (!node || !node.length) return null;
      var list = [];
      var mlist = [];
      for (var i = 0; i < node.length; i++) {
        var item = node[i];
        var u = firstUrl(item);
        if (!u && item.display_image) u = firstUrl(item.display_image);
        if (!u && item.owner_watermark_image) u = firstUrl(item.owner_watermark_image);
        if (u) {
          list.push(u);
          mlist.push(motionUrl(item));
        }
      }
      if (!list.length) return null;
      return { images: list, motions: mlist };
    }

    // DOM 里的作品图兜底（只认 aweme_images / tplv-dy-aweme-images，排除封面与「相关推荐」）
    function domWorkImages() {
      var result = [];
      var all = document.querySelectorAll('img');
      for (var i = 0; i < all.length; i++) {
        var src = all[i].src || '';
        if (src.indexOf('douyinpic') < 0) continue;
        if (src.indexOf('WEBPC_RELATED') >= 0) continue;
        var isWork = src.indexOf('biz_tag=aweme_images') >= 0 || src.indexOf('tplv-dy-aweme-images') >= 0;
        if (isWork && result.indexOf(src) < 0) result.push(src);
      }
      return result;
    }

    var hooked = hookDetail();
    var ssr = readSsrDetail();

    var images = [];
    var motions = [];
    var picked = imagesFrom(ssr && ssr.images);
    if (!picked) picked = imagesFrom(hooked && hooked.images);
    if (!picked) picked = imagesFrom(hooked && hooked.image_post_info && hooked.image_post_info.images);
    if (picked) {
      images = picked.images;
      motions = picked.motions;
    } else {
      images = domWorkImages();
    }

    // 视频直链：钩子优先（视频页的详情在这里），其次 SSR
    var v = (hooked && hooked.video) || (ssr && ssr.video) || null;
    var video = '';
    if (v) {
      video = firstUrl(v.play_addr) || firstUrl(v.playAddr) || firstUrl(v.play_addr_h264);
      if (!video && v.bit_rate && v.bit_rate.length) {
        for (var i = 0; i < v.bit_rate.length; i++) {
          var candidate = firstUrl(v.bit_rate[i].play_addr);
          if (candidate) { video = candidate; break; }
        }
      }
      video = video.replace('/playwm/', '/play/');
    }

    var d = hooked || ssr;
    var author = '';
    if (d && d.author) author = d.author.nickname || d.author.unique_id || '';
    if (!author && d && d.authorInfo) author = d.authorInfo.nickname || d.authorInfo.nickName || '';

    // 标题：优先详情里的 desc；没有就退到 document.title
    var title = (d && d.desc) || '';
    if (!title) {
      var pageTitle = document.title || '';
      var tail = pageTitle.lastIndexOf(' - 抖音');
      if (tail > 0) pageTitle = pageTitle.substring(0, tail);
      title = pageTitle;
    }

    return {
      title: title,
      desc: (d && d.desc) || '',
      author: author,
      video: video,
      images: images,
      motions: motions,
      cover: (v && (firstUrl(v.cover) || firstUrl(v.origin_cover))) || ''
    };
  } catch (e) {
    return { error: 'js: ' + e };
  }
})()
"""

    /** 作品页类型（`note` = 图文 / `video` = 视频）。 */
    private fun pathType(link: DetectedVideoLink): String =
        if (TYPE_REGEX.find(link.url)?.groupValues?.getOrNull(1) == "note") "note" else "video"

    /** 老的分享页地址（仅回退路线用）。 */
    private fun buildShareUrl(link: DetectedVideoLink): String =
        "https://www.iesdouyin.com/share/${pathType(link)}/${link.id}/"

    /**
     * 从 `window._ROUTER_DATA` 里取出作品对象。
     *
     * 叶子键用候选匹配（snake_case / camelCase 混用），避免因改版把整条解析打挂。
     */
    private fun extractVideoData(routerJson: String, expectedId: String): JSONObject {
        val router = try {
            JSONObject(routerJson)
        } catch (e: Exception) {
            throw ParseException(ParseErrorKind.UNKNOWN, "抖音页面数据不是合法 JSON", e)
        }
        val loaderData = router.optJSONObject("loaderData")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "抖音页面数据缺少 loaderData")
        val page = loaderData.optJSONObject("video_(id)/page")
            ?: loaderData.optJSONObject("note_(id)/page")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "抖音页面数据缺少作品页")
        val videoInfoRes = page.optObjectAny("videoInfoRes", "video_info_res")
        val itemList = videoInfoRes?.optArrayAny("item_list", "itemList")
        itemList?.optJSONObject(0)?.let { return it }
        // 服务端没给作品数据：把实测到的事实带进报错里
        val detail = buildString {
            append("videoInfoRes=")
            append(if (videoInfoRes == null) "缺失" else "存在")
            append(", item_list=")
            append(if (itemList == null) "缺失" else "${itemList.length()} 条")
            append(", itemId=")
            append(page.optStringAny("itemId", "item_id").ifBlank { "缺失" })
            append(", 请求 id=").append(expectedId)
            append(", isSpider=").append(page.optBoolean("isSpider"))
        }
        throw ParseException(ParseErrorKind.UNKNOWN, "抖音没有返回作品数据（$detail）")
    }

    // ------------------------------------------------------------------ 直链

    private suspend fun resolveVideo(
        video: JSONObject,
        mediaHeaders: Map<String, String>,
    ): ResolvedMedia? {
        val playAddr = video.optObjectAny("play_addr", "playAddr")
        extractPlayToken(playAddr)?.let { token ->
            // 优先走 play 端点：能同时拿到无水印直链与真实文件大小
            probePlay(token, mediaHeaders)?.let { return it }
        }
        // 回退：直接用 play_addr 直链，把 playwm 换成 play 去水印
        val fallback = firstUrl(playAddr)?.replace("playwm", "play") ?: return null
        return ResolvedMedia(fallback, -1L, mediaHeaders)
    }

    /** 有 `uri` 用 `uri`，否则遍历 play_addr 直链从 `video_id` 查询参数里取。 */
    private fun extractPlayToken(playAddr: JSONObject?): String? {
        val uri = playAddr?.optStringAny("uri").orEmpty()
        if (uri.isNotBlank()) return uri
        val urlList = playAddr?.optArrayAny("url_list", "urlList") ?: return null
        for (i in 0 until urlList.length()) {
            val videoId = VIDEO_ID_REGEX.find(urlList.optString(i))?.groupValues?.getOrNull(1)
            if (!videoId.isNullOrBlank()) return videoId
        }
        return null
    }

    /**
     * 逐个清晰度探测 play 端点，取**总文件体积最大**的一路。
     *
     * 各 ratio 指向同一视频的不同转码，体积大即更清晰；用 `Range: bytes=0-1` 只取 1 字节即可
     * 从 `Content-Range`/`Content-Length` 拿到总长。
     */
    private suspend fun probePlay(videoId: String, mediaHeaders: Map<String, String>): ResolvedMedia? {
        var best: ResolvedMedia? = null
        for (ratio in PLAY_RATIOS) {
            val url = "https://aweme.snssdk.com/aweme/v1/play/?video_id=$videoId&ratio=$ratio"
            val response = try {
                ParseHttp.request(url, headers = mediaHeaders + ("Range" to "bytes=0-1"))
            } catch (e: ParseException) {
                continue
            }
            if (response.status !in 200..299) continue
            val size = extractResponseSize(response.headers)
            if (size <= 0L) continue
            val candidate = ResolvedMedia(response.finalUrl, size, mediaHeaders)
            if (best == null || candidate.size > best.size) best = candidate
        }
        return best
    }

    private fun extractResponseSize(headers: Map<String, String>): Long {
        headerIgnoreCase(headers, "Content-Range")?.let { contentRange ->
            CONTENT_RANGE_TOTAL_REGEX.find(contentRange)?.groupValues?.getOrNull(1)?.toLongOrNull()
                ?.let { return it }
        }
        return headerIgnoreCase(headers, "Content-Length")?.trim()?.toLongOrNull() ?: 0L
    }

    private fun headerIgnoreCase(headers: Map<String, String>, name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    /** 媒体直链请求头：只带 iOS UA + Referer（直链是 CDN 静态文件）。 */
    private fun buildMediaHeaders(referer: String): Map<String, String> = mapOf(
        "User-Agent" to ParseHttp.UA_IPHONE,
        "Referer" to referer,
    )

    // ------------------------------------------------------------------ ttwid

    private suspend fun ensureTtwid(): String {
        cachedTtwid?.let { return it }
        return registerTtwid().also { cachedTtwid = it }
    }

    /** 丢掉缓存里的 ttwid 并重新注册一枚（缓存那枚可能已被风控标记）。 */
    private suspend fun renewTtwid(): String {
        cachedTtwid = null
        return registerTtwid().also { cachedTtwid = it }
    }

    /**
     * 注册匿名 ttwid。
     *
     * ★ 这是本解析器**唯一**不走 [ParseHttp.request] 的请求：ttwid 藏在响应的多条 `Set-Cookie`
     *   里，而 ParseHttp 把响应头拍平成「同名互相覆盖」的 Map，取不全所有 Set-Cookie。
     */
    private suspend fun registerTtwid(): String = withContext(Dispatchers.IO) {
        val client = ParseHttp.client
        val body = """{"region":"cn","aid":1768,"needFid":false,"service":"www.iesdouyin.com","union":true,"fid":""}"""
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(TTWID_REGISTER_URL)
            .header("User-Agent", ParseHttp.UA_IPHONE)
            .header("Referer", IESDOUYIN_REFERER)
            .post(body)
            .build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw ParseException(ParseErrorKind.NETWORK, "抖音匿名令牌注册失败", e)
        }
        response.use { resp ->
            if (!resp.isSuccessful) {
                throw ParseException(ParseErrorKind.UNKNOWN, "抖音匿名令牌注册失败（HTTP ${resp.code}）")
            }
            val registered = resp.headers.values("Set-Cookie").firstNotNullOfOrNull { extractTtwid(it) }
            val redirectUrl = try {
                JSONObject(resp.body?.string().orEmpty()).optString("redirect_url")
            } catch (e: Exception) {
                ""
            }
            // 尽力而为：再请求一次 redirect_url 补全 union 注册；失败不影响本次解析
            val fromCallback = if (redirectUrl.isBlank()) null else try {
                callbackTtwid(client, redirectUrl)
            } catch (e: IOException) {
                null
            }
            fromCallback ?: registered
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "抖音匿名令牌没有下发")
        }
    }

    /** 跟随 register 返回的 `redirect_url` 再收一次 Set-Cookie。 */
    private fun callbackTtwid(client: okhttp3.OkHttpClient, url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", ParseHttp.UA_IPHONE)
            .header("Referer", IESDOUYIN_REFERER)
            .get()
            .build()
        return client.newBuilder().followRedirects(false).build().newCall(request).execute().use { resp ->
            resp.headers.values("Set-Cookie").firstNotNullOfOrNull { extractTtwid(it) }
        }
    }

    private fun extractTtwid(setCookie: String): String? =
        TTWID.find(setCookie)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

    // ------------------------------------------------------------------ 工具

    private fun firstUrl(node: JSONObject?): String? {
        val urlList = node?.optArrayAny("url_list", "urlList") ?: return null
        for (i in 0 until urlList.length()) {
            val url = urlList.optString(i)
            if (url.isNotBlank()) return url
        }
        return null
    }

    private fun videoFileName(id: String, title: String): String =
        "${safeFileName(title, "douyin_$id")}.mp4"

    private fun imageFileName(id: String, title: String, index: Int): String =
        "${safeFileName(title, "douyin_$id")}_$index.jpg"
}

// ---------------------------------------------------------------------- JSON 取值
// 抖音分享页同一字段在不同端点上 casing 不一致（snake_case / camelCase 混用），
// 这里统一按「候选键」取值，避免因改版把整条解析打挂。

private fun JSONObject.optStringAny(vararg keys: String): String {
    for (key in keys) {
        if (isNull(key)) continue
        val value = optString(key, "")
        if (value.isNotBlank()) return value
    }
    return ""
}

private fun JSONObject.optLongAny(vararg keys: String): Long {
    for (key in keys) {
        if (!isNull(key)) return optLong(key, 0L)
    }
    return 0L
}

private fun JSONObject.optObjectAny(vararg keys: String): JSONObject? {
    for (key in keys) {
        if (isNull(key)) continue
        optJSONObject(key)?.let { return it }
    }
    return null
}

private fun JSONObject.optArrayAny(vararg keys: String): JSONArray? {
    for (key in keys) {
        if (isNull(key)) continue
        optJSONArray(key)?.let { return it }
    }
    return null
}
