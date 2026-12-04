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
for path in sorted(SRC.glob('*Page.kt')):
    if 'withDockBottom(padding)' in path.read_text():
        print('  %-24s 仍在用 withDockBottom' % path.name)
