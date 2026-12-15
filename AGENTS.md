# 构建与发布约定

- 默认只构建 debug：`bash gradlew :app:assembleDebug`，产物在 `app/build/outputs/apk/debug/app-debug.apk`。
- 构建成功后把这轮的改动提交到 git（只提交本次相关文件，别把别人未完成的改动一起裹进去）。
- 收尾回复里必须交付 APK 产物：把 `app-debug.apk` 拷到 `/sdcard/Download/DSH-Go/box-<版本>-debug.apk`，并在最终回复里用 present 把这份 APK 交出去，而不是只在正文里提路径。
- 没有明确指令不要构建 release，也不要 `git push`、不要发 GitHub release（`tools/push_release.sh` 只在明确要求时用）。
- 构建慢先查进程：遗留的 Gradle / Kotlin daemon 会抢光 CPU，构建前确认没有多余 daemon 在跑。
- 构建一律前台同步跑，不挂后台任务；构建完检查 `ps -eo args | grep java`，有残留 daemon 直接 kill，别让它继续占 CPU。
