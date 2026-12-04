# 自用工具箱

root 级 Android 工具箱，Kotlin + Jetpack Compose，界面用 prism 视觉（iOS 度量 + 种子配色 + 表面层级）。

包名 `com.bacosta.d.box`，minSdk 26 / targetSdk 37。

## 截图

| 本机 | 工具箱 |
| --- | --- |
| ![本机](docs/screenshot-home.png) | ![工具箱](docs/screenshot-tools.png) |

## 功能

- **本机**：设备型号 / 厂商系统版本（HyperOS 等）/ 活跃槽 `_a` `_b` / 内存存储 / 性能电源 / 运行环境；标题栏电源按钮是高级重启菜单（关机、软重启、bootloader、recovery、download、EDL）
- **工具箱**（系统 / 网络 / 美化分类）
  - 默认应用：桌面、浏览器、安装器、下载器等默认项，走系统角色与首选应用记录
  - 系统异常日志：dropbox、tombstone、logcat 崩溃缓冲区，只读
  - 终端：持久 root shell，命令历史、`adb shell …` 自动去前缀
  - 应用管理：卸载（当前用户）、禁用/启用、清除数据、恢复
  - 快捷方式：列出没有桌面入口的 exported Activity 并直接打开
  - 分区刷写 / 提取：`/dev/block/by-name` 分区表；刷写走流式 `dd` + MD5 回读校验，提取用 root `dd` 写到指定目录（默认跟随设置的输出路径 `…/images`），可按需再读一遍分区比对 MD5
  - 玻璃 Dock：从壁纸生成毛玻璃 Dock，按原分辨率导出（写到设置的输出路径 `…/glassdock`）
  - GitHub 解析：解析 release 资产并生成镜像下载地址
  - 云盘解析：粘贴分享链接取直链并下载，支持夸克、UC、蓝奏云、蓝奏优享、光鸭云盘、123 云盘、115 网盘、139 和彩云、百度网盘、迅雷网盘；分「解析 / 登录」两页，蓝奏云等完全匿名可用，其余平台取直链需登录
  - 视频解析：粘贴分享链接取直链并下载，支持抖音、快手、微博、AcFun、哔哩哔哩、小红书；分「解析 / 登录」两页，小红书与 B 站高清需登录
  - 小米主题：主题 / 字体搜索（国区 + 国际站，OS 4/3/2 下拉选择），解析官方直链（`thm.market/download/v2`）后交给系统下载（`ACTION_VIEW` + `application/octet-stream` + chooser）；支持分享串 / 裸 uuid 直达
  - 开机动画：视频 / GIF / 图片序列 → `bootanimation.zip`（帧全部 STORE，导出到设置的输出路径 `…/bootanim`）；另有「写入模块」页，可选任意本地 `bootanimation.zip`，校验结构后打包成 Magisk / KernelSU 模块，或直接写进 `/data/adb/modules/<id>`
- **设置**：主题（跟随/浅色/深色）、主题色、纯黑、玻璃 Dock、输出路径（所有工具产物的根目录，默认 `/sdcard/Download/box`）

## 第三方来源

解析层的实现移植自 [CYQawa/YunX](https://github.com/CYQawa/YunX)（AGPL-3.0），
其余来源见应用内「设置 → 代码来源」。

## 构建

需要 Android SDK 37 与 JDK 17：

```bash
gradle :app:assembleDebug
```

`prism` 模块是界面库源码，已随仓库提供。`parse` 模块是解析层（云盘 / 视频），`lan` 模块是局域网会话。

> 刷写、应用管理、默认应用、终端等依赖 root；未授权时对应页面会提示。
