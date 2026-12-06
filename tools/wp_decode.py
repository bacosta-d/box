#!/usr/bin/env python3
"""解码 wallpaper-gallery 的 v1.x 编码数据（Base64 + 字符映射 + 反转）。

与 src/utils/common/codec.js 等价，用于本地查看与验证数据结构。
"""
import base64
import json
import sys

ENCODE = {
    'A': 'Q', 'B': 'W', 'C': 'E', 'D': 'R', 'E': 'T', 'F': 'Y', 'G': 'U',
    'H': 'I', 'I': 'O', 'J': 'P', 'K': 'A', 'L': 'S', 'M': 'D', 'N': 'F',
    'O': 'G', 'P': 'H', 'Q': 'J', 'R': 'K', 'S': 'L', 'T': 'Z', 'U': 'X',
    'V': 'C', 'W': 'V', 'X': 'B', 'Y': 'N', 'Z': 'M',
    'a': 'q', 'b': 'w', 'c': 'e', 'd': 'r', 'e': 't', 'f': 'y', 'g': 'u',
    'h': 'i', 'i': 'o', 'j': 'p', 'k': 'a', 'l': 's', 'm': 'd', 'n': 'f',
    'o': 'g', 'p': 'h', 'q': 'j', 'r': 'k', 's': 'l', 't': 'z', 'u': 'x',
    'v': 'c', 'w': 'v', 'x': 'b', 'y': 'n', 'z': 'm',
    '0': '5', '1': '6', '2': '7', '3': '8', '4': '9',
    '5': '0', '6': '1', '7': '2', '8': '3', '9': '4',
    '+': '-', '/': '_', '=': '.',
}
DECODE = {v: k for k, v in ENCODE.items()}
PREFIX = 'v1.'


def decode_data(encoded: str) -> str:
    if not encoded.startswith(PREFIX):
        raise ValueError('Invalid data format')
    reversed_part = encoded[len(PREFIX):][::-1]
    b64 = ''.join(DECODE.get(c, c) for c in reversed_part)
    raw = base64.b64decode(b64 + '=' * (-len(b64) % 4))
    return raw.decode('utf-8')


def main():
    path = sys.argv[1]
    with open(path, encoding='utf-8') as fh:
        data = json.load(fh)
    payload = data.get('blob') or data.get('payload')
    if payload:
        data = json.loads(decode_data(payload))
    print(json.dumps(data, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
