"""AimDriveLog road layers: 4 directions x 3 styles, one ground-plane camera.

Canvas 2400x1600, horizon y=1040, preserveAspectRatio xMidYMax slice.
Camera: f=4000px, height 1.5m, centre x=1200. Vehicle contact point (1200,1500)
sits in the near lane. Only the road and its fittings are drawn (road, curbs,
sidewalks); everything else is transparent. The near-side
sidewalk runs to the bottom edge so the sky never shows below the road
(except 'front', where both sidewalks are 2.5m wide).

Directions (named by where the vehicle faces):
  side   : road runs left-right (vehicle seen side-on)
  left   : vehicle faces front-left, road recedes to the far right (RAV4.png)
  right  : mirror of left
  front  : road runs straight away from the viewer (vehicle seen front/back)
Usage: python3 make_roads.py <outdir>
"""
import math, os, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H, HZ, CX = 2400, 1600, 1040, 1200
F, CAMH = 4000.0, 1.5
Z0 = F * CAMH / (1500 - HZ)          # depth of the vehicle contact point
LANE, CURB, WALK = 3.2, 0.3, 2.5     # metres
HALF = LANE                          # two lanes -> half width = one lane
TH = math.atan(4600 / F)             # left diagonal: vanishing point x=5800
LAMP_H, LAMP_ARM = 5.0, 1.3
DRAW_LAMP = False  # street light removed at the owner's request (kept for reference)
OUT = sys.argv[1]


def frame(name):
    th = {"side": math.pi / 2, "left": TH, "right": -TH, "front": 0.0}[name]
    d = np.array([math.sin(th), math.cos(th)])
    n = np.array([-math.cos(th), math.sin(th)])
    if n[1] < 0 or (abs(n[1]) < 1e-9 and n[0] < 0):
        n = -n
    if name == "front":
        n = np.array([1.0, 0.0])
    c = np.array([0.0, Z0]) + n * (LANE / 2)   # road centre: vehicle in the near / left lane
    return d, n, c


def proj(X, Z, Y=0.0):
    return CX + F * X / Z, HZ + F * (CAMH - Y) / Z


def lamp_pos(name, d, n, c):
    """World base of the lamp: far sidewalk, along-position chosen for a screen x."""
    side_off = HALF + CURB + 0.6
    target = {"side": 2020, "left": 1980, "right": 420, "front": None}[name]
    if name == "front":
        p = c + n * side_off + d * 22.0
        return p
    best, bs = 1e9, 0
    for s in np.linspace(-60, 200, 5201):
        p = c + n * side_off + d * s
        if p[1] < 2: continue
        x, _ = proj(p[0], p[1])
        if abs(x - target) < best:
            best, bs = abs(x - target), s
    return c + n * side_off + d * bs


# ---------------------------------------------------------------- world maps
def world_maps(name, ss):
    d, n, c = frame(name)
    ys, xs = np.mgrid[0:H * ss, 0:W * ss].astype(np.float64)
    x, y = (xs + .5) / ss, (ys + .5) / ss
    below = y > HZ + 0.5
    Z = np.where(below, F * CAMH / np.maximum(y - HZ, 1e-3), 1e9)
    X = (x - CX) * Z / F
    rx, rz = X - c[0], Z - c[1]
    a = rx * d[0] + rz * d[1]
    cc = rx * n[0] + rz * n[1]
    foot = Z / F  # metres per pixel
    return below, a, cc, Z, foot, (d, n, c)


NEAR_WALK = 400.0  # near-side sidewalk runs to the bottom edge so no sky shows below the road


def regions(cc, name="left"):
    ac = np.abs(cc)
    e = HALF + CURB
    near_w = WALK if name == "front" else NEAR_WALK
    walk = ((cc > e) & (cc <= e + WALK)) | ((cc < -e) & (cc >= -e - near_w))
    return dict(road=ac <= HALF, curb=(ac > HALF) & (ac <= e), walk=walk, grass=np.zeros_like(walk))


def paint_mask(a, cc, foot):
    w = 0.15
    edge = (np.abs(np.abs(cc) - (HALF - 0.25)) < w / 2 + foot * .3)
    centre = (np.abs(cc) < w / 2 + foot * .3) & ((a % 10.0) < 5.0)
    return edge | centre


# ---------------------------------------------------------------- real
rng = np.random.default_rng(11)


def tile_noise(h, w, cell, octaves=3):
    """Seamless (wrapping) value noise."""
    out = np.zeros((h, w), np.float32); amp = 1; tot = 0
    for o in range(octaves):
        cs = max(1, cell >> o)
        gh, gw = max(1, h // cs), max(1, w // cs)
        g = rng.random((gh, gw)).astype(np.float32)
        big = np.tile(g, (3, 3))
        im = Image.fromarray((big * 255).astype(np.uint8)).resize((3 * w, 3 * h), Image.BICUBIC)
        out += amp * (np.asarray(im, np.float32)[h:2 * h, w:2 * w] / 255 - .5); tot += amp; amp *= .5
    return out / tot


def sample(tex, u, v, ppm):
    h, w = tex.shape
    return tex[(np.floor(v * ppm).astype(np.int64)) % h, (np.floor(u * ppm).astype(np.int64)) % w]


NT_LO = tile_noise(512, 2048, 128, 3)   # 8 px/m : stains, tracks variation
NT_MID = tile_noise(1024, 1024, 32, 3)  # 50 px/m : paint wear, grass clumps


ASPHALT_TEX = os.environ.get("ASPHALT_TEX")  # photo texture (CC0), tile = 2m x 2m
TEX_M = 3.0


def load_mips(path):
    im = Image.open(path).convert("RGB")
    mips = []
    while True:
        mips.append(np.asarray(im, np.float32) / 255)
        if min(im.size) <= 16: break
        im = im.resize((im.width // 2, im.height // 2), Image.BOX)
    return mips


def sample_photo(mips, a, cc, mpp):
    """Trilinear-ish: pick mip by metres-per-pixel footprint, nearest within level."""
    h0 = mips[0].shape[0]
    ppm0 = h0 / TEX_M
    lvl = np.clip(np.log2(np.maximum(mpp * ppm0, 1e-6)), 0, len(mips) - 1)
    out = np.zeros(a.shape + (3,), np.float32)
    lo_l = np.floor(lvl).astype(int); fr = (lvl - lo_l)[..., None]
    for L in range(len(mips)):
        m = (lo_l == L) | (lo_l + 1 == L)
        if not m.any(): continue
        t = mips[L]; hh, ww = t.shape[:2]; ppm = hh / TEX_M
        v = t[(np.floor(cc[m] * ppm).astype(np.int64)) % hh, (np.floor(a[m] * ppm).astype(np.int64)) % ww]
        wgt = np.where(lo_l[m] == L, 1 - fr[m][:, 0], fr[m][:, 0])[:, None]
        out[m] += v * wgt
    return out


def render_real(name, ss=2):
    below, a, cc, Z, foot, (d, n, c) = world_maps(name, ss)
    R = regions(cc, name)
    img = np.zeros(a.shape + (4,), np.float32)
    lo = sample(NT_LO, a, cc, 8); mid = sample(NT_MID, a, cc, 50)
    gain = np.clip(0.004 / np.maximum(foot / ss, 1e-6), 0, 1).astype(np.float32)  # fade fine detail with distance
    grain = rng.normal(0, 1, a.shape).astype(np.float32)
    spk = (rng.random(a.shape) > .97) * rng.uniform(-1, 1.6, a.shape).astype(np.float32)
    # asphalt
    v = np.abs(cc) / HALF
    base = .31 + .06 * lo
    for t in (.28, .72):
        base -= .035 * np.exp(-((np.abs(cc) % LANE / LANE - t) / .09) ** 2)
    if ASPHALT_TEX:
        mips = load_mips(ASPHALT_TEX)
        photo = sample_photo(mips, a, cc, foot / ss)
        mean = mips[-1].reshape(-1, 3).mean(0)
        # normalise photo brightness to ~0.33, keep its detail; large-scale variation breaks tiling
        asphalt = photo / mean.mean() * .33 * (1 + .9 * (base[..., None] - .31))
    else:
        base = base * (1 + (.10 * grain + .18 * spk) * gain)
        asphalt = np.stack([base, base * 1.01, base * 1.045], -1)
    pm = paint_mask(a, cc, foot / ss) & ((mid + .1 * grain * gain) > -.28)
    pv = (.86 + .06 * grain * gain)
    if ASPHALT_TEX:
        pn = (asphalt.mean(-1) / .33)
        pv = .84 * (.72 + .28 * np.clip(pn, .4, 1.6))
    asphalt[pm] = np.stack([pv, pv, pv * .98], -1)[pm]
    # gutter shadow
    sh = 1 - .30 * np.exp(-np.clip((HALF - np.abs(cc)) / .25, 0, None))
    asphalt *= sh[..., None]
    # curb: concrete, joints every 1m
    cb = .70 + .05 * lo + .04 * grain * gain
    cb = np.where((np.abs(a) % 1.0) < .02 + foot / ss, cb * .72, cb)
    curb = np.stack([cb, cb, cb * 1.02], -1)
    # sidewalk: interlocking pavers 0.3m with joints
    pv2 = .62 + .06 * sample(NT_MID, a * .7 + 31, cc * .7, 50) + .05 * grain * gain
    jx = (np.abs(a) % .30) < .012 + foot / ss * .6
    jy = (np.abs(cc) % .30) < .012 + foot / ss * .6
    pv2 = np.where(jx | jy, pv2 * .78, pv2)
    walk = np.stack([pv2 * 1.02, pv2 * .98, pv2 * .93], -1)
    # grass
    g = .5 + .5 * mid + .12 * grain * gain + .10 * lo
    grass = np.stack([.20 + .10 * g, .36 + .16 * g, .14 + .06 * g], -1)
    for key, col in (("road", asphalt), ("curb", curb), ("walk", walk), ("grass", grass)):
        m = R[key] & below
        img[m, :3] = col[m]; img[m, 3] = 1
    # haze toward the horizon, slight darkening at the bottom
    hz = np.clip(np.log(np.maximum(Z, 1)) / math.log(600), 0, 1)[..., None] ** 2.2
    img[..., :3] = img[..., :3] * (1 - .55 * hz) + np.array([.62, .66, .70]) * .55 * hz
    yy = (np.arange(H * ss) / ss)[:, None, None]
    img[..., :3] *= 1 - .10 * np.clip((yy - HZ) / (H - HZ), 0, 1)
    im = Image.fromarray((img.clip(0, 1) * 255).astype(np.uint8), "RGBA")
    if DRAW_LAMP:
        lamp_real(im, name, d, n, c, ss)
    return im.resize((W, H), Image.LANCZOS)


def lamp_geom(name, d, n, c):
    p = lamp_pos(name, d, n, c)
    bx, by = proj(p[0], p[1], 0)
    tx, ty = proj(p[0], p[1], LAMP_H)
    q = p - n * LAMP_ARM            # arm reaches over the road
    ax, ay = proj(q[0], q[1], LAMP_H)
    s = F / p[1]                     # px per metre at the pole
    return bx, by, tx, ty, ax, ay, s


def lamp_real(im, name, d, n, c, ss):
    bx, by, tx, ty, ax, ay, s = [float(v) * ss for v in lamp_geom(name, d, n, c)]
    lay = Image.new("RGBA", im.size, (0, 0, 0, 0)); dr = ImageDraw.Draw(lay)
    w = max(3, .14 * s)
    # pole: cylinder shading in vertical strips
    steps = 12
    for i in range(steps):
        t = i / (steps - 1)
        sh = .35 + .55 * math.sin(math.pi * (.15 + .7 * t))
        col = tuple(int(255 * sh * k) for k in (.78, .80, .83)) + (255,)
        x0 = bx - w / 2 + w * i / steps
        dr.rectangle([x0, ty, x0 + w / steps + 1, by], fill=col)
    # base plate
    dr.rectangle([bx - w * .9, by - .25 * s, bx + w * .9, by], fill=(70, 72, 76, 255))
    # arm (gentle curve via polyline)
    pts = []
    for i in range(11):
        t = i / 10
        pts.append((tx + (ax - tx) * t, ty + (ay - ty) * t - .35 * s * math.sin(math.pi * t * .5) * (1 - t) - .2 * s * t))
    dr.line(pts, fill=(170, 174, 180, 255), width=int(max(2, .09 * s)))
    # luminaire head
    hx, hy = pts[-1]
    L = .65 * s; hh = .16 * s
    dirx = 1 if ax > tx else -1
    dr.polygon([(hx - dirx * L * .15, hy - hh * .4), (hx + dirx * L * .85, hy - hh * .1), (hx + dirx * L * .85, hy + hh * .6),
                (hx - dirx * L * .15, hy + hh * .6)], fill=(90, 94, 100, 255))
    dr.polygon([(hx, hy + hh * .6), (hx + dirx * L * .75, hy + hh * .6), (hx + dirx * L * .7, hy + hh * .85),
                (hx + dirx * L * .05, hy + hh * .85)], fill=(235, 238, 230, 255))
    lay = lay.filter(ImageFilter.GaussianBlur(.4 * ss))
    # contact shadow on the ground
    shd = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(shd).ellipse([bx - w * 2.2, by - w * .5, bx + w * 2.2, by + w * .5], fill=(0, 0, 0, 90))
    im.alpha_composite(shd.filter(ImageFilter.GaussianBlur(w * .6)))
    im.alpha_composite(lay)


# ---------------------------------------------------------------- pop (vector)
OUTL = "#2b2840"
POP = dict(road="#80858f", line="#ffffff", curb="#e4e2de", walk="#cdbfae", walkj="#b9a994", grass="#7cc26f", out=OUTL, sw=1.0, label="pop")
MODERN = dict(road="#474b52", line="#ffffff", curb="#dcdee1", walk="#c6c4c0", walkj="#bbb8b3", out=None, sw=0, label="modern", joints=False)
FANCY = dict(road="#b9bcc4", line="#ffffff", curb="#e6e3df", walk="#f1e6d6", walkj="#e3d4bf", out="#7f8ca3", sw=.75, label="fancy")


def clip_z(poly, zmin=3.0):
    out = []
    for i in range(len(poly)):
        p, q = poly[i], poly[(i + 1) % len(poly)]
        pin, qin = p[1] >= zmin, q[1] >= zmin
        if pin: out.append(p)
        if pin != qin:
            t = (zmin - p[1]) / (q[1] - p[1]); out.append(p + (q - p) * t)
    return out


def band(d, n, c, c0, c1, a0=-1500, a1=1500):
    return [c + d * a0 + n * c0, c + d * a1 + n * c0, c + d * a1 + n * c1, c + d * a0 + n * c1]


def path(poly):
    poly = clip_z([np.array(p, float) for p in poly])
    if len(poly) < 3: return None
    pts = [proj(p[0], p[1]) for p in poly]
    return "M" + " L".join(f"{x:.1f} {y:.1f}" for x, y in pts) + "Z"


def render_pop(name, P=None):
    P = P or POP
    d, n, c = frame(name)
    s = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" preserveAspectRatio="xMidYMax slice" width="{W}" height="{H}">\n'
         f'<title>road {P["label"]} {name}</title>\n<defs><clipPath id="g-{name}"><rect x="-10" y="{HZ}" width="{W+20}" height="{H-HZ+10}"/></clipPath></defs>\n'
         f'<g clip-path="url(#g-{name})" stroke-linejoin="round">']
    e = HALF + CURB
    nw = WALK if name == "front" else NEAR_WALK
    for c0, c1, col, sw in ((e, e + WALK, P["walk"], 6), (-e - nw, -e, P["walk"], 6),
                            (HALF, e, P["curb"], 6), (-e, -HALF, P["curb"], 6), (-HALF, HALF, P["road"], 8)):
        p = path(band(d, n, c, c0, c1))
        if p and P["out"]: s.append(f'<path d="{p}" fill="{col}" stroke="{P["out"]}" stroke-width="{sw*P["sw"]:.1f}"/>')
        elif p: s.append(f'<path d="{p}" fill="{col}" stroke="{col}" stroke-width="1.5"/>')
    # paver joints on sidewalks (every 1 m, near only)
    for sign in ((1, -1) if P.get("joints", True) else ()):
        for k in range(-200, 400):
            a0 = k * 1.0
            p0 = c + d * a0 + n * sign * e; p1 = c + d * a0 + n * sign * (e + WALK)
            if min(p0[1], p1[1]) < 1 or max(p0[1], p1[1]) > 120: continue
            (x0, y0), (x1, y1) = proj(*p0), proj(*p1)
            if max(x0, x1) < -50 or min(x0, x1) > W + 50: continue
            s.append(f'<path d="M{x0:.1f} {y0:.1f} L{x1:.1f} {y1:.1f}" stroke="{P["walkj"]}" stroke-width="{max(1.5, 3*F/ (p0[1]*400)):.1f}"/>')
    # edge lines
    for cl in (HALF - .25, -(HALF - .25)):
        p = path(band(d, n, c, cl - .075, cl + .075))
        if p: s.append(f'<path d="{p}" fill="{P["line"]}"/>')
    # centre dashes 5m/5m
    for k in range(-400, 400):
        a0 = k * 10.0
        p = path(band(d, n, c, -.075, .075, a0, a0 + 5))
        if p is None: continue
        zs = [(c + d * a0)[1], (c + d * (a0 + 5))[1]]
        if max(zs) > 600: continue
        s.append(f'<path d="{p}" fill="{P["line"]}"/>')
    s.append("</g>")
    if DRAW_LAMP:
        # lamp
        bx, by, tx, ty, ax, ay, sc = lamp_geom(name, d, n, c)
        w = max(10, .16 * sc)
        dirx = 1 if ax > tx else -1
        s.append(f'<path d="M{tx:.1f} {ty:.1f} Q{tx + (ax-tx)*.2:.1f} {ty - .5*sc:.1f} {ax:.1f} {ay - .15*sc:.1f}" fill="none" stroke="{OUTL}" stroke-width="{w*.9:.1f}" stroke-linecap="round"/>')
        s.append(f'<path d="M{tx:.1f} {ty:.1f} Q{tx + (ax-tx)*.2:.1f} {ty - .5*sc:.1f} {ax:.1f} {ay - .15*sc:.1f}" fill="none" stroke="#9aa3b5" stroke-width="{w*.45:.1f}" stroke-linecap="round"/>')
        s.append(f'<rect x="{bx-w/2:.1f}" y="{ty:.1f}" width="{w:.1f}" height="{by-ty:.1f}" rx="{w/2:.1f}" fill="#9aa3b5" stroke="{OUTL}" stroke-width="6"/>')
        s.append(f'<rect x="{bx-w:.1f}" y="{by-.3*sc:.1f}" width="{2*w:.1f}" height="{.3*sc:.1f}" rx="6" fill="#6b7387" stroke="{OUTL}" stroke-width="6"/>')
        hx, hy = ax, ay - .15 * sc; L = .7 * sc; hh = .22 * sc
        x0 = hx - (L * .2 if dirx > 0 else L * .8)
        s.append(f'<rect x="{x0:.1f}" y="{hy - hh*.5:.1f}" width="{L:.1f}" height="{hh:.1f}" rx="{hh*.4:.1f}" fill="#6b7387" stroke="{OUTL}" stroke-width="6"/>')
        s.append(f'<rect x="{x0 + L*.12:.1f}" y="{hy + hh*.3:.1f}" width="{L*.76:.1f}" height="{hh*.35:.1f}" rx="{hh*.15:.1f}" fill="#fff6cf" stroke="{OUTL}" stroke-width="5"/>')
    s.append("</svg>\n")
    return "".join(s)


# ---------------------------------------------------------------- modern (8px dots)
CELL = 8
MOD = dict(road="#80858f", road2="#7a7f89", line="#ffffff", curb="#d9dbe0", walk="#c4beb4", walkj="#b3aca1",
           grass="#78c46a", grass2="#6db95f", pole="#9aa3b5", poled="#7d869a", head="#6b7387", lens="#fff6cf")


def render_modern(name):
    below, a, cc, Z, foot, (d, n, c) = world_maps(name, 1)
    # sample at cell centres
    sl = (slice(CELL // 2, None, CELL), slice(CELL // 2, None, CELL))
    a, cc, Z, below, foot = a[sl], cc[sl], Z[sl], below[sl], foot[sl]
    R = regions(cc, name)
    rows, cols = a.shape
    g = np.full(a.shape, "", dtype=object)
    g[R["grass"] & below] = MOD["grass"]
    g[R["grass"] & below & ((np.floor(a / 2) + np.floor(cc / 2)) % 2 == 0)] = MOD["grass2"]
    g[R["walk"] & below] = MOD["walk"]
    g[R["walk"] & below & ((np.abs(a) % 1.0) < np.maximum(.08, foot * CELL))] = MOD["walkj"]
    g[R["curb"] & below] = MOD["curb"]
    g[R["road"] & below] = MOD["road"]
    pm = paint_mask(a, cc, foot * CELL * .5) & R["road"] & below & (Z < 400)
    g[pm] = MOD["line"]
    if DRAW_LAMP:
        # lamp on the grid
        bx, by, tx, ty, ax, ay, sc = lamp_geom(name, d, n, c)
        def box(x0, y0, x1, y1, col):
            i0, i1 = int(max(0, x0 // CELL)), int(min(cols, math.ceil(x1 / CELL)))
            j0, j1 = int(max(0, y0 // CELL)), int(min(rows, math.ceil(y1 / CELL)))
            g[j0:j1, i0:i1] = col
        w = max(CELL * 2, .16 * sc)
        box(bx - w / 2, ty, bx + w / 2, by, MOD["pole"])
        box(bx + w / 6, ty, bx + w / 2, by, MOD["poled"])
        box(bx - w, by - .3 * sc, bx + w, by, MOD["head"])
        box(min(tx, ax), ty - CELL, max(tx, ax), ty + CELL, MOD["pole"])
        L = .7 * sc; hh = .2 * sc; dirx = 1 if ax > tx else -1
        x0 = ax - (L * .2 if dirx > 0 else L * .8)
        box(x0, ty - hh * .3, x0 + L, ty + hh * .7, MOD["head"])
        box(x0 + L * .1, ty + hh * .5, x0 + L * .9, ty + hh * .8, MOD["lens"])
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" preserveAspectRatio="xMidYMax slice" width="{W}" height="{H}" shape-rendering="crispEdges">\n<title>road modern {name}</title>\n']
    for j in range(rows):
        i = 0
        while i < cols:
            col = g[j, i]; k = i
            while k < cols and g[j, k] == col: k += 1
            if col: out.append(f'<rect x="{i*CELL}" y="{j*CELL}" width="{(k-i)*CELL}" height="{CELL}" fill="{col}"/>')
            i = k
    out.append("</svg>\n")
    return "".join(out)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    only = sys.argv[2:] or ["side", "left", "right", "front"]
    for nm in only:
        open(f"{OUT}/road_pop_{nm}.svg", "w").write(render_pop(nm))
        open(f"{OUT}/road_fancy_{nm}.svg", "w").write(render_pop(nm, FANCY))
        open(f"{OUT}/road_modern_{nm}.svg", "w").write(render_pop(nm, MODERN))
        if os.environ.get("FANCY_ONLY"): print(nm, "ok"); continue
        render_real(nm).save(f"{OUT}/road_real_{nm}.png", optimize=True)
        print(nm, "ok", flush=True)
