#!/usr/bin/env python3
"""Static checks on the app's string resources, runnable without Gradle.

Why it exists: the project never builds on the laptop (CI only), so a typo'd `R.string.x`, an
unescaped apostrophe or a translation that drops a `%1$s` would otherwise surface only after a
six-minute CI round trip, or (for placeholders) as a crash on a phone set to that language. This
catches those classes in a second. CI enforces the same invariants in
`app/src/test/.../i18n/StringResourcesTest.kt`; this script is the fast local mirror.

Checks:
  1. Every `R.string.x` / `R.plurals.x` named in app Kotlin (main + test) exists in res/values.
  2. No name is defined twice across res/values/*.xml; no <string-array> (Weblate cannot edit it).
  3. Unescaped apostrophes (aapt2 rejects them) and non-positional placeholders when a string has
     more than one (`%s ... %d` cannot be reordered by a translator).
  4. Each res/values-<lang>/strings.xml: no key the default lacks, no translatable="false" key,
     the same placeholders as English per key, the plural quantities that language needs, and
     (lint's ImpliedQuantity) a count in `one` where that category is more than the number 1.
     Missing keys are listed (a warning, like lint's MissingTranslation) unless --strict.

Usage: tools/i18n/check_strings.py [--strict]   (run from the repo root)
Exit 1 on any error.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

RES = 'app/src/main/res'
KOTLIN_ROOTS = ['app/src/main/java', 'app/src/test/java', 'app/src/qa/java']

# CLDR plural categories Android asks for, per language (values-<qualifier> prefix). fr/es/pt
# gained `many` in newer CLDR (for 1 000 000-style numbers); lint's MissingQuantity wants it, so
# every plural in those languages carries it too.
REQUIRED_QUANTITIES = {
    'en': {'one', 'other'},
    'de': {'one', 'other'},
    'fr': {'one', 'many', 'other'},
    'es': {'one', 'many', 'other'},
    'pt': {'one', 'many', 'other'},
    'ru': {'one', 'few', 'many', 'other'},
    'uk': {'one', 'few', 'many', 'other'},
}

# Strings whose code passes MORE args than the English uses, so a language picks the one it reads
# naturally. The hour labels get %1$d = the 12-hour number and %2$d = the 0-23 hour: English draws
# "9am" from %1$d, and a 24-hour language writes "21 Uhr" / "21:00" from %2$d. Exact parity would
# force every language onto the English 12-hour clock. Mirrored in StringResourcesTest.
CHOICE_ARGS = {
    'insights_hour_am': {(1, 'd'), (2, 'd')},
    'insights_hour_pm': {(1, 'd'), (2, 'd')},
}

# Languages whose CLDR `one` covers more numbers than 1: fr and pt also 0, ru and uk also 21, 31,
# 101 ... A `one` item with no count ("Le tout en un seul jour.") then reads wrong for those, and
# lint's ImpliedQuantity is an ERROR that only surfaces six minutes into CI. en, de, es: `one` is 1.
ONE_COVERS_MORE = {'fr', 'pt', 'ru', 'uk'}
TOOLS_IGNORE = '{http://schemas.android.com/tools}ignore'

PLACEHOLDER = re.compile(r'%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdfxXc%])')


def placeholders(text):
    """The set of (position, conversion) a format string uses; `%%` is not a placeholder."""
    found = []
    auto = 0
    for m in PLACEHOLDER.finditer(text):
        conv = m.group(2)
        if conv == '%':
            continue
        if m.group(1):
            pos = int(m.group(1))
        else:
            auto += 1
            pos = auto
        found.append((pos, 's' if conv == 's' else conv))
    return found


def implied_quantity_errors(where, name, lang, items, ignored):
    """Mirror of lint's ImpliedQuantity for one plural. `ignored` = it carries
    tools:ignore="ImpliedQuantity", which is right only for a suffix drawn after a separately
    rendered number (its `one` form then agrees with every number in that category)."""
    one = items.get('one')
    if lang not in ONE_COVERS_MORE or one is None or ignored or placeholders(one):
        return []
    return [f'{where}: plurals {name}[one] has no count, but "one" in {lang} is not only 1 '
            f'(ImpliedQuantity): add the %1$d/%1$s, or tools:ignore if the number is drawn apart']


def strip_quoted(text):
    """Text with "..." segments removed (an apostrophe inside quotes is legal)."""
    return re.sub(r'(?<!\\)"[^"]*(?<!\\)"', '', text)


def load(path):
    """name -> ('string', text, translatable) | ('plurals', {quantity: text}, translatable, ignore)."""
    out = {}
    errors = []
    root = ET.parse(path).getroot()
    for el in root:
        if not isinstance(el.tag, str):
            continue
        name = el.get('name')
        translatable = el.get('translatable') != 'false'
        if el.tag == 'string':
            text = ''.join(el.itertext())
            kind = ('string', text, translatable)
        elif el.tag == 'plurals':
            items = {i.get('quantity'): ''.join(i.itertext()) for i in el.findall('item')}
            kind = ('plurals', items, translatable, 'ImpliedQuantity' in (el.get(TOOLS_IGNORE) or ''))
        elif el.tag == 'string-array':
            errors.append(f'{path}: <string-array name="{name}"> (use named <string>s; Weblate)')
            continue
        else:
            continue
        if name in out:
            errors.append(f'{path}: "{name}" defined twice')
        out[name] = kind
    return out, errors


def texts(entry):
    return [entry[1]] if entry[0] == 'string' else list(entry[1].values())


def lint_text(where, name, text):
    errors = []
    if re.search(r"(?<!\\)'", strip_quoted(text)):
        errors.append(f"{where}: {name}: unescaped apostrophe (write \\')")
    ph = placeholders(text)
    # Scan with PLACEHOLDER, never a bare search: it consumes `%%` first, so "38 %% du temps" is a
    # literal percent, not a "% d" with a space flag (that false positive made three translators
    # reword recap_trend_line).
    unnumbered = [m for m in PLACEHOLDER.finditer(text) if m.group(2) != '%' and not m.group(1)]
    if len(ph) > 1 and unnumbered:
        errors.append(f'{where}: {name}: several placeholders must be positional (%1$s, %2$d)')
    return errors


def main():
    strict = '--strict' in sys.argv
    errors, warnings = [], []

    default = {}
    for f in sorted(os.listdir(f'{RES}/values')):
        if f.endswith('.xml'):
            entries, errs = load(f'{RES}/values/{f}')
            errors += errs
            for name, entry in entries.items():
                if name in default:
                    errors.append(f'values/{f}: "{name}" also defined in another values/ file')
                default[name] = entry
                for t in texts(entry):
                    errors += lint_text(f'values/{f}', name, t)
                if entry[0] == 'plurals' and not REQUIRED_QUANTITIES['en'] <= set(entry[1]):
                    errors.append(f'values/{f}: plurals {name} needs one + other')

    # 1. Kotlin references resolve.
    ref = re.compile(r'\bR\.(string|plurals)\.([A-Za-z0-9_]+)')
    for root_dir in KOTLIN_ROOTS:
        for dirpath, _, files in os.walk(root_dir):
            for fn in files:
                if not fn.endswith('.kt'):
                    continue
                path = os.path.join(dirpath, fn)
                for lineno, line in enumerate(open(path, encoding='utf-8'), 1):
                    stripped = line.lstrip()
                    # Kotlin comments NEST: `values/*.xml` inside a KDoc opens a second comment
                    # that never closes, and the file fails to compile ("Unclosed comment").
                    # Writing paths into KDoc is common in extraction work, and CI is the only
                    # compiler here, so catch it in seconds instead of a 6-minute round trip.
                    if stripped.startswith('*') and '/*' in stripped:
                        errors.append(f'{path}:{lineno}: "/*" inside a comment opens a nested '
                                      'comment in Kotlin (rephrase, e.g. "values/ XML files")')
                    if stripped.startswith(('*', '//', '/*')):
                        continue  # KDoc prose like `R.string.x` is not a reference
                    for kind, name in ref.findall(line.split('//')[0]):
                        entry = default.get(name)
                        if entry is None:
                            errors.append(f'{path}:{lineno}: R.{kind}.{name} not in res/values')
                        elif (entry[0] == 'plurals') != (kind == 'plurals'):
                            errors.append(f'{path}:{lineno}: R.{kind}.{name} is a {entry[0]}')

    # 4. Translations.
    translatable = {n: e for n, e in default.items() if e[2]}
    for d in sorted(os.listdir(RES)):
        if not d.startswith('values-') or not os.path.isfile(f'{RES}/{d}/strings.xml'):
            continue
        lang = d.split('-')[1]
        if lang == 'night' or re.fullmatch(r'v\d+', lang):
            continue  # configuration qualifiers, not languages
        # A language outside REQUIRED_QUANTITIES is in progress on Weblate: the build leaves it
        # out (shippedLanguages / localeFilters in app/build.gradle.kts), so only its keys and
        # placeholders are checked here, not plural categories or completeness.
        in_progress = lang not in REQUIRED_QUANTITIES
        entries, errs = load(f'{RES}/{d}/strings.xml')
        errors += errs
        others = [f for f in os.listdir(f'{RES}/{d}') if f.endswith('.xml') and f != 'strings.xml']
        for f in others:
            if 'string' in open(f'{RES}/{d}/{f}', encoding='utf-8').read():
                warnings.append(f'{d}/{f}: keep translations in strings.xml only (Weblate)')
        for name, entry in entries.items():
            src = default.get(name)
            if src is None:
                errors.append(f'{d}: "{name}" is not in values/ (ExtraTranslation)')
                continue
            if not src[2]:
                errors.append(f'{d}: "{name}" is translatable="false" in values/')
                continue
            if src[0] != entry[0]:
                errors.append(f'{d}: "{name}" is a {entry[0]} but values/ has a {src[0]}')
                continue
            for t in texts(entry):
                errors += lint_text(d, name, t)
            if entry[0] == 'string' and name in CHOICE_ARGS:
                got = set(placeholders(entry[1]))
                if not got or not got <= CHOICE_ARGS[name]:
                    errors.append(f'{d}: {name}: placeholders {sorted(got)} must be a non-empty '
                                  f'subset of {sorted(CHOICE_ARGS[name])}')
            elif entry[0] == 'string':
                if sorted(placeholders(entry[1])) != sorted(placeholders(src[1])):
                    errors.append(f'{d}: {name}: placeholders {placeholders(entry[1])} '
                                  f'!= English {placeholders(src[1])}')
            elif in_progress:
                eng = set(placeholders(src[1].get('other', '')))
                for q, t in entry[1].items():
                    if not set(placeholders(t)) <= eng:
                        errors.append(f'{d}: {name}[{q}]: placeholders not in English {eng}')
            else:
                errors += implied_quantity_errors(d, name, lang, entry[1], entry[3])
                need = REQUIRED_QUANTITIES[lang]
                if not need <= set(entry[1]):
                    errors.append(f'{d}: plurals {name} lacks {sorted(need - set(entry[1]))}')
                eng = set(placeholders(src[1].get('other', '')))
                for q, t in entry[1].items():
                    # A `one` form may drop the count ("a minute"), so only `other`-like forms
                    # must carry every English placeholder; no form may invent a new one.
                    got = set(placeholders(t))
                    if not got <= eng:
                        errors.append(f'{d}: {name}[{q}]: placeholders {got} not in English {eng}')
                    if q in ('other', 'many', 'few') and got != eng:
                        errors.append(f'{d}: {name}[{q}]: placeholders {got} != English {eng}')
        missing = sorted(set(translatable) - set(entries))
        if in_progress:
            warnings.append(f'{d}: in progress, {len(entries)}/{len(translatable)} translated, '
                            'not built into the app')
        elif missing:
            msg = f'{d}: {len(missing)} missing: {", ".join(missing[:15])}' + (
                ' ...' if len(missing) > 15 else '')
            (errors if strict else warnings).append(msg)

    for w in warnings:
        print('WARN ', w)
    for e in errors:
        print('ERROR', e)
    n_plurals = sum(1 for e in default.values() if e[0] == 'plurals')
    print(f'{len(default)} default entries ({n_plurals} plurals, '
          f'{len(default) - len(translatable)} untranslatable); {len(errors)} errors')
    sys.exit(1 if errors else 0)


if __name__ == '__main__':
    main()
