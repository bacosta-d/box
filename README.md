# 自用工具箱

root 级 Android 工具箱，Kotlin + Jetpack Compose，界面用 prism 视觉（iOS 度量 + 种子配色 + 表面层级）。

包名 `com.bacosta.d.box`，minSdk 26 / targetSdk 37。

## 截图

![box 主页横幅](docs/banner.webp)

## 功能

底栏四页：**本机 / 工具箱 / 下载 / 设置**，可左右滑动切页（Dock 透镜跟手滑动、松手果冻落点）；点 Dock 直达目标页，动效由透镜的果冻弹簧承载，工具页进出是 400ms 推入动效。

- **本机**：设备型号 / 厂商系统版本（HyperOS 等）/ 活跃槽 `_a` `_b` / 内存存储 / 性能电源 / 运行环境；标题栏电源按钮是高级重启菜单（关机、重启、软重启、bootloader、recovery、download、EDL）
- **工具箱**（系统 / 网络 / 美化 / 其他分类，行内搜索框）
  - 默认应用：分「默认应用 / 打开方式」两页；默认应用覆盖桌面、浏览器、电话、短信、数字助手、紧急求助、通话转接、联系人、文件管理器与图库等系统角色，打开方式覆盖安装器、下载器、文件选择/文档/目录、图片/视频/音频/PDF/压缩包/文本、网页/邮件/地图/相机以及分享菜单，走系统角色与首选 Activity 记录，可设置或清除
  - 系统异常日志：dropbox、tombstone、logcat 崩溃缓冲区，只读
  - 终端：持久 root shell，命令历史、`adb shell …` 自动去前缀
  - 应用管理：卸载（当前用户）、禁用/启用、清除数据、恢复，冻结/解冻（`pm suspend`）、导出安装包（base 与 split 进输出目录）、签名指纹与危险权限
  - 存储分析：按**分类**扫描再一次性清理（分类模型来自 vivo 工具箱的存储清理）——应用缓存、临时文件、缩略图与回收站、系统日志、空文件与空文件夹五类，每类固定扫描口径与删除命令，卡片顶部显示「可清理」，分类逐项勾选、默认全选有内容的项；系统日志只删 log / anr / tombstone / dropbox 里的文件，空文件与空文件夹只在 Download、Documents、Pictures、DCIM、Movies 里动且最多 4 层，缩略图/临时目录整体清空但保留目录本身。另有「已卸载应用残留」（`Android/data|obb`，`Android/media` 单独标「谨慎」）与 20 MB 以上大文件两个逐条确认的列表，清理前弹确认列出清哪些类、能腾多少、哪一类有风险。扫描只读（`du` / `find` / `pm list`），删除走 root 且路径必须落在内部存储或写死的系统日志目录；页内「应用缓存」入口按应用统计 cache / code_cache / 外部 cache，单个或批量清理，微信、QQ 只清缓存，`MicroMsg`、`Tencent` 等聊天记录与图片目录一律不碰
  - 网络诊断：本机接口/网关/DNS、UDP 直连的 DNS 查询（A/AAAA/CNAME）、局域网 1–254 扫描并读 ARP 表、TCP 端口探测
  - 剪贴板与文本：读剪贴板并保留最近 50 条历史；可开启「后台采集」，由 root 把 READ_CLIPBOARD appop 设为 allow 后由前台服务跨应用记录，关闭时复位；JSON 美化/压缩、Base64、URL 编解码
  - 分享保存：在任意应用点「分享」选「保存到工具箱」，点保存即落盘到 box 统一输出路径；支持多文件、任意类型、链接内容下载与纯文本存成 `.txt`；同名文件可自动改名、覆盖或跳过，保存后按设置通知相册（落盘流程参考 Phone Saver，MIT）
  - 快捷方式：列出没有桌面入口的 exported Activity 并直接打开
  - 文本选中选项：删除或恢复各 App 加进「文本选中菜单」的选项
  - 分区刷写 / 提取：`/dev/block/by-name` 分区表；刷写走流式 `dd` + MD5 回读校验，提取用 root `dd` 写到指定目录（默认跟随设置的输出路径 `…/images`），可按需再读一遍分区比对 MD5
  - 玻璃 Dock：从壁纸生成毛玻璃 Dock，按原分辨率导出（写到设置的输出路径 `…/glassdock`）
  - 氢壁纸：主图 + 底图合成一张壁纸，状态栏阴影贴图与卡片投影、纯色/自定义底色、裁剪与缩放偏移，导出 PNG（`…/wallpaper`）
  - 壁纸图库：手机壁纸 / 电脑壁纸 / 头像 / 每日 Bing 在线浏览（分类 + 缩略图网格），详情页下载原图（`…/wallpaper-gallery`）或直接设为壁纸；顶部另有「从相册设为壁纸」入口。数据落本地缓存（分类 6 小时、条目 12 小时），再次打开直接用缓存、不重新拉取，右上角可手动刷新；另有「小米壁纸」来源（小米主题商店 WALLPAPER 专区，按分类取 1080×1920 竖图，「换一批」翻页）；以及「厂商壁纸」来源（开源仓库 kelecn/Built-in-wallpaper 收的 19 个品牌原厂壁纸，缩略图借 wsrv.nl 缩放）
  - 开机动画：视频 / GIF / 图片序列 → `bootanimation.zip`（帧全部 STORE，导出到设置的输出路径 `…/bootanim`）；另有「写入模块」页，可选任意本地 `bootanimation.zip`，校验结构后打包成 Magisk / KernelSU 模块，或直接写进 `/data/adb/modules/<id>`
   - GitHub 解析：解析 release 资产并生成镜像下载地址
   - GitHub 商店：代码货架（推荐 / 星榜 / 搜索，推荐与星榜都上滑加载更多；星榜走 GitHub 搜索 `topic:android-app stars:>200` 按星标降序；搜索切换排序 / 筛选条件即按新条件重搜，结果滚到底部加载更多）；项目详情自动把简介与 README 翻成中文（跳过代码块与图片行，无需密钥），README 的 Markdown / HTML 图片直接加载，顶栏按钮切回原文；下载只显示最新版本资产，数据与形态来自 moshengdeni/ghstore（MIT）
   - 逐级返回：各工具内部子界面（GitHub 商店详情、网盘目录、密码保险库、音乐/播客/小说/阅读、壁纸详情、云盘登录等）的返回键先退一层，退到顶层才退出工具
  - 资源索引：网络分类下的外部资源导航，分「阅读 / GKD订阅 / 洛雪音源 / adblock规则 / RSS订阅」五类；阅读类同时收书源、书源站点、净化规则与导入工具，RSS订阅类收录 1916 个中文 / 英文 / 社交平台 RSS 订阅源（来自 zerahchu/rsslist 的 OPML 合集）；支持搜索、分类计数、复制导入/订阅/音源/规则地址，书源可直接导入小说
  - 云盘解析：粘贴分享链接取直链并下载，支持夸克、UC、蓝奏云、蓝奏优享、光鸭云盘、123 云盘、115 网盘、139 和彩云、百度网盘、迅雷网盘；分「解析 / 登录」两页，蓝奏云等完全匿名可用，其余平台取直链需登录
  - 视频解析：粘贴分享链接取直链并下载，支持抖音、快手、微博、AcFun、哔哩哔哩、小红书；分「解析 / 登录」两页，小红书与 B 站高清需登录
  - Cloudflare 测速：延迟、下行与上行的实测带宽
  - 应用商店：应用宝、vivo、应用汇、7723、好游快爆五个来源搜直链，交给下载中心
  - 小米主题：主题 / 字体搜索（国区 + 国际站，OS 4/3/2 下拉选择），解析官方直链（`thm.market/download/v2`）后交给下载中心；支持分享串 / 裸 uuid 直达
  - 局域网会话：同一 Wi-Fi 下聊天与传文件
  - 幽灵模式：关闭 IMS（VoLTE \/ VoWiFi）注册并把网络锁到 LTE，让来电显示「用户不可达」而移动数据继续可用；开启前的网络掩码与设置会存成快照，关闭时逐项还原；内置通用 / 原生 Android / 小米 HyperOS / 三星 One UI / 一加 / vivo \/ Android 9–11 七套预设，可单卡或双卡，配合诊断与命令日志排查（需 root）
   - 临时邮箱：基于 Mail.tm 公共服务生成一次性邮箱，接收验证码与一次性邮件；自动轮询收件箱、可读正文、可复制地址，token 失效自动续期，重启应用后仍是同一个邮箱
   - 应用备份：把应用 APK（含 split）与 `/data/data/<包名>` 一起打包成 tar.gz 存到输出目录的 `app-backup/`，分「应用 / 备份文件」两页，支持多选、全选与单个/批量备份、恢复、删除；归档内含 `meta.json`、`apk/` 与 `data.tar.gz`。恢复时先用 `pm install -r -d -t` 安装 APK，再强制停止应用、解压数据并按当前 uid 改属主与 `restorecon`；兼容旧版仅含数据的归档；应用列表按数据大小排序；备份/恢复脚本写入 root 临时脚本执行，避免 shell 变量丢失导致空归档
    - 截图套壳：给截图套上手机壳图（默认内置壳图，也可选模糊 / 纯色 / 渐变背景），按壳图 alpha 裁切截图、叠加屏幕遮罩并加圆角与水印，导出 PNG（`…/screenshot`）
    - 铃声工坊：截取音频片段，设为来电 / 通知 / 闹钟铃声
    - 显示微调：DPI 密度、显示尺寸与系统动画缩放
    - 状态栏美化：状态栏时钟秒数、网速、电量百分比与隐藏图标，支持透明度与模糊参数调节；修改前自动备份系统设置键，可一键还原
    - 配色取色：从图片提取主色卡、prism 颜色选择器点击取色与渐变壁纸导出
    - 电池健康：电量、温度、充电功率与循环次数
    - 权限与 AppOps：敏感权限体检、撤销授权与高风险 AppOps
    - 自动化规则：按电量、充电、开机或定时执行 root 命令
    - SIM 国家码：双卡国家码临时改写、查看与还原
    - Markdown 笔记：两列卡片笔记，markdown 编辑与预览；支持打开任意文本 / Markdown 文件（选择器导入，可保存回原位置）
    - Logcat 实时日志：按级别 / 关键字过滤的实时 logcat，可暂停、清空、导出到输出目录；无 root 时退回本应用进程日志
    - 快捷开关：USB 调试、开发者选项、无线调试、动画缩放、指针位置、NFC、飞行模式等，读写 settings / svc / cmd 并回读确认
    - 性能监控：每秒采样 CPU 频率与温度、内存、电池、进程数、运行时长与近 30 秒负载
    - 应用组件：应用详情页补充 exported 组件与签名证书链速查
    - 文件管理：root 视角浏览 /sdcard、/data、/system，新建文件 / 文件夹、重命名、删除、只读预览文本
    - 文本编辑器：与 Markdown 笔记共用编辑器，支持打开外部文本文件
    - WebDAV 网盘：连接 WebDAV（PROPFIND 列目录、GET 下载）浏览与下载到输出目录
    - TLS 证书：查看站点证书链、有效期、剩余天数、序列号与 SHA-256
    - 订阅合并：hosts 页内合并最多 5 个订阅并去重，再写入系统或 systemless 模块
    - 本地音乐：扫描 MediaStore 音频，点击用共享播放器播放
    - 图片批量处理：多图压缩、改尺寸、转 JPEG / PNG / WebP
    - 设备报告：机型、系统、CPU 拓扑、内存、存储、电池汇总导出 Markdown / JSON
  - hosts 去广告：读 `/system/etc/hosts` 的规则条数、大小、修改时间与前 10 行预览；规则来源可在线订阅（默认 StevenBlack 源，解析上限 30000 条）、合并最多 5 个订阅去重，或内置 21 条精简规则；写入方式二选一——先备份再原子写 `/system/etc/hosts`（回读校验，只读分区会明确报错），或写成 `/data/adb/modules/box_hosts` 的 systemless 模块（不改只读分区，重启生效）；支持还原最近备份（只读分区自动改走模块）、移除模块与查看当前 hosts
  - CPU 调度：批量读每簇 cpufreq 的调速器、频率上下限、可用频点与驱动；四档预设（省电 / 均衡 / 性能 / 满血）按大小核分级换算频点（省电不再用 powersave 锁死，均衡保留原生动态调速器并设保底频率），逐簇写后回读；调度域卡片可单独改调速器和上下限、恢复该域出厂值；Uperf 机型库（assets/uperf_socs.json，数据来自 Uperf Game Turbo，Apache-2.0）按芯片平台匹配甜点 / 省电 / 空闲频点，簇不一致时不套用；「重启后保持」三件套——chmod 444 锁定、写入 `/data/adb/service.d/99-box-cpu.sh` 开机脚本（8/20/45/90/180 秒多次重放）、后台守护前台服务每 60 秒回写，另有开机广播重放
  - 密码管理：调用系统锁屏解锁（指纹 / 面容 / PIN / 图案 / 密码），保存标题 / 用户名 / 密码 / 备注 / 置顶，支持搜索、查看与随机密码生成；条目用 Android Keystore 密钥做 AES-256-GCM 加密落盘；支持 CSV 导入导出（导出前会提醒是明文）
  - 播客：粘贴 RSS / Atom 地址订阅，或从 Apple Podcasts 搜索与榜单一键订阅；解析节目与单集，后台播放（续播、倍速、快进快退、媒体通知）与下载到下载中心；支持 OPML 导入导出（数据源移植自 aimok04/podium）
  - 电台：国内在线电台（固定 countrycode=CN），按标签与关键词浏览搜索，收藏、后台播放与媒体通知；复用音乐 / 播客的同一条播放器（目录来自 radio-browser.info）
  - 影视资源：收录 136 个在线影视站、影视 APP、网盘 / 磁力搜索、字幕、TVBox 空壳与影视仓接口、直播源和开源项目；按分类、可用性、无需登录、精选筛选，详情页显示评分、版权 / 安全 / 隐私风险与检测时间；资源数据可在线刷新，点开交给浏览器，不抓取视频流（数据来自 laoma528/awesome-zhuiju-free，CC BY 4.0）
  - rss订阅：RSS / Atom 订阅阅读器，卡片列表按来源与时间排布；支持搜索、只看收藏、长按收藏、未读标记、订阅源管理与增量刷新、本地 OPML 文件导入订阅；点开在应用内读正文（保留原文图片 / 链接 / 排版，跟随深浅主题），也可跳浏览器看原文
  - 小说：支持阅读（Legado）书源的小说阅读器。书源可粘贴 JSON / 本地文件 / 网络订阅导入；跨书源搜书、取书籍详情与目录、沉浸式章节阅读；书架保存阅读进度。阅读页点击正文呼出操作栏，支持 5 种背景（白 / 黑 / 深灰 / 浅灰 / 护眼）、4 种翻页方式（滑动 / 翻页 / 滚动 / 仿真）、字号行距调节、换源、下载章节；滑动/翻页按屏幕分段，本章读完才进下一章。点朗读显示悬浮底栏（开始/暂停、上下章、速度 ±0.1），后台播放（系统 TTS 或填 API Key 用 MiMoTTS / SeedTTS）。规则解析覆盖 Jsoup 风格 `@` 选择器、`@CSS:` / `@XPath:` / `@Json:` / `$.`、`||` / `%%` / `##正则##替换` 与 `{{key/page}}` 变量；整段 JS 脚本书源、登录与付费章节不支持
  - tv：IPTV / M3U 订阅管理，内置高可用中文综合源（带镜像回退）与 iptv-org 源，可添加自定义订阅地址；按分组与关键词筛选、收藏频道，ExoPlayer 站内播放（HLS / m3u8），支持横屏全屏、点击隐藏控制层、重连与交给外部播放器
  - 摸鱼热榜：微博 / 知乎 / B 站热门 / 抖音 / 百度 / GitHub Trending 六个榜单聚合，单源独立容错，点条目光浏览器打开
  - 白噪音：离线合成白噪音、粉红噪音、棕噪音、雨声、海浪、风扇与篝火；音量五档、15/30/60 分钟定时关闭，AudioTrack 循环播放，锁屏可继续
  - 漫画：本地 CBZ / ZIP 与图片文件夹阅读器，压缩包复制到应用私有目录避免重复授权，文件夹保留持久读取权限；纵向连续翻页、图片采样解码与内存缓存、阅读进度自动保存。不内置任何在线漫画站点，网络漫画源由用户自行添加 JSON 规则（支持 html / json / nuxt 解析）：源管理、切换来源、关键词搜索 / 推荐浏览、漫画详情与章节列表、在线纵向看漫画
- **下载中心**（底栏独立一页）
  - 内建下载器：分片多线程（8–128，步进 8）+ Range 断点续传 + 多任务排队，ADM 式分段进度条与通知栏进度
  - 本地来源：`content://` / `file://` 链接走 ContentResolver 流复制落盘（不支持的 content 链接会给出明确报错）
  - 暂停 / 继续 / 重新下载 / 删除 / 打开（APK 走 PackageInstaller 安装，未授权「安装未知应用」时先跳到系统授权页）；每任务可覆盖线程数与分片大小，全局默认在 设置 → 下载器
  - 真名探测：按 Content-Disposition / 重定向 / MIME 补文件名与扩展名；每任务请求头（夸克游客 Cookie、视频 Referer 等）
  - 所有工具的下载统一进这里；未知类型文件点开直接转到文件所在目录
- **设置**：主题（跟随/浅色/深色）、主题色（FlClash 的 8 枚预设 + 自定义色相环 + 鲜明 / 淡彩 / 柔和 / 单色四种风格，整套配色由移植过来的 HCT 现算；默认灰 · 单色）、纯黑、玻璃 Dock、输出路径（所有工具产物的根目录，默认 `/sdcard/Download/box`）、下载器（线程数 8–128、步进 8、分片大小 1–64 MiB）

## 第三方来源

| 来源 | 用在哪 |
| --- | --- |
| [gitcode gh_mirrors/read3/read](https://gitcode.com/gh_mirrors/read3/read) | 小说工具的书源格式与真实示例来源（阅读书源索引仓库） |
| [LegadoTeam/legado](https://github.com/LegadoTeam/legado) | 小说工具的规则语法参考：Jsoup / JSONPath / XPath 书源解析 |
| [ScreamingHawk/phone-saver](https://github.com/ScreamingHawk/phone-saver) | 分享保存（MIT）：分享入口、文件名解析、同名文件策略与保存后通知相册的流程参考 |
| [laoma528/awesome-zhuiju-free](https://github.com/laoma528/awesome-zhuiju-free) | 影视资源工具的资源数据与可用性检测结果（CC BY 4.0），应用内保留原始风险标记与来源署名 |
| [liufuyou/read](https://github.com/liufuyou/read) | 资源索引「阅读」分类的数据来源（CC BY-SA 4.0），书源版权归各作者 |
| [Lin-arm/GKD_subscription](https://github.com/Lin-arm/GKD_subscription) | 资源索引「GKD订阅」分类的订阅地址与说明，规则版权归作者 |
| [Adpro-Team/GKD_THS_List](https://github.com/Adpro-Team/GKD_THS_List) | 资源索引「GKD订阅」分类的第三方订阅列表来源（CC BY-NC-SA 4.0） |
| [skxingyu/lx_music-](https://github.com/skxingyu/lx_music-) | 资源索引「洛雪音源」分类的本地音源包与在线音源地址，音源版权归各作者 |
| [zhiyuan1i/adblock_list](https://github.com/zhiyuan1i/adblock_list) | 资源索引「adblock规则」分类的中文区广告与隐私规则（GPL-3.0） |
| [217heidai/adblockfilters](https://github.com/217heidai/adblockfilters) | 资源索引「adblock规则」分类的 AdGuard / DNS / hosts 合并规则（GPL-3.0） |
| [zerahchu/rsslist](https://github.com/zerahchu/rsslist) | 资源索引「RSS订阅」分类的中英文 / 社交平台 OPML 订阅源合集，版权归各源作者 |
| [chen08209/prism_ui](https://github.com/chen08209/prism_ui) | 界面与配色规范（FlClash 的 Android 设计系统，GPL-3.0），`prism` 模块是 Compose 复刻 |
| [feice11/mochi-compose](https://github.com/feice11/mochi-compose) | 动效、手势与样式参数来源（Apache-2.0）：Motion Tokens 分档弹簧、Dock 透镜跟手 / 果冻落点、分段选择器拖尾与拖选、开关跟手弹簧 / 橡皮筋 / 果冻形变、iOS 字阶 / 连续圆角 / 列表与卡片 / 按钮 / 步进器 / 搜索栏 / 分页圆点 / 玻璃与弹层样式按它重构 |
| [CYQawa/YunX](https://github.com/CYQawa/YunX) | 云盘解析与视频解析（AGPL-3.0），10 个网盘与 6 个视频平台的解析链路按该项目移植 |
| [bacosta-d/adm-prism](https://github.com/bacosta-d/adm-prism) | 内建下载器引擎（ADM-COUI），分片下载、断点续传、进度与通知的移植来源 |
| [bacosta-d/Mosend](https://github.com/bacosta-d/Mosend) | 局域网会话的协议层与内容布局 |
| [FengGuan/AppMarket](https://gitlab.com/FengGuan/AppMarket) | 应用商店多来源搜索与直链，签名逻辑参考该实现 |
| [macherui/DevicesTool](https://github.com/macherui/DevicesTool) | 分区刷写的分区表与 dd 流程 |
| [Elaina-Liv/bootanim-maker](https://github.com/Elaina-Liv/bootanim-maker) | 开机动画的取帧、desc.txt 与模块结构 |
| [bjbjshao/RedmiK80Ultra-wallpaper-dock](https://github.com/bjbjshao/RedmiK80Ultra-wallpaper-dock) | 玻璃 Dock 的壁纸取色与毛玻璃方案 |
| 小米主题商店（`api.zhuti.xiaomi.com`） | 壁纸图库「小米壁纸」来源：按分类搜索壁纸，图片走 `ts.market.mi-img.com` |
| [kelecn/Built-in-wallpaper](https://github.com/kelecn/Built-in-wallpaper) | 壁纸图库「厂商壁纸」来源：三星/华为/小米/OPPO/vivo 等 19 个品牌的原厂壁纸 |
| [IT-NuanxinPro/wallpaper-gallery](https://github.com/IT-NuanxinPro/wallpaper-gallery) | 壁纸图库的数据接口与 `v1.` 数据编码（解码按 `codec.js` 移植），图片来自其图床仓库 `nuanXinProPic` |
| [hunshcn/gh-proxy](https://github.com/hunshcn/gh-proxy) | GitHub 解析使用的加速镜像 |
| [moshengdeni/ghstore](https://github.com/moshengdeni/ghstore) | GitHub 商店（代码货架）的推荐池、搜索查询与详情解析（MIT） |
| [Foxlape/GhostMode](https://github.com/Foxlape/GhostMode) | 幽灵模式工具（Apache-2.0）：IMS 关闭、网络掩码快照与七套内置预设命令按该项目移植 |
| [jjjyu1940/-app](https://github.com/jjjyu1940/-app) | 临时邮箱工具（MIT）：Mail.tm 临时邮箱的调用流程按该项目的 Web Client 移植 |
| [GTDaven/MyPassword](https://github.com/GTDaven/MyPassword) | 密码管理工具（Apache-2.0）：条目模型与交互参考，解锁改为系统验证，落盘改为 AES-GCM 加密 |
| [aimok04/podium](https://github.com/aimok04/podium) | 播客工具（GPL-3.0）：Apple Podcasts 搜索 / lookup / 榜单接口、RSS 订阅结构与 OPML 备份按该项目移植 |
| [radio-browser.info](https://www.radio-browser.info/) | 电台工具的公开目录：固定国内（CN）标签 / 名称检索与在线流地址 |
| 酷安 [@鼻炎重症患者](https://www.coolapk.com/u/1242221) | 小米主题工具的接口来源 |
| 酷安 [@for_hk流星](https://www.coolapk.com/u/555883) | 氢壁纸的合成思路与贴图（原版氢气应用作者） |
| 酷安 [@昆仑山下的儿子娃娃](https://www.coolapk.com/u/28019551) | hosts 去广告与 CPU 调度的来源 |
| [vivo 工具箱 3.5.1.0](file:///sdcard/Download/DSH-Go/vivotool-3.5.1.0/反编译分析.md) | 存储分析分类模型（移植）、应用备份、hosts 去广告、CPU 调度的功能口径与节点命令来源 |
| [Uperf Game Turbo 机型库](https://github.com/QiuChenly/uperf) | CPU 调度的 SoC 频点参考数据（Apache-2.0，`assets/uperf_socs.json` 与平台映射原样来自 vivo 工具箱内嵌副本） |

应用内「设置 → 开源许可」里有同一份清单，可直接点开或复制。

## 自定义网络漫画源

漫画页的「网络漫画」不内置任何站点，源配置以 JSON 对象或数组添加（可粘贴、从网络地址导入、随时删除）。在「添加网络漫画源」里可一键填入示例模板，字段说明：

- `name` / `baseUrl` / `headers`：源名称、站点根地址（可在规则里用 `{baseUrl}` 或 `{base}`）和通用请求头
- `search` / `browse`：列表规则，`url` 支持 `{keyword}`、`{page}`；`format` 为 `html`（JSoup CSS 选择器，`@text` / `@href` / `@src` / `@abs:href`）、`json` 或 `nuxt`（JSONPath，如 `$.data.list`）；`list` 是条目集合，`id` / `title` / `cover` / `author` 是单条字段，`hasMore` 可填 CSS 选择器或 JSONPath 判断是否有下一页
- `detail`：漫画详情页规则与 `chapters` 目录规则（`list` / `id` / `title` / `locked`）
- `chapter`：章节页规则，`url` 支持 `{id}`、`{comicId}`、`{chapterId}`，`images` 解析图片地址列表，`imageReferer` / `imageHeaders` 指定图片请求所需 Referer 与请求头
- 支持字段管道：`|trim`、`|url`、`|regex:...`、`|replace:a=>b`

## 构建

需要 Android SDK 37 与 JDK 17：

```bash
gradle :app:assembleDebug
```

模块划分：`prism` 是界面库源码（已随仓库提供），`parse` 是解析层（云盘 / 视频），`lan` 是局域网会话，`ghost` 是幽灵模式内核（预设、快照恢复、root 执行），`core` 是共享层（路径规则、root 执行入口、格式化、文件名 / MIME、User-Agent）。

> 刷写、应用管理、默认应用、终端等依赖 root；未授权时对应页面会提示。
