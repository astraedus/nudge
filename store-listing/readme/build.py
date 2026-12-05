#!/usr/bin/env python3
"""Draws the README pictures: the banner (`store-listing/feature-graphic.png`) and the framed
screens in `store-listing/readme/`.

Why this exists: the old README pictures were phone screenshots framed by a template, taken on the
2026-05 maroon UI. The app moved to the teal theme and nobody re-took them, so for seven months the
README showed an app that no longer existed. Now the screens come from code
(`app/src/test/.../ui/gallery/ReadmeShots.kt`, fictional fixture data, never a real phone) and
this script frames them, so a UI change is two commands away from a current README:

    ./gradlew :app:recordPaparazziDebug --tests '*ReadmeShots*' --max-workers=2
    python3 store-listing/readme/build.py

Each picture is an HTML page rendered by headless Chrome (the same approach as our other
hand-designed graphics: layout and type are easier to get right in CSS than in PIL). Fonts are the
locally installed Roboto, the app's own typeface, so the render needs no network.

Copy rules (house style for Nudge): plain words that say what the screen does, no metaphors, no
claims the app cannot back.
"""
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
SHOTS = REPO / "app" / "build" / "readme-shots"
ICON = REPO / "store-listing" / "app-icon-512.png"

# The app's own palette (ui/theme/Theme.kt): primary #1B6B5A, its dark-theme primary #8BD6C1,
# primaryContainer #A7F2DC. The deep greens are darker steps of the same hue for backgrounds.
INK = "#0B2621"
DEEP = "#0F3A32"
PRIMARY = "#1B6B5A"
MINT = "#8BD6C1"
MINT_PALE = "#E4F5EF"

BASE_CSS = """
* { margin: 0; padding: 0; box-sizing: border-box; }
html, body { width: 100%; height: 100%; }
body { font-family: Roboto, sans-serif; -webkit-font-smoothing: antialiased; overflow: hidden; }
.phone { position: absolute; background: #101413; border-radius: 64px; padding: 16px;
         box-shadow: 0 40px 80px rgba(0,0,0,.35), 0 0 0 2px rgba(255,255,255,.06) inset; }
.phone .screen { width: 100%; height: 100%; border-radius: 50px; overflow: hidden; position: relative; }
.phone .screen .bar { height: 64px; position: relative; }
.phone .screen .bar::after { content: ""; position: absolute; left: 50%; top: 22px; width: 22px; height: 22px;
         margin-left: -11px; border-radius: 50%; background: #101413; }
.phone .screen img { display: block; width: 100%; }
"""


def phone(shot: str, bg: str, left: int, top: int, width: int, extra_style: str = "") -> str:
    """A plain phone body around one rendered screen. The screen is 1080 x 2160 (Pixel 3), so the
    phone keeps that 1:2 ratio plus the status-bar strip the render does not include."""
    src = (SHOTS / f"{shot}.png").as_uri()
    inner = width - 32
    height = int(inner * 2160 / 1080) + int(64 * inner / 1048) + 32
    return (f'<div class="phone" style="left:{left}px;top:{top}px;width:{width}px;height:{height}px;{extra_style}">'
            f'<div class="screen" style="background:{bg}"><div class="bar" style="background:{bg}"></div>'
            f'<img src="{src}"></div></div>')


def render(html: str, out: Path, width: int, height: int) -> None:
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False) as f:
        f.write(f'<!doctype html><html><head><meta charset="utf-8"><style>{BASE_CSS}</style></head>'
                f'<body>{html}</body></html>')
        src = Path(f.name)
    try:
        # --virtual-time-budget lets the local images finish decoding before the screenshot.
        subprocess.run(["google-chrome", "--headless=new", "--disable-gpu", "--hide-scrollbars", "--no-sandbox",
                        "--force-device-scale-factor=1", f"--window-size={width},{height}",
                        "--allow-file-access-from-files", "--virtual-time-budget=4000",
                        f"--screenshot={out}", src.as_uri()],
                       check=True, capture_output=True, timeout=120)
    finally:
        src.unlink()
    # Chrome writes RGBA; the pictures have no transparency, and RGB + optimize roughly halves them.
    Image.open(out).convert("RGB").save(out, optimize=True)
    print("rendered", out.relative_to(REPO))


# ---------------------------------------------------------------------------------------------
# Framed screens, 1080 x 1920, shown four across in the README (so a headline has to survive being
# drawn about 200 px wide: big type, one short line, a second line that is optional to read).

SCREENS = [
    # (output name, rendered screen, light or dark scene, headline, second line)
    ("01-dashboard", "home", "dark", "Where your time goes", "Screen time, blocks and walk-aways"),
    ("02-delay", "delay", "dark", "Wait before it opens", "A countdown you can walk away from"),
    ("03-breathing", "breathing", "light", "Breathe first", "A breathing exercise before the app"),
    ("04-redirect", "hardBlock", "light", "Go somewhere better", "Up to four apps to go to instead"),
]


def framed(name: str, shot: str, scene: str, title: str, sub: str) -> None:
    # A light screen sits on the deep green, a dark screen on the pale mint: the phone always
    # stands out from its background, and the four alternate when they sit in a row.
    if scene == "dark":
        bg = f"radial-gradient(120% 80% at 50% 0%, #1E5A4D 0%, {DEEP} 55%, {INK} 100%)"
        fg, sub_fg = "#FFFFFF", "rgba(255,255,255,.72)"
    else:
        bg = f"radial-gradient(120% 80% at 50% 0%, #FFFFFF 0%, {MINT_PALE} 60%, #CDEDE2 100%)"
        fg, sub_fg = INK, "rgba(11,38,33,.66)"
    screen_bg = "#FBFDF9" if shot in ("home", "delay") else "#191C1B"
    html = (f'<div style="position:absolute;inset:0;background:{bg}"></div>'
            f'<div style="position:absolute;left:0;right:0;top:120px;text-align:center;padding:0 60px">'
            f'<div style="font-weight:700;font-size:96px;line-height:1.05;letter-spacing:-1.5px;color:{fg}">{title}</div>'
            f'<div style="margin-top:28px;font-size:46px;color:{sub_fg}">{sub}</div></div>'
            + phone(shot, screen_bg, left=160, top=470, width=760))
    render(html, HERE / f"{name}.png", 1080, 1920)


# ---------------------------------------------------------------------------------------------
# Privacy card, 1080 x 1080, under the README's Privacy section. No screen: the claim is about
# what the app does not have, so it is stated, not screenshotted.

def privacy() -> None:
    rows = [
        ("No internet permission", "Nothing can leave your phone. Check the manifest."),
        ("No account", "Nothing to sign up for."),
        ("No analytics or tracking", "No third-party code that reports on you."),
        ("Backups are a file you keep", "Export and import from Settings."),
    ]
    items = "".join(
        f'<div style="display:flex;gap:36px;align-items:flex-start;margin-top:46px">'
        f'<div style="flex:none;width:56px;height:56px;border-radius:50%;background:{MINT};margin-top:4px;'
        f'display:flex;align-items:center;justify-content:center">'
        f'<svg width="30" height="30" viewBox="0 0 24 24"><path d="M5 12.5l4.2 4.2L19 7" fill="none" '
        f'stroke="{INK}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/></svg></div>'
        f'<div><div style="font-size:50px;font-weight:700;color:#fff;letter-spacing:-.5px">{t}</div>'
        f'<div style="font-size:36px;color:rgba(255,255,255,.66);margin-top:10px">{s}</div></div></div>'
        for t, s in rows)
    html = (f'<div style="position:absolute;inset:0;background:radial-gradient(110% 90% at 0% 0%, #1E5A4D 0%, {DEEP} 50%, {INK} 100%)"></div>'
            f'<div style="position:absolute;left:96px;right:96px;top:100px">'
            f'<div style="font-size:40px;font-weight:500;color:{MINT};letter-spacing:6px">PRIVACY</div>'
            f'<div style="font-size:84px;font-weight:700;color:#fff;letter-spacing:-1.5px;margin-top:16px;line-height:1.05">'
            f'Everything stays<br>on your phone</div>{items}</div>')
    render(html, HERE / "05-privacy.png", 1080, 1080)


# ---------------------------------------------------------------------------------------------
# Banner, 1024 x 500: the Play feature-graphic size, so the same file can serve both.

def banner() -> None:
    icon = ICON.as_uri()
    chips = "".join(
        f'<span style="display:inline-block;padding:9px 18px;margin-right:10px;border-radius:999px;'
        f'border:1.5px solid rgba(139,214,193,.45);color:{MINT};font-size:17px;font-weight:500">{c}</span>'
        for c in ("Open source", "No internet", "Free"))
    html = (f'<div style="position:absolute;inset:0;background:'
            f'radial-gradient(60% 90% at 78% 40%, rgba(139,214,193,.28) 0%, rgba(139,214,193,0) 70%),'
            f'linear-gradient(135deg, {DEEP} 0%, {INK} 100%)"></div>'
            # Left: the mark, the name, the promise.
            f'<div style="position:absolute;left:72px;top:96px;width:470px">'
            f'<div style="display:flex;align-items:center;gap:22px">'
            f'<img src="{icon}" style="width:76px;height:76px;filter:drop-shadow(0 8px 16px rgba(0,0,0,.35))">'
            f'<div style="font-size:72px;font-weight:700;color:#fff;letter-spacing:-1.5px">Nudge</div></div>'
            f'<div style="margin-top:30px;font-size:38px;line-height:1.22;color:#fff;font-weight:500;letter-spacing:-.4px">'
            f'Break the scroll.<br><span style="color:{MINT}">Take back your time.</span></div>'
            f'<div style="margin-top:22px;font-size:20px;line-height:1.45;color:rgba(255,255,255,.7)">'
            f'An app blocker for Android that makes you<br>pause before the apps that eat your day.</div>'
            f'<div style="margin-top:28px">{chips}</div></div>'
            # Right: two phones, the dashboard behind and the countdown in front, cut by the bottom
            # edge so they read as a scene rather than two stickers.
            + phone("home", "#FBFDF9", left=596, top=70, width=232,
                    extra_style="transform:rotate(-6deg);opacity:.92;border-radius:34px;padding:8px")
            + phone("delay", "#FBFDF9", left=744, top=118, width=232,
                    extra_style="transform:rotate(5deg);border-radius:34px;padding:8px"))
    # The phone helper's radii are sized for the big frames; at banner size the inner screen
    # radius has to shrink with the body, which the style block below does.
    html = '<style>.phone .screen{border-radius:27px}.phone .screen .bar{height:20px}' \
           '.phone .screen .bar::after{top:7px;width:8px;height:8px;margin-left:-4px}</style>' + html
    render(html, REPO / "store-listing" / "feature-graphic.png", 1024, 500)


def main() -> None:
    missing = [s for _, s, *_ in SCREENS if not (SHOTS / f"{s}.png").exists()]
    if missing:
        sys.exit(f"missing renders {missing} in {SHOTS}: run "
                 "./gradlew :app:recordPaparazziDebug --tests '*ReadmeShots*' --max-workers=2 first")
    for args in SCREENS:
        framed(*args)
    privacy()
    banner()


if __name__ == "__main__":
    main()
