"""リアル道路の白線を動かすための素材(pop/fancy/modern の *_run.svg と同じ仕組み)。

出力(<outdir>):
  road_real_<dir>_clean.png : road_real_<dir>.png から焼き込みの中央破線を消したもの(走行中の土台)
  road_real_<dir>_run.svg   : 中央破線だけの透明レイヤー。20コマ・0.8秒のパラパラ送りで手前へ流れる

破線の位置・幅・5m/5m の間隔は make_roads.py と同じカメラ・同じ式(band)で出すので、
写真に焼き込まれていた破線と 1コマ目がぴったり重なる。色は render_real の塗料色に
遠方のかすみ(haze)と画面下の暗さを掛けたもの。
破線を消す処理は、同じ道路面で 0.35m 横の路面を遠近を合わせて写し取る(縁はぼかす)。

使い方: python3 make_road_real_anim.py <road_real_*.png のあるフォルダ> <outdir> [left right side front]
"""
import math, os, sys
import numpy as np
from PIL import Image

SRC, OUTDIR = sys.argv[1], sys.argv[2]
NAMES = sys.argv[3:] or ["left", "right", "side", "front"]
here = os.path.dirname(os.path.abspath(__file__))
sys.argv = [sys.argv[0], OUTDIR]
exec(open(os.path.join(here, "make_roads.py")).read().replace('if __name__ == "__main__":', "if False:"))

K, T = 20, 0.8          # make_road_anim.py と同じ: 10m(線5m+すき間5m)を 20コマ・0.8秒で
SGN = -1.0              # 手前へ流れる(make_road_anim.py の既定と同じ)
HW = .075               # 線の半幅(m)
PAINT = .84             # render_real の塗料の明るさ
HAZE = np.array([.62, .66, .70])


def dash_color(a_mid, d, c):
    """render_real と同じ haze・画面下の暗さを掛けた塗料色。"""
    p = c + d * a_mid
    Z = max(p[1], 1.0)
    hz = np.clip(math.log(max(Z, 1)) / math.log(600), 0, 1) ** 2.2
    col = np.full(3, PAINT) * np.array([1, 1, .98]) * (1 - .55 * hz) + HAZE * .55 * hz
    _, y = proj(p[0], p[1])
    col *= 1 - .10 * np.clip((y - HZ) / (H - HZ), 0, 1)
    return "#%02x%02x%02x" % tuple(int(round(v * 255)) for v in col.clip(0, 1))


def dashes(name, phase):
    d, n, c = frame(name)
    r = []
    for k in range(-400, 400):
        a0 = k * 10.0 + phase
        p = path(band(d, n, c, -HW, HW, a0, a0 + 5))
        if p is None: continue
        zs = [(c + d * a0)[1], (c + d * (a0 + 5))[1]]
        if max(zs) > 600: continue
        xs = [float(v.split(' ')[0]) for v in p[1:-1].split(' L')]
        if max(xs) < -20 or min(xs) > W + 20: continue  # 画面外は省く
        r.append(f'<path d="{p}" fill="{dash_color(a0 + 2.5, d, c)}"/>')
    return r


def run_svg(name):
    frames = ['<g class="f">' + "".join(dashes(name, SGN * 10.0 * k / K)) + "</g>" for k in range(K)]
    css = (f'<style>.f{{visibility:hidden;animation:fr {T}s linear infinite}}'
           '@keyframes fr{0%{visibility:visible}' + f'{100/K:.3f}' + '%{visibility:hidden}100%{visibility:hidden}}'
           + "".join(f'.f:nth-of-type({k+1}){{animation-delay:-{T*k/K:.3f}s}}' for k in range(K))
           + '@media (prefers-reduced-motion:reduce){.f{animation:none}.f:first-of-type{visibility:visible}}</style>')
    # 写真の線に合わせて、縁を少しぼかし、細かい塗装のかすれを入れる
    flt = ('<filter id="paint" x="-2%" y="-2%" width="104%" height="104%">'
           '<feGaussianBlur in="SourceGraphic" stdDeviation="0.8" result="b"/>'
           '<feTurbulence type="fractalNoise" baseFrequency="0.7" numOctaves="2" seed="7" result="n"/>'
           '<feColorMatrix in="n" type="matrix" values="0 0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 0 -1.4 1.55" result="m"/>'
           '<feComposite in="b" in2="m" operator="in"/></filter>')
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" preserveAspectRatio="xMidYMax slice" width="{W}" height="{H}">\n'
            f'<title>road real {name} run (centre dashes)</title>\n'
            f'<defs><clipPath id="g-{name}"><rect x="-10" y="{HZ}" width="{W+20}" height="{H-HZ+10}"/></clipPath>{flt}</defs>{css}\n'
            f'<g clip-path="url(#g-{name})"><g filter="url(#paint)">' + "\n".join(frames) + "</g></g></svg>\n")


def clean(name, im):
    """焼き込みの中央破線を、0.35m 横の路面(遠近を合わせて写像)で置き換える。"""
    d, n, c = frame(name)
    a_img = np.asarray(im.convert("RGBA")).astype(np.float32)
    ys, xs = np.mgrid[0:H, 0:W].astype(np.float64)
    x, y = xs + .5, ys + .5
    below = y > HZ + 0.5
    Z = np.where(below, F * CAMH / np.maximum(y - HZ, 1e-3), 1e9)
    X = (x - CX) * Z / F
    rx, rz = X - c[0], Z - c[1]
    a = rx * d[0] + rz * d[1]
    cc = rx * n[0] + rz * n[1]
    foot = Z / F                                   # 1px あたりの m
    r = HW + 2.2 * foot + .02                      # 消す半幅(線+にじみ)
    fe = 1.6 * foot + .01                          # ぼかし幅
    # 破線のある区間(端も少し広めに)
    am = np.mod(a + 2.5, 10.0) - 2.5            # 破線 [0,5) の前後 2.5m まで
    span = Z * Z / (F * CAMH) * abs(d[1]) + foot * abs(d[0])   # 1px が道路方向に何 m にあたるか(遠いほど長い)
    mg = .6 + 1.5 * span
    along = np.clip(np.minimum(am + mg, 5 + mg - am) / .3, 0, 1)
    w = np.clip((r + fe - np.abs(cc)) / fe, 0, 1) * along * below
    w = np.where(np.abs(cc) <= r, along * below, w)
    m = w > 0
    # 写し取る元: 同じ a で、cc を帯の外まで(近くは 0.35m)ずらした路面
    gap = np.maximum(.35, r[m] + fe[m] + 3 * foot[m])   # 遠くでも消した帯の外から取る
    off = np.where(cc[m] >= 0, gap, -gap)
    P = c[None, :] + d[None, :] * a[m][:, None] + n[None, :] * (cc[m] + off)[:, None]
    sx = CX + F * P[:, 0] / P[:, 1] - .5
    sy = HZ + F * CAMH / P[:, 1] - .5
    x0 = np.clip(np.floor(sx).astype(int), 0, W - 2); y0 = np.clip(np.floor(sy).astype(int), 0, H - 2)
    fx = (sx - x0)[:, None]; fy = (sy - y0)[:, None]
    src = (a_img[y0, x0] * (1 - fx) * (1 - fy) + a_img[y0, x0 + 1] * fx * (1 - fy)
           + a_img[y0 + 1, x0] * (1 - fx) * fy + a_img[y0 + 1, x0 + 1] * fx * fy)
    out = a_img.copy()
    wm = w[m][:, None] * (src[:, 3:4] > 250)   # 地平線ぎわで透明部分を拾わない
    out[m, :3] = a_img[m, :3] * (1 - wm) + src[:, :3] * wm
    return Image.fromarray(out.clip(0, 255).astype(np.uint8), "RGBA")


os.makedirs(OUTDIR, exist_ok=True)
for nm in NAMES:
    s = run_svg(nm)
    open(f"{OUTDIR}/road_real_{nm}_run.svg", "w").write(s)
    im = Image.open(f"{SRC}/road_real_{nm}.png")
    clean(nm, im).save(f"{OUTDIR}/road_real_{nm}_clean.png", optimize=True)
    print(nm, len(s), flush=True)
