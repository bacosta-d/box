package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.parse.CloudPlatform
import com.bacosta.d.box.parse.cloud.CloudResult
import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParsedShare
import com.bacosta.d.box.parse.ShareFile
import com.bacosta.d.box.parse.VideoResult
import com.bacosta.d.box.parse.cloud.CloudResolver
import com.bacosta.d.box.parse.userMessage
import com.bacosta.d.box.parse.video.VideoLinkParser
import com.bacosta.d.box.parse.video.VideoResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 万能解析：从一段文本里识别出链接类型，先把**可下载的条目列出来**，
 * 由用户勾选后再入队（不直接批量下载）。
 *
 * 三条链路复用各工具已有的解析器：
 *  - GitHub：仓库 release 的全部资产
 *  - 网盘：分享根目录（进入子目录由页面再次调用 [listDir]）
 *  - 视频：解析出的全部媒体流
 */
object UniversalParse {

    /** 一条可下载候选。folder 非空表示这是目录，需要进入下一层。 */
    data class Option(
        val id: String,
        val title: String,
        val detail: String,
        val folder: Boolean = false,
    )

    /** 一次解析的完整结果：标题、候选条目，以及把选中项入队的能力。 */
    data class Result(
        val kind: String,
        val title: String,
        val options: List<Option>,
        /** 展开目录用的上下文；null 表示这类来源不支持进目录。 */
        val context: Source? = null,
        val note: String = "",
    ) {
        sealed interface Source {
            /** GitHub 资产：id = 资产地址。 */
            data class Github(val assets: Map<String, GitHub.Asset>) : Source
            /** 网盘分享根。 */
            data class Cloud(val share: ParsedShare, val files: Map<String, ShareFile>) : Source
            /** 视频媒体：id = media.url。 */
            data class Video(val medias: Map<String, Media>, val result: VideoResult) : Source
        }
    }

    /** 识别链接类型；识不出来返回 null。 */
    fun classify(text: String): String? {
        val value = text.trim()
        if (value.isEmpty()) return null
        return when {
            GitHub.parse(value) != null -> KIND_GITHUB
            CloudResolver.detect(value) != null -> KIND_CLOUD
            VideoLinkParser.parse(value) != null -> KIND_VIDEO
            else -> null
        }
    }

    const val KIND_GITHUB = "GitHub"
    const val KIND_CLOUD = "网盘"
    const val KIND_VIDEO = "视频"

    /**
     * 解析出候选条目（不入队）。
     *
     * @throws IllegalStateException 链接不受支持或没有可下载内容
     */
    suspend fun parse(context: Context, text: String, prefs: BoxPrefs): Result {
        val value = text.trim()
        if (value.isEmpty()) throw IllegalStateException("先粘贴链接")

        val ghRef = GitHub.parse(value)
        if (ghRef != null) {
            val releases = withContext(Dispatchers.IO) { GitHub.resolve(ghRef) }
            // 只列最新一个版本的资产，历史版本在「GitHub 解析」页里挑
            val release = releases.firstOrNull()
                ?: throw IllegalStateException("这个仓库还没有发行版")
            val assets = release.assets.associateBy { it.url }
            if (assets.isEmpty()) throw IllegalStateException("这个版本没有可下载的资产")
            return Result(
                kind = KIND_GITHUB,
                title = "${ghRef.fullName} · ${release.tag.ifBlank { release.name }}",
                options = release.assets.map { asset ->
                    Option(
                        id = asset.url,
                        title = asset.name,
                        detail = buildString {
                            append(if (asset.sizeBytes > 0) BoxFormat.bytes(asset.sizeBytes) else "大小未知")
                            if (asset.source) append(" · 源码包")
                        },
                    )
                },
                context = Result.Source.Github(assets),
            )
        }

        val share = CloudResolver.detect(value)
        if (share != null) {
            applyAccounts(prefs)
            val result = withContext(Dispatchers.IO) { CloudResolver.resolve(share) }
            if (result.needsPassword) {
                throw IllegalStateException("这个分享需要提取码，把提取码跟在链接后面再试")
            }
            return cloudResult(share, result)
        }

        val videoLink = VideoLinkParser.parse(value)
        if (videoLink != null) {
            val cookie = prefs.parseCookie(videoLink.platform.name)
            val result = withContext(Dispatchers.IO) { VideoResolver.parse(videoLink, cookie) }
            if (result.medias.isEmpty()) throw IllegalStateException("没有取到可下载的媒体")
            return Result(
                kind = KIND_VIDEO,
                title = result.title.ifBlank { videoLink.platform.displayName },
                options = result.medias.map { media ->
                    Option(
                        id = media.url,
                        title = media.fileName.ifBlank {
                            if (media.kind == MediaKind.IMAGE) "图片" else "视频"
                        },
                        detail = buildString {
                            if (media.quality.isNotBlank()) append(media.quality).append(" · ")
                            append(if (media.kind == MediaKind.IMAGE) "图片" else "视频流")
                            if (media.size > 0) append(" · ").append(BoxFormat.bytes(media.size))
                        },
                    )
                },
                context = Result.Source.Video(result.medias.associateBy { it.url }, result),
                note = result.notice,
            )
        }

        throw IllegalStateException("暂不支持这个链接：GitHub、网盘分享、视频分享")
    }

    /** 网盘：进入子目录，返回新一层候选。 */
    suspend fun listDir(share: ParsedShare, dir: ShareFile): Result {
        val files = withContext(Dispatchers.IO) { CloudResolver.listDir(share, dir) }
        return cloudResult(share, CloudResult(platform = share.platform, title = dir.fname, files = files))
    }

    private fun cloudResult(share: ParsedShare, result: CloudResult): Result {
        if (result.files.isEmpty()) throw IllegalStateException("这里没有文件")
        return Result(
            kind = KIND_CLOUD,
            title = result.title.ifBlank { share.platform.displayName },
            options = result.files.map { file ->
                Option(
                    id = file.fid,
                    title = file.fname.ifBlank { file.fid },
                    detail = if (file.isdir) "文件夹" else BoxFormat.bytes(file.fsize),
                    folder = file.isdir,
                )
            },
            context = Result.Source.Cloud(share, result.files.associateBy { it.fid }),
        )
    }

    /**
     * 把用户勾选的条目入队。
     *
     * @return 实际入队的任务数
     */
    suspend fun enqueue(context: Context, result: Result, selected: Set<String>): Int =
        withContext(Dispatchers.IO) {
            val source = result.context ?: return@withContext 0
            var queued = 0
            selected.forEach { id ->
                when (source) {
                    is Result.Source.Github -> source.assets[id]?.let { asset ->
                        SystemDownload.file(
                            context,
                            GitHub.mirrored(asset.url, BoxPrefs(context).githubMirror),
                            asset.name,
                            SystemDownload.Sub.GITHUB,
                        )
                        queued++
                    }

                    is Result.Source.Cloud -> source.files[id]?.takeIf { !it.isdir }?.let { file ->
                        val link = CloudResolver.download(source.share, file)
                        SystemDownload.cloud(context, link)
                        queued++
                    }

                    is Result.Source.Video -> source.medias[id]?.let { media ->
                        SystemDownload.media(context, media)
                        queued++
                    }
                }
            }
            queued
        }

    /** 把账号中心里已登录的凭据喂给解析层，登录后直链不受游客限制。 */
    private fun applyAccounts(prefs: BoxPrefs) {
        listOf(
            CloudPlatform.QUARK,
            CloudPlatform.UC,
            CloudPlatform.PAN115,
            CloudPlatform.C139,
            CloudPlatform.BAIDU,
        ).forEach { platform ->
            CloudResolver.setAccountCookie(platform, prefs.parseCookie(platform.name))
        }
        CloudResolver.setPan123Token(prefs.parseCookie(CloudPlatform.PAN123.name))
        CloudResolver.setPan123DeviceId(prefs.pan123DeviceId)
        CloudResolver.setXunleiAccount(
            prefs.parseCookie(CloudPlatform.XUNLEI.name),
            prefs.xunleiDeviceId,
        )
    }
}

/** 解析异常转成人话。 */
internal fun Throwable.universalMessage(): String =
    (this as? ParseException)?.userMessage()
        ?: message?.takeIf { it.isNotBlank() }
        ?: "解析失败"