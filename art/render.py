"""Renders Andito's banner and icon from the SVG sources with headless Chrome, every size drawn from the vector.

Run: python render.py  (from this folder, after make-svg.py). Writes:

  andito-icon-2048.png, andito-banner-1920.png   large copies, for the README and the family's pages
  banner-320x180.png                             the banner in the family's catalog (esteemworks-app.json)
  ../app/src/main/res/mipmap-nodpi/app_banner.png  the TV's banner for the app, 640 x 360 for 320 x 180 dp
  ../app/src/main/res/mipmap-nodpi/app_icon.png    the app's classic icon, 320 x 320
  ../app/src/main/res/mipmap-nodpi/app_icon_background.png, app_icon_monochrome.png  the adaptive icon's layers
  andito-icon-full-2048.png                      the adaptive icon's scene, large
  drafts/*.png, drafts/small.png                 the three directions, large and at their real size on a TV

python render.py drafts  renders only the drafts.
"""
import base64, os, pathlib, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
DRAFTS = os.path.join(HERE, 'drafts')
RES = os.path.normpath(os.path.join(HERE, '..', 'app', 'src', 'main', 'res'))
FONT = os.path.normpath(os.path.join(HERE, '..', 'app', 'src', 'main', 'assets', 'fonts', 'BricolageGrotesque.ttf'))
CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe'
KINDS = ('arco', 'corridoio', 'mensola')

font64 = base64.b64encode(open(FONT, 'rb').read()).decode()


def page(body, bg='transparent'):
    return f'''<!doctype html><html><head><meta charset="utf-8"><style>
@font-face {{ font-family: "Bricolage Grotesque"; src: url(data:font/ttf;base64,{font64}); font-weight: 200 800; }}
html, body {{ margin: 0; background: {bg}; }}
img, svg {{ display: block; }}
</style></head><body>{body}</body></html>'''


def shot(html, w, h, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with tempfile.NamedTemporaryFile('w', suffix='.html', delete=False, encoding='utf-8') as f:
        f.write(html)
        path = f.name
    try:
        subprocess.run([CHROME, '--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=1',
                        f'--window-size={w},{h}', '--default-background-color=00000000', '--virtual-time-budget=2000',
                        f'--screenshot={out}', pathlib.Path(path).as_uri()], check=True, capture_output=True, timeout=60)
    finally:
        os.remove(path)
    print(out)


def read(path):
    return open(path, encoding='utf-8').read()


def sized(text, w, h, pad=0):
    """The SVG at w x h, inset by pad px on every side."""
    style = f'width:{w - 2 * pad}px;height:{h - 2 * pad}px;margin:{pad}px'
    return text.replace('<svg ', f'<svg style="{style}" ', 1)


def drafts():
    for k in KINDS:
        shot(page(read(os.path.join(DRAFTS, f'banner-{k}.svg'))), 1920, 1080, os.path.join(DRAFTS, f'banner-{k}.png'))
        shot(page(read(os.path.join(DRAFTS, f'mark-{k}.svg'))), 1024, 1024, os.path.join(DRAFTS, f'mark-{k}.png'))
    # A TV's row of apps: every banner at 320 x 180 dp, drawn at 1 px per dp as the TV's 1080p layer does.
    rows = []
    for k in KINDS:
        b, m = read(os.path.join(DRAFTS, f'banner-{k}.svg')), read(os.path.join(DRAFTS, f'mark-{k}.svg'))
        rows.append(f'''<div style="display:flex;align-items:center;gap:40px;margin:30px 40px">
          <div style="border-radius:12px;overflow:hidden">{sized(b, 320, 180)}</div>
          {sized(m, 96, 96)}{sized(m, 48, 48)}
          <span style="font:600 26px 'Bricolage Grotesque';color:#c8c8d8">{k}</span></div>''')
    shot(page(''.join(rows), '#1b1d26'), 760, 3 * 240 + 30, os.path.join(DRAFTS, 'small.png'))


def final():
    banner = read(os.path.join(HERE, 'andito-banner.svg'))
    mark = read(os.path.join(HERE, 'andito-mark.svg'))
    shot(page(sized(mark, 2048, 2048)), 2048, 2048, os.path.join(HERE, 'andito-icon-2048.png'))
    shot(page(sized(banner, 1920, 1080)), 1920, 1080, os.path.join(HERE, 'andito-banner-1920.png'))
    shot(page(sized(banner, 320, 180)), 320, 180, os.path.join(HERE, 'banner-320x180.png'))
    shot(page(sized(banner, 640, 360)), 640, 360, os.path.join(RES, 'mipmap-nodpi', 'app_banner.png'))
    # The icon with a small margin, as Laterna's has: lists of apps put icons edge to edge. Only for systems
    # before adaptive icons and for the README; Android 8 and later take the adaptive icon below.
    shot(page(sized(mark, 320, 320, pad=6)), 320, 320, os.path.join(RES, 'mipmap-nodpi', 'app_icon.png'))
    # The adaptive icon (mipmap-anydpi/app_icon.xml): the scene to every edge as its background, and one
    # colour for themed icons, each 432 px for 108 dp at four times the density.
    full = read(os.path.join(HERE, 'andito-icon-full.svg'))
    mono = read(os.path.join(HERE, 'andito-icon-mono.svg'))
    shot(page(sized(full, 432, 432)), 432, 432, os.path.join(RES, 'mipmap-nodpi', 'app_icon_background.png'))
    shot(page(sized(mono, 432, 432)), 432, 432, os.path.join(RES, 'mipmap-nodpi', 'app_icon_monochrome.png'))
    shot(page(sized(full, 2048, 2048)), 2048, 2048, os.path.join(HERE, 'andito-icon-full-2048.png'))
    # How Google TV shows it: a white circle, the middle 66 of 108 cut out round.
    shot(page(f'''<div style="display:flex;gap:40px;padding:40px;background:#2a2d3a">
      <div style="width:200px;height:200px;border-radius:50%;background:#fff;overflow:hidden;position:relative">
        <div style="position:absolute;left:-50px;top:-50px">{sized(full, 300, 300)}</div></div>
      <div style="width:200px;height:200px;border-radius:50%;background:#fff;overflow:hidden">{sized(mark, 200, 200)}</div>
      <div style="width:200px;height:200px;border-radius:24%;overflow:hidden;position:relative">
        <div style="position:absolute;left:-50px;top:-50px">{sized(full, 300, 300)}</div></div></div>''', '#2a2d3a'),
         760, 280, os.path.join(DRAFTS, 'adaptive-preview.png'))


if __name__ == '__main__':
    if sys.argv[1:] != ['drafts']:
        final()
    drafts()
