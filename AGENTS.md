# 构建与发布约定

- 默认只构建 debug：`bash gradlew :app:assembleDebug`，产物在 `app/build/outputs/apk/debug/app-debug.apk`。
- 构建成功后把这轮的改动提交到 git（只提交本次相关文件，别把别人未完成的改动一起裹进去）。
- 没有明确指令不要构建 release，也不要 `git push`、不要发 GitHub release（`tools/push_release.sh` 只在明确要求时用）。
- 构建慢先查进程：遗留的 Gradle / Kotlin daemon 会抢光 CPU，构建前确认没有多余 daemon 在跑。
