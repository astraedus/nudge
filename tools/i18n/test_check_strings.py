"""Unit cases for check_strings.py's per-string lint (run in CI: `python3 tools/i18n/test_check_strings.py`).

Why this exists: the positional-placeholder rule once searched the raw text for `%[flags]d`, so an
escaped percent followed by a space and a word starting with d/s/f ("38 %% du temps", "%% der Zeit",
"%% das vezes") read as the format "% d". Three translators reworded natural sentences around that
tool bug before it was found. These cases pin both directions: a literal percent never trips it, and
a real unnumbered placeholder among several still does.
"""
import os
import sys
import unittest

sys.dont_write_bytecode = True  # no __pycache__ in the repo
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_strings  # noqa: E402

POSITIONAL = 'several placeholders must be positional'


def lint(text):
    return check_strings.lint_text('values-xx', 'key', text)


class PositionalRuleTest(unittest.TestCase):

    def test_an_escaped_percent_before_a_word_is_not_a_placeholder(self):
        for text in (
            '%1$d%% der Zeit in %2$s',          # de
            '%1$d%% das vezes em %2$s',          # pt-BR
            '%1$d%% de las veces en %2$s',       # es
            '%1$d %% du temps en %2$s et %3$d %% en %4$s. %5$s',  # fr, with spaces
            '%1$d%% für %2$s',              # "%% f" shape
            '%1$d%% sur %2$s',                   # "%% s" shape
        ):
            with self.subTest(text=text):
                self.assertEqual([], lint(text))

    def test_several_unnumbered_placeholders_still_fail(self):
        for text in ('%s and %s', '%1$s took %d', '%d%% of %s'):
            with self.subTest(text=text):
                self.assertTrue(any(POSITIONAL in e for e in lint(text)), lint(text))

    def test_one_unnumbered_placeholder_is_fine(self):
        self.assertEqual([], lint('%d%% done'))

    def test_placeholders_skip_the_escaped_percent(self):
        self.assertEqual([(1, 'd'), (2, 's')], check_strings.placeholders('%1$d%% der %2$s'))

    def test_an_unescaped_apostrophe_fails(self):
        self.assertTrue(any('apostrophe' in e for e in lint("don't")))
        self.assertEqual([], lint("don\\'t"))



class ImpliedQuantityTest(unittest.TestCase):
    """fr/pt `one` is 0 and 1, ru/uk `one` is 1, 21, 31 ...: a countless `one` fails lint (CI run
    50712036958 failed on ten of them after six minutes)."""

    def errors(self, lang, one, ignored=False):
        return check_strings.implied_quantity_errors('values-xx', 'p', lang, {'one': one}, ignored)

    def test_a_countless_one_fails_where_one_is_more_than_1(self):
        for lang in ('fr', 'pt', 'ru', 'uk'):
            with self.subTest(lang=lang):
                self.assertTrue(self.errors(lang, 'Le tout en un seul jour.'))

    def test_a_count_or_a_tools_ignore_passes(self):
        self.assertEqual([], self.errors('fr', 'Sur %1$s jour.'))
        self.assertEqual([], self.errors('ru', ' день подряд', ignored=True))

    def test_languages_whose_one_is_exactly_1_may_drop_the_count(self):
        for lang in ('en', 'de', 'es'):
            with self.subTest(lang=lang):
                self.assertEqual([], self.errors(lang, 'All on one day.'))


if __name__ == '__main__':
    unittest.main()
