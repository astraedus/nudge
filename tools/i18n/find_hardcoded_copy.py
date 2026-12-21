#!/usr/bin/env python3
"""List string literals in Kotlin sources that look like user-visible copy.

A heuristic audit for the i18n rule in CLAUDE.md ("Adding or changing a string"): every word a
person reads comes from res/values/strings.xml. It skips comments, log calls, keys, ids, package
names and regexes, and reports what is left so a human can judge it.

Usage: tools/i18n/find_hardcoded_copy.py [source-root] [--list]
  default root: app/src/main/java/com/astraedus/nudge
"""
import collections
import os
import re
import sys

SKIP_LINE = re.compile(
    r'\b(Log\.[dewiv]|NudgeLogger|logD|logW|logE|logI|log\(|Timber|println|require\(|check\('
    r'|error\(|Exception\(|TAG\b|Regex\(|const val|putExtra|PreferencesKey|@Query|@Entity'
    r'|execSQL|testTag|Uri\.parse|Intent\(|Settings\.ACTION|\.d\(|\.w\(|\.e\(|\.i\()'
)
STR = re.compile(r'"((?:[^"\\$]|\\.|\$\{[^}]*\}|\$[A-Za-z_])*)"')


def strip_block_comments(src: str) -> str:
    return re.sub(r'/\*.*?\*/', lambda m: '\n' * m.group(0).count('\n'), src, flags=re.S)


def candidates(path: str):
    src = strip_block_comments(open(path, encoding='utf-8').read())
    for lineno, line in enumerate(src.split('\n'), 1):
        code = re.sub(r'(?<![:"])//.*$', '', line)
        if '"""' in code or SKIP_LINE.search(code):
            continue
        for m in STR.finditer(code):
            s = m.group(1)
            plain = re.sub(r'\$\{[^}]*\}|\$[A-Za-z_]\w*', '', s)
            if not re.search(r'[A-Za-z]{2,}', plain):
                continue
            if re.fullmatch(r'[a-z0-9_.:/\-]+', plain) or re.fullmatch(r'[A-Z0-9_]+', plain):
                continue
            if re.match(r'(com|android|dev|org|androidx|java|kotlin)\.', plain):
                continue
            looks_like_copy = (
                ' ' in plain.strip()
                or re.match(r'[A-Z][a-z]', plain)
                or plain.endswith(('.', '?', '!', ':'))
            )
            if looks_like_copy:
                yield lineno, s


def main() -> None:
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    root = args[0] if args else 'app/src/main/java/com/astraedus/nudge'
    listing = '--list' in sys.argv
    found = collections.defaultdict(list)
    for dirpath, _, files in os.walk(root):
        for name in files:
            if name.endswith('.kt'):
                path = os.path.join(dirpath, name)
                found[os.path.relpath(path, root)] = list(candidates(path))
    total = 0
    for path in sorted(found, key=lambda k: -len(found[k])):
        hits = found[path]
        if not hits:
            continue
        total += len(hits)
        if listing:
            for lineno, s in hits:
                print(f'{path}:{lineno}: "{s}"')
        else:
            print(len(hits), path)
    print('TOTAL', total, 'FILES', sum(1 for v in found.values() if v))


if __name__ == '__main__':
    main()
