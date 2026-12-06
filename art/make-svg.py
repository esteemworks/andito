"""Andito's TV banner (1920 x 1080, shown at 320 x 180 dp) and symbol (1024 x 1024), drafts in three directions:

  arco      an arched doorway in the night, a warm evening landscape behind it: the way in
  corridoio a hallway of paper arches, light at its end: "andito" is the hallway of a house
  mensola   the app itself: the glass shelf with its tiles over a picture of paper hills

Night in the colors of Midnight, the app's first color world, warm light in Ember, the family's orange. The wordmark is
Bricolage Grotesque ExtraBold, like Laterna's. Run: python make-svg.py, then python render.py.

Chosen: corridoio (05.12.2026). make-svg.py writes it as andito-banner.svg and andito-mark.svg, the sources of the app's
banner, icon and the catalog's banner; the three directions stay in drafts/ for comparison.
"""
import os
import random

HERE = os.path.dirname(os.path.abspath(__file__))
FONT = "font-family=\"'Bricolage Grotesque', sans-serif\""

SKY = '''<linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#0a0e2c"/>
      <stop offset="0.6" stop-color="#151c52"/>
      <stop offset="1" stop-color="#26307c"/>
    </linearGradient>
    <linearGradient id="dusk" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#ff8f5e"/>
      <stop offset="0.5" stop-color="#ffbd85"/>
      <stop offset="1" stop-color="#ffe4bd"/>
    </linearGradient>
    <radialGradient id="glow" cx="0.5" cy="0.5" r="0.5">
      <stop offset="0" stop-color="#ffa060" stop-opacity="0.42"/>
      <stop offset="0.45" stop-color="#ff8a50" stop-opacity="0.16"/>
      <stop offset="1" stop-color="#ff8a50" stop-opacity="0"/>
    </radialGradient>
    <radialGradient id="sunGlow" cx="0.5" cy="0.5" r="0.5">
      <stop offset="0" stop-color="#fff4dc" stop-opacity="0.9"/>
      <stop offset="0.35" stop-color="#ffe0b0" stop-opacity="0.45"/>
      <stop offset="1" stop-color="#ffd09a" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="spill" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#ffb677" stop-opacity="0.55"/>
      <stop offset="1" stop-color="#ffb677" stop-opacity="0"/>
    </linearGradient>
    <radialGradient id="endLight" cx="0.5" cy="0.62" r="0.62">
      <stop offset="0" stop-color="#fff6e2"/>
      <stop offset="0.38" stop-color="#ffc98f"/>
      <stop offset="0.75" stop-color="#ff9a5f"/>
      <stop offset="1" stop-color="#e8714a"/>
    </radialGradient>
    <linearGradient id="glassFill" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#ffffff" stop-opacity="0.24"/>
      <stop offset="1" stop-color="#ffffff" stop-opacity="0.10"/>
    </linearGradient>
    <linearGradient id="tileWarm" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#ffc48a"/>
      <stop offset="1" stop-color="#e8653a"/>
    </linearGradient>
    <linearGradient id="tileBlue" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#8fa4ff"/>
      <stop offset="1" stop-color="#3f53c9"/>
    </linearGradient>
    <linearGradient id="tileTeal" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#8fe3ee"/>
      <stop offset="1" stop-color="#178ca0"/>
    </linearGradient>
    <linearGradient id="nightHill" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#4c63d9"/>
      <stop offset="1" stop-color="#2c3a9c"/>
    </linearGradient>
    <filter id="paper" x="-10%" y="-20%" width="120%" height="140%">
      <feDropShadow dx="0" dy="-6" stdDeviation="9" flood-color="#000010" flood-opacity="0.45"/>
    </filter>
    <filter id="lift" x="-20%" y="-20%" width="140%" height="160%">
      <feDropShadow dx="0" dy="10" stdDeviation="14" flood-color="#000010" flood-opacity="0.5"/>
    </filter>
    <filter id="grain" x="0" y="0" width="100%" height="100%">
      <feTurbulence type="fractalNoise" baseFrequency="0.9" numOctaves="2" seed="7" result="n"/>
      <feColorMatrix in="n" type="matrix" values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 0.05 0"/>
    </filter>'''


def stars(w, h, n, seed, keep_out=None):
    rnd = random.Random(seed)
    out = []
    while len(out) < n:
        x, y = rnd.uniform(20, w - 20), rnd.uniform(20, h)
        if keep_out and keep_out[0] < x < keep_out[2] and keep_out[1] < y < keep_out[3]:
            continue
        out.append(f'<circle cx="{x:.0f}" cy="{y:.0f}" r="{rnd.uniform(1.6, 3.4):.1f}" fill="#dfe4ff" opacity="{rnd.uniform(0.3, 0.8):.2f}"/>')
    return '\n    '.join(out)


def arch(cx, base, w, top):
    """An arch standing on [base], [w] wide, its crown at [top]: straight sides and a half circle."""
    r = w / 2
    return f'M{cx - r:.1f} {base:.1f} V{top + r:.1f} A{r:.1f} {r:.1f} 0 0 1 {cx + r:.1f} {top + r:.1f} V{base:.1f} Z'


def warm_hills(cx, w, base, horizon):
    """The evening behind the door: three paper hills in warm tones, nearest darkest."""
    l, r = cx - w, cx + w
    return f'''<path d="M{l} {horizon + 30} C{cx - w * 0.5} {horizon - 20} {cx - w * 0.1} {horizon + 10} {cx + w * 0.2} {horizon - 5} S{r - w * 0.2} {horizon + 25} {r} {horizon} V{base} H{l} Z" fill="#f2946a"/>
      <path d="M{l} {horizon + 70} C{cx - w * 0.6} {horizon + 40} {cx - w * 0.2} {horizon + 80} {cx + w * 0.1} {horizon + 55} S{r - w * 0.3} {horizon + 50} {r} {horizon + 75} V{base} H{l} Z" fill="#dc6c45" filter="url(#paper)"/>
      <path d="M{l} {horizon + 130} C{cx - w * 0.4} {horizon + 100} {cx} {horizon + 140} {cx + w * 0.4} {horizon + 110} S{r} {horizon + 120} {r} {horizon + 125} V{base} H{l} Z" fill="#b24c33" filter="url(#paper)"/>'''


def night_ground(w, h, y0):
    """Three hills of night paper across the foot."""
    a = f'M0 {y0 + 10} C{w * 0.2} {y0 - 40} {w * 0.45} {y0 - 30} {w * 0.6} {y0 - 5} S{w * 0.9} {y0 - 35} {w} {y0 - 15}'
    b = f'M0 {y0 + 70} C{w * 0.15} {y0 + 45} {w * 0.35} {y0 + 40} {w * 0.5} {y0 + 50} S{w * 0.8} {y0 + 85} {w} {y0 + 60}'
    c = f'M0 {y0 + 140} C{w * 0.25} {y0 + 115} {w * 0.5} {y0 + 130} {w * 0.7} {y0 + 120} S{w * 0.9} {y0 + 135} {w} {y0 + 125}'
    rim = 'fill="none" stroke="#8c9cff" stroke-width="3"'
    return f'''<g><path d="{a} V{h} H0 Z" fill="#28348a" filter="url(#paper)"/><path d="{a}" {rim} stroke-opacity="0.35"/></g>
    <path d="{b} V{h} H0 Z" fill="#1b2468" filter="url(#paper)"/><path d="{b}" {rim} stroke-opacity="0.22"/>
    <path d="{c} V{h} H0 Z" fill="#10164a" filter="url(#paper)"/><path d="{c}" {rim} stroke-opacity="0.14"/>'''


def door(cx, base, w, top, frame):
    """The arched doorway: a dark frame, the warm evening inside, its light around it and on the ground."""
    inner_w = w - 2 * frame
    clip = f'door{int(cx)}{int(base)}'
    horizon = top + inner_w / 2 + (base - top - inner_w / 2) * 0.55
    sun_y = horizon - 10
    return f'''<ellipse cx="{cx}" cy="{(top + base) / 2}" rx="{w * 1.25}" ry="{(base - top) * 0.8}" fill="url(#glow)"/>
    <path d="{arch(cx, base, w, top)}" fill="#121845" filter="url(#lift)"/>
    <path d="{arch(cx, base, w, top)}" fill="none" stroke="#6f80e8" stroke-opacity="0.35" stroke-width="3"/>
    <clipPath id="{clip}"><path d="{arch(cx, base, inner_w, top + frame)}"/></clipPath>
    <g clip-path="url(#{clip})">
      <rect x="{cx - w}" y="{top}" width="{2 * w}" height="{base - top}" fill="url(#dusk)"/>
      <circle cx="{cx}" cy="{sun_y}" r="{inner_w * 0.62}" fill="url(#sunGlow)"/>
      <circle cx="{cx}" cy="{sun_y}" r="{inner_w * 0.2}" fill="#fff3dc"/>
      {warm_hills(cx, inner_w, base, horizon)}
      <path d="{arch(cx, base, inner_w, top + frame)}" fill="none" stroke="#0a0e30" stroke-opacity="0.35" stroke-width="{frame * 0.5:.0f}" filter="url(#lift)"/>
    </g>
    <path d="{arch(cx, base, inner_w, top + frame)}" fill="none" stroke="#ffcf9e" stroke-opacity="0.55" stroke-width="3"/>'''


def spill(cx, base, inner_w, h):
    return f'<path d="M{cx - inner_w / 2} {base} L{cx + inner_w / 2} {base} L{cx + inner_w * 1.15} {h} L{cx - inner_w * 1.15} {h} Z" fill="url(#spill)"/>'


def corridor(cx, base, w, h, steps=3):
    """Paper arches standing one inside the other on one ground, each a layer lighter, the evening in the middle."""
    shades = ['#141b52', '#212c78', '#3243a6']
    parts = []
    inner = None
    for i in range(steps + 1):
        k = 0.74 ** i
        aw, ah = w * k, h * (0.86 ** i)
        top = base - ah
        if i == steps:
            inner = (aw, top)
            break
        flt = '' if i == 0 else ' filter="url(#lift)"'
        parts.append(f'<path d="{arch(cx, base, aw, top)}" fill="{shades[i]}"{flt}/>')
        parts.append(f'<path d="{arch(cx, base, aw, top)}" fill="none" stroke="#ffc690" stroke-opacity="{0.14 + 0.1 * i:.2f}" stroke-width="3"/>')
    aw, top = inner
    clip = f'end{int(cx)}{int(base)}'
    horizon = top + aw / 2 + (base - top - aw / 2) * 0.5
    parts.append(f'<clipPath id="{clip}"><path d="{arch(cx, base, aw, top)}"/></clipPath>')
    parts.append(f'''<g clip-path="url(#{clip})" filter="url(#lift)">
      <rect x="{cx - aw}" y="{top}" width="{2 * aw}" height="{base - top}" fill="url(#dusk)"/>
      <circle cx="{cx}" cy="{horizon - 8}" r="{aw * 0.7}" fill="url(#sunGlow)"/>
      <circle cx="{cx}" cy="{horizon - 8}" r="{aw * 0.22}" fill="#fff3dc"/>
      {warm_hills(cx, aw, base, horizon)}
    </g>''')
    return '\n    '.join(parts)


def shelf(x, y, w, h, tile):
    """The glass shelf with three tiles, the first in focus: a white ring outside it."""
    gap = (w - 3 * tile) / 4
    ty = y + (h - tile) / 2
    r = tile * 0.2
    t = []
    for i, fill in enumerate(['url(#tileWarm)', 'url(#tileBlue)', 'url(#tileTeal)']):
        tx = x + gap + i * (tile + gap)
        t.append(f'<rect x="{tx:.1f}" y="{ty:.1f}" width="{tile}" height="{tile}" rx="{r:.1f}" fill="{fill}"/>')
        # A small picture on every tile, as apps show: a sun over a hill, a moon, a wave.
        cxm, cym = tx + tile / 2, ty + tile / 2
        if i == 0:
            t.append(f'<circle cx="{cxm:.1f}" cy="{cym - tile * 0.06:.1f}" r="{tile * 0.14:.1f}" fill="#fff3dc"/><path d="M{tx:.1f} {ty + tile * 0.72:.1f} Q{cxm:.1f} {ty + tile * 0.5:.1f} {tx + tile:.1f} {ty + tile * 0.7:.1f} V{ty + tile - r:.1f} Q{tx + tile:.1f} {ty + tile:.1f} {tx + tile - r:.1f} {ty + tile:.1f} H{tx + r:.1f} Q{tx:.1f} {ty + tile:.1f} {tx:.1f} {ty + tile - r:.1f} Z" fill="#b24c33"/>')
        elif i == 1:
            t.append(f'<circle cx="{cxm:.1f}" cy="{cym:.1f}" r="{tile * 0.2:.1f}" fill="#e8ecff"/><circle cx="{cxm + tile * 0.09:.1f}" cy="{cym - tile * 0.06:.1f}" r="{tile * 0.17:.1f}" fill="#5568d8"/>')
        else:
            t.append(f'<path d="M{tx + tile * 0.18:.1f} {cym:.1f} q{tile * 0.16:.1f} -{tile * 0.14:.1f} {tile * 0.32:.1f} 0 t{tile * 0.32:.1f} 0" fill="none" stroke="#eafcff" stroke-width="{tile * 0.07:.1f}" stroke-linecap="round"/>')
        if i == 0:
            ring = tile * 0.06
            t.append(f'<rect x="{tx - ring * 1.6:.1f}" y="{ty - ring * 1.6:.1f}" width="{tile + ring * 3.2:.1f}" height="{tile + ring * 3.2:.1f}" rx="{r + ring * 1.6:.1f}" fill="none" stroke="#ffffff" stroke-width="{ring:.1f}"/>')
    return f'''<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{h * 0.2:.1f}" fill="url(#glassFill)" stroke="#ffffff" stroke-opacity="0.38" stroke-width="{max(2, h * 0.012):.1f}" filter="url(#lift)"/>
    {''.join(t)}'''


def dunes(w, h, y0):
    """The app's paper hills in Midnight, as the picture behind the shelf."""
    mx = w * (0.16 if w > h else 0.78)
    return f'''<circle cx="{mx}" cy="{y0 - h * 0.36}" r="{h * 0.05}" fill="#fff0d6"/>
    <circle cx="{mx}" cy="{y0 - h * 0.36}" r="{h * 0.16}" fill="url(#sunGlow)" opacity="0.6"/>
    <path d="M0 {y0} C{w * 0.25} {y0 - h * 0.1} {w * 0.5} {y0 - h * 0.02} {w * 0.7} {y0 - h * 0.08} S{w} {y0 - h * 0.02} {w} {y0} V{h} H0 Z" fill="url(#nightHill)" filter="url(#paper)"/>
    <path d="M0 {y0 + h * 0.1} C{w * 0.3} {y0 + h * 0.02} {w * 0.55} {y0 + h * 0.12} {w * 0.8} {y0 + h * 0.05} S{w} {y0 + h * 0.08} {w} {y0 + h * 0.1} V{h} H0 Z" fill="#2d3ca6" filter="url(#paper)"/>
    <path d="M0 {y0 + h * 0.2} C{w * 0.2} {y0 + h * 0.15} {w * 0.45} {y0 + h * 0.24} {w * 0.7} {y0 + h * 0.18} S{w} {y0 + h * 0.2} {w} {y0 + h * 0.22} V{h} H0 Z" fill="#1c2675" filter="url(#paper)"/>'''


def word(x, y, size):
    return f'<text x="{x}" y="{y}" {FONT} font-weight="800" font-size="{size}" letter-spacing="{-size * 0.015:.1f}" fill="#f5f3ff">Andito</text>'


def svg(w, h, body, rounded=False):
    clip = f'<clipPath id="frame"><rect width="{w}" height="{h}" rx="{w * 0.22:.0f}"/></clipPath>' if rounded else ''
    open_g = '<g clip-path="url(#frame)">' if rounded else '<g>'
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}">
  <defs>
    {SKY}
    {clip}
  </defs>
  {open_g}
    <rect width="{w}" height="{h}" fill="url(#sky)"/>
    {body}
    <rect width="{w}" height="{h}" filter="url(#grain)"/>
  </g>
</svg>'''


def banner(kind):
    W, H = 1920, 1080
    s = stars(W, 620, 26, 3, keep_out=(780, 380, 1720, 700))
    if kind == 'arco':
        far, near = night_ground(W, H, 900).split(chr(10), 1)
        body = f'''{s}
    {far}
    {door(470, 950, 360, 250, 34)}
    {near}
    {spill(470, 950, 292, H)}
    {word(800, 650, 250)}'''
    elif kind == 'corridoio':
        far, near = night_ground(W, H, 905).split(chr(10), 1)
        body = f'''{s}
    {far}
    <ellipse cx="470" cy="600" rx="600" ry="480" fill="url(#glow)"/>
    {corridor(470, 965, 540, 790)}
    {near}
    {spill(470, 965, 220, H)}
    {word(860, 650, 250)}'''
    else:
        body = f'''{s}
    {dunes(W, H, 700)}
    {shelf(150, 640, 620, 260, 150)}
    {word(860, 560, 250)}'''
    return svg(W, H, body)


def mark(kind):
    S = 1024
    s = stars(S, 420, 9, 11)
    ground = f'''<path d="M0 862 C250 838 700 832 1024 856 V1024 H0 Z" fill="#1b2468" filter="url(#paper)"/>
    <path d="M0 862 C250 838 700 832 1024 856" fill="none" stroke="#8c9cff" stroke-opacity="0.3" stroke-width="4"/>'''
    if kind == 'arco':
        body = f'''{s}
    {door(512, 900, 430, 150, 44)}
    {ground}
    {spill(512, 846, 342, S)}'''
    elif kind == 'corridoio':
        body = f'''{s}
    <ellipse cx="512" cy="540" rx="560" ry="500" fill="url(#glow)"/>
    {corridor(512, 900, 700, 790)}
    {ground}
    {spill(512, 846, 280, S)}'''
    else:
        body = f'''{s}
    {dunes(S, S, 520)}
    {shelf(110, 600, 804, 300, 210)}'''
    return svg(S, S, body, rounded=True)


def mark_full():
    """The icon without its rounded corners, for an adaptive icon: the scene runs to every edge, and the arches
    stand in the middle 68 percent, inside the circle Google TV cuts out (66 of 108). The classic icon with
    rounded corners left white corners on Google TV, which lays it on a white circle (06.12.2026)."""
    S, k = 1024, 0.68
    base = 512 + (900 - 512) * k
    ground = base - 38 * k
    body = f'''{stars(S, 330, 9, 11)}
    <ellipse cx="512" cy="512" rx="{560 * k * 1.2:.0f}" ry="{500 * k * 1.2:.0f}" fill="url(#glow)"/>
    {corridor(512, base, 700 * k, 790 * k)}
    <path d="M0 {ground:.0f} C250 {ground - 22:.0f} 700 {ground - 28:.0f} 1024 {ground - 4:.0f} V1024 H0 Z" fill="#1b2468" filter="url(#paper)"/>
    <path d="M0 {ground:.0f} C250 {ground - 22:.0f} 700 {ground - 28:.0f} 1024 {ground - 4:.0f}" fill="none" stroke="#8c9cff" stroke-opacity="0.3" stroke-width="4"/>
    {spill(512, ground - 16 * k, 280 * k, S)}'''
    return svg(S, S, body)


def mark_mono():
    """One colour on nothing, for the system's themed icons: the outer arch with the opening of the innermost."""
    S, k = 1024, 0.68
    base = 512 + (900 - 512) * k
    w, h = 700 * k, 790 * k
    outer = arch(512, base, w, base - h)
    iw, ih = w * 0.74 ** 3, h * 0.86 ** 3
    inner = arch(512, base, iw, base - ih)
    return f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {S} {S}" width="{S}" height="{S}">
  <path d="{outer} {inner}" fill="#ffffff" fill-rule="evenodd"/>
</svg>'''


CHOSEN = 'corridoio'

if __name__ == '__main__':
    for name, text in (('andito-banner.svg', banner(CHOSEN)), ('andito-mark.svg', mark(CHOSEN)),
                       ('andito-icon-full.svg', mark_full()), ('andito-icon-mono.svg', mark_mono())):
        with open(os.path.join(HERE, name), 'w', encoding='utf-8') as f:
            f.write(text)
    os.makedirs(os.path.join(HERE, 'drafts'), exist_ok=True)
    for kind in ('arco', 'corridoio', 'mensola'):
        for name, text in ((f'banner-{kind}.svg', banner(kind)), (f'mark-{kind}.svg', mark(kind))):
            with open(os.path.join(HERE, 'drafts', name), 'w', encoding='utf-8') as f:
                f.write(text)
    print('written')
