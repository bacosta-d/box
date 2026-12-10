#!/usr/bin/env python3
"""检查各页面是否符合 prism 规范：行必须在分组卡内、空状态用统一组件等。"""
import pathlib
import re

SRC = pathlib.Path('/workspace/box/app/src/main/java/com/bacosta/d/box')

ROW_TYPES = ('PrismListRow(', 'PrismValueRow(', 'PrismToggleRow(')

print('=== 1. 行是否在 PrismListGroup 内（按括号配对粗判） ===')
for path in sorted(SRC.glob('*Page.kt')):
    lines = path.read_text().splitlines()
    stack = []
    problems = []
    for i, line in enumerate(lines, 1):
        s = line.strip()
        if s.startswith('PrismListGroup {'):
            stack.append(i)
        if s.startswith(ROW_TYPES) and not stack:
            problems.append((i, s[:38]))
        # 粗略统计大括号平衡
        stack_depth = 0
    if problems:
        print('  %-24s 疑似裸行: %s' % (path.name, problems[:6]))

print()
print('=== 2. 是否还有手写空状态（未用 BoxEmptyState） ===')
for path in sorted(SRC.glob('*Page.kt')):
    t = path.read_text()
    if 'PrismEmptyState(' in t and 'BoxEmptyState(' not in t:
        print('  %-24s 用了裸 PrismEmptyState（应换成 BoxEmptyState）' % path.name)

print()
print('=== 3. 重复实现残留检查 ===')
checks = {
    '自带刷新按钮图标': r'Icons\.Rounded\.Refresh',
    '自带返回箭头': r'PrismGlyphs\.Chevron\(color = colors\.onSurface',
    '自带 octet-stream 下载': r'application/octet-stream',
    '自带 URLEncoder': r'URLEncoder\.encode',
    '自带 HttpURLConnection': r'HttpURLConnection',
    '手写空状态文案': r'PrismListRow\(title = "没有',
}
for label, pat in checks.items():
    hits = []
    for path in sorted(SRC.glob('*.kt')):
        if path.name in ('BoxCommon.kt', 'Net.kt', 'Format.kt'):
            continue
        n = len(re.findall(pat, path.read_text()))
        if n:
            hits.append('%s(%d)' % (path.stem, n))
    print('  %-22s %s' % (label, ', '.join(hits) if hits else '无'))

print()
print('=== 4. 独立页不该用 withDockBottom（108dp） ===')
# 底部浮动 Dock 只存在于 4 个 tab 里（面板 / 工具箱 / 下载 / 设置）。
# 独立路由页（点工具进去的那些）底部没有 Dock，留 108dp 是空的。
TAB_PAGES = {'DashboardPage.kt', 'ToolsPage.kt', 'SettingsPage.kt', 'DownloadsPage.kt'}
for path in sorted(SRC.glob('*Page.kt')):
    if 'withDockBottom(padding)' in path.read_text() and path.name not in TAB_PAGES:
        print('  %-24s 仍在用 withDockBottom' % path.name)

print()
print('=== 5. 内联正则（每次调用都重新编译） ===')
import re as _re

# 判据：Regex( 出现在**赋值给 val 的语句**里（含跨行）就是静态声明，
# 只编译一次；否则就是内联在函数体里，每次调用都要重新编译。
# 用「向前找最近的 val 赋值」来区分：若本行或上一行（跨行声明时）
# 处于 `val 名字 =` 之后且还没遇到右括号，则算静态声明。
for root in ('app/src/main/java', 'core/src/main/java', 'parse/src/main/java',
             'lan/src/main/java', 'ghost/src/main/java'):
    base = pathlib.Path('/workspace/box') / root
    if not base.is_dir():
        continue
    for path in sorted(base.rglob('*.kt')):
        lines = path.read_text().split('\n')
        hits = []
        pending_val = False
        in_call = False
        for i, line in enumerate(lines, 1):
            stripped = line.strip()
            if not stripped:
                continue
            # 先处理「上一行开启了跨行 val 声明」：本行落在声明内就不算内联。
            # 必须在检查 Regex( 之前做，否则 `val X =` 那行会被提前跳过。
            if pending_val:
                if ')' in stripped:
                    pending_val = False
                continue
            # 跨行的静态声明开头：`val X =`（后面换行才是 Regex(...)）
            if _re.match(r'^(private |internal )?val \w+(\s*:\s*[^=]+)?\s*=\s*$', stripped):
                pending_val = True
                continue
            if 'Regex(' not in stripped:
                continue
            if stripped.startswith(('//', '*')):
                continue
            # 静态声明：`val 名字 = Regex(...)` 或 `val 名字 =` 后换行
            # val 名字: 类型 = Regex(...)  /  val 名字 = Regex(...)
            if _re.match(r'^(private |internal )?val \w+(\s*:\s*[^=]+)? = Regex', stripped):
                continue
            if _re.match(r'^(private |internal )?val \w+(\s*:\s*[^=]+)? = ', stripped):
                pending_val = True
                continue
            if _re.match(r'^(private |internal )?val \w+(\s*:\s*[^=]+)?$', stripped):
                pending_val = True
                continue
            # 静态初始化列表：Rule(Platform, "kind", Regex(...))
            # 注意不能只判 `^\w+\(` —— 那会把行首就是 `Regex(...)` 的调用也吃掉。
            if _re.match(r'^\w+\(', stripped) and not stripped.startswith('Regex('):
                continue
            # 多行 Rule( ... ) 的续行：上一行开了括号
            if in_call:
                if stripped.startswith(')') or stripped.endswith('),'):
                    in_call = False
                continue
            # 缓存 lambda 里的 Regex：getOrPut(name) { Regex(...) } 只编译一次
            if _re.search(r'\{\s*$', stripped) and 'getOrPut' in stripped:
                in_call = True
                continue
            # 跨行的静态声明续行：`private val X =` 后面换行才是 Regex(...)
            if _re.match(r'^(private |internal )?val \w+(\s*:\s*[^=]+)? =$', stripped):
                pending_val = True
                continue
            hits.append((i, stripped[:60]))
        if hits:
            print('  %-28s %s' % (path.name, hits[:3]))

print('  提示：跨行 val 声明与 getOrPut 缓存里的 Regex 属静态声明，可能被误报，人工确认即可。')
