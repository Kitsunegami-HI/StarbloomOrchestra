"""三角钢琴外观。琴键、音板、踏板、弯边和铰链坐标由 keyboards 共用，装饰不影响演奏。"""
from dataclasses import dataclass

import numpy as np

import instrument_kit as kit
from instrument_kit import cube
from . import keyboards as kb
from .keyboards import tone, rod


@dataclass(frozen=True)
class Finish:
    name: str
    shell: str
    wood: str
    trim: str
    angle: float


NOCTURNE = Finish("nocturne_grand_piano", "lacquer_black", "lacquer_black", "gilt", 28.5)
AUTUMN = Finish("autumn_grand_piano", "cherry_lacquer", "rosewood", "gilt", 16)
TIDE = Finish("tide_grand_piano", "celadon", "celadon", "silver", 23)
FINISHES = (NOCTURNE, AUTUMN, TIDE)
PREVIEW = [f"item/{f.name}" for f in FINISHES]

kit.PALETTE["cherry_lacquer"] = kit.ramp("#401921", "#652326", "#913e2d", "#bc6041", "#e99665")
kit.MATERIALS["cherry_lacquer"] = ("cherry_lacquer", kit.wood, 2.1)
kit.PALETTE["celadon"] = kit.ramp("#103443", "#145662", "#207f83", "#51aba4", "#a1dccc")
kit.MATERIALS["celadon"] = ("celadon", kit.lacquer, 2.1)


def surface(f, u, v):
    """用同一套坐标贯穿弯边的各块薄板。黑漆映出两道窗光，樱木画细长山纹，青瓷画釉色深浅。"""
    if f == NOCTURNE:
        a = (u + 0.38 * v) % 21
        return tone(f.shell, 1.95 + 0.36 * np.cos(a * 0.3) + 0.85 * ((a < 2) | ((a > 3) & (a < 4.3))))
    if f == AUTUMN:
        grain = v + 1.5 * np.sin(u * 0.21 + 0.6 * np.sin(v * 0.7))
        return tone(f.shell, 2.25 + 0.33 * np.cos(grain * 2.1) + 0.32 * (kb.hnoise(u / 5, grain, 51) - 0.5))
    return tone(f.shell, 2.25 + 0.72 * (kb.vnoise(u, v, 5, 16) - 0.5) + 0.3 * np.sin(v * 0.6))


def case_paint(f):
    def paint(pts):
        x, y, z = np.moveaxis(pts, -1, 0)
        u = x + z
        img = surface(f, u, y)
        # 直边的花饰，弯边延续同一道镶线。
        if f == TIDE:
            wave = np.abs(y - 12 - np.cos(u * 0.67)) < 0.52
            img = np.where(wave[..., None], tone("celadon", 3.7), img)
        elif f == AUTUMN:
            img = np.where((y > 15.5)[..., None], tone("rosewood", 2.6), img)
        bloom = (np.abs(z - 4.9) + np.abs(y - 12.1) < 1.6) & ((x <= 1.1) | (x >= 30.9))
        img = np.where(bloom[..., None], tone(f.trim, 3.15), img)
        return np.where((y < kb.P_CASE_Y0 + 0.95)[..., None], tone(f.trim, 2.3), img)
    return paint


def lid_paint(f, poly):
    """琴盖合起时按整张板画，再随铰链旋转。外侧分别嵌星芒、枫叶和海上月。"""
    def paint(pts):
        x, z = pts[..., 0], pts[..., 2]
        img = surface(f, z, x)
        a, b = x - 19.5, z - 20.5
        if f == NOCTURNE:
            motif = (np.abs(a) + np.abs(b) < 2.75) | ((np.minimum(abs(a), abs(b)) < 0.55) & (np.maximum(abs(a), abs(b)) < 5.15))
            motif |= (np.abs(abs(a) - 3) < 0.5) & (np.abs(abs(b) - 3) < 0.5)
        elif f == AUTUMN:
            # 琴尾朝上时叶尖向上。叶片用蜜色枫木，叶脉填金。
            pattern = [
                "......g......",
                ".....ogo.....",
                "....oogoo....",
                ".o..oogoo..o.",
                ".ooooogooooo.",
                "ooggoogooggoo",
                ".oooggoggooo.",
                "..oooogoooo..",
                ".ooooogooooo.",
                "......g......",
                "......g......",
            ]
            i = np.clip(np.floor(a + 6.5).astype(int), 0, 12)
            j = np.clip(np.floor(5.5 - b).astype(int), 0, 10)
            tile = np.array([list(row) for row in pattern])[j, i]
            leaf = (abs(a) < 6.5) & (abs(b) < 5.5)
            img = np.where((leaf & (tile == "o"))[..., None], tone("maple", 2.3), img)
            motif = leaf & (tile == "g")
        else:
            moon = (np.hypot(a, b - 1.6) < 4.25) & (np.hypot(a - 1.9, b - 2.7) > 3.55)
            wave = np.abs(b + 4 - 0.82 * np.sin(a * 0.86)) < 0.78
            img = np.where((moon & (b > 0))[..., None], tone("ivory", 3.6), img)
            motif = (moon & (b <= 0)) | (wave & (abs(a) < 7)) | (abs(a - 3) + abs(b - 3) < 1.3)
        border = z < 12.1
        return np.where((border | motif)[..., None], tone(f.trim, 2.65 + 0.45 * np.cos(z * 0.4)), img)
    return paint, kb.lid_under_paint(poly, (18.5, 22), kb.STARBLOOM_INLAY)


def legs(s, f):
    """夜曲的黄铜脚轮、秋枫的车削柱、月潮的分叉琴脚。"""
    el = []
    for i, (x, z) in enumerate(((3.6, 3.4), (28.4, 3.4), (20.6, 27))):
        if f == TIDE and i < 2:
            x = 4.7 if i == 0 else 27.3
        top = kb.P_CASE_Y0 + (0.28 if i == 2 else 0)
        def block(lo, hi, r, mat):
            el.append(cube((x-r, lo, z-r), (x+r, hi, z+r), mat, s, grain="y", seed=i))
        if f == NOCTURNE:
            block(7.5, top, 1.72, f.wood)
            block(7.1, 7.5, 1.42, f.trim)
            block(4.0, 7.1, 1.2, f.wood)
            block(1.9, 4.0, 0.99, f.wood)
            block(1.4, 1.9, 1.12, f.trim)
            el += kit.polygon_prism((x, 0.8), 0.8, z-0.54, z+0.54, "brass", s, axis="z")
            el.append(cube((x-0.32, 0.48, z-0.68), (x+0.32, 1.12, z+0.68), f.wood, s))
        elif f == AUTUMN:
            block(7.1, top, 1.7, f.wood)
            block(6.55, 7.1, 1.44, f.trim)
            block(0.52, 6.55, 0.81, f.wood)
            for lo, hi, r in ((0, 1.05, 1.36), (2.7, 3.55, 1.16), (3.35, 5.2, 1.51), (5, 5.85, 1.2)):
                el += kit.polygon_prism((x, z), r, lo, hi, f.shell, s, sides=8)
        else:
            block(0, 0.65, 1.73, f.trim)
            block(0.65, 1.35, 1.45, f.shell)
            block(7.8, top, 1.85, f.wood)
            for side in (-1, 1):
                el.append(rod((x+side*0.45, 1.15, z), (x+side*1.55, 8.1, z), 1.8, 0.86, f.shell, s))
            block(1.35, 7.8, 0.31, f.trim)
    return el


def desk(s, f):
    """谱架在竖直平面拼好后整体后仰。两侧分别是卷叶、琴弦或扇骨，正中嵌星辰花。"""
    h = kb.P_RIM_TOP
    el = [cube((7.5, h, 6.5), (24.5, h+0.72, 8.32), f.wood, s),
          cube((14.5, h+0.72, 6.96), (17.5, h+(6.1 if f == NOCTURNE else 5.1), 8.24), f.wood, s,
               faces={"north": {"deco": kb.pattern_deco(kit.STARBLOOM_SMALL, {"#": (f.trim, 3.5)}, f.name)}})]
    for side in (-1, 1):
        def rail(a, b, mat, width, depth, z):
            def pos(p):
                return (16+side*p[0], h+p[1], z)
            el.append(rod(pos(a), pos(b), depth, width, mat, s))
        if f == NOCTURNE:
            frame = [(1.25, 5.75), (3.5, 5.5), (7.2, 4.2), (7.8, 0.5)]
            inner = [(1.2, 0.8), (3.2, 3.55), (5.3, 3.4), (6, 2), (5, 1.4)]
        elif f == AUTUMN:
            frame = [(1.25, 4.8), (7.25, 4.8), (7.25, 0.52)]
            inner = []
            for x in (2.8, 4.5, 6.2):
                rail((x, 0.65), (x, 4.6), f.shell, 0.76, 0.47, 7.54)
        else:
            frame = [(1.25, 4.94), (3.8, 5.8), (8, 5.8), (6.5, 0.55)]
            inner = []
            for j in range(3):
                rail((1.55+j*1.6, 0.65), (2.75+j*2.08, 5.45), f.trim, 0.45, 0.48, 7.65)
        for j, (a, b) in enumerate(zip(frame, frame[1:])):
            rail(a, b, f.wood, 0.84, 0.68 + 0.14*(j%2), 7.65)
        for j, (a, b) in enumerate(zip(inner, inner[1:])):
            rail(a, b, f.trim, 0.48, 0.46 + 0.14*(j%2), 7.6)
    return kit.rigid(el, kit.euler(x=14), (16, h, 7.4))


def detail(s, f):
    """黑键沿用键盘贴图的分组，凸出不到 0.3。键盘两头的斜肩从端木接到前板。"""
    el = []
    for i in range(0, 27, 2):
        if (i // 2) % 7 in (0, 1, 3, 4, 5):
            el.append(cube((2.5+i, kb.PIANO_KEY_TOP, 2.52), (3.5+i, kb.PIANO_KEY_TOP+0.28, 5.4),
                           "ebony", s, grain="z", faces={"down": None, "south": None}))
    for x in (1.75, 30.25):
        el.append(rod((x, 14.12, 4.05), (x, 16.13, 6.63), 1.32, 0.86, f.shell, s))
    return el


def build(out):
    line = kb.piano_outline()
    for f in FINISHES:
        s = out.sheet(f.name)
        paint = case_paint(f)
        el = legs(s, f) + kb.piano_lyre(s, f.wood, f.trim)
        el += kb.piano_keyboard(s, f.shell, f.wood, f.trim, paint)
        el += kb.piano_case(s, line, f.shell, f.trim, paint, hinges=(12.5, 17, 21.5))
        el += detail(s, f) + desk(s, f)
        el += kb.piano_lid(s, line, f.shell, f.trim, f.angle, lambda poly: lid_paint(f, poly))
        el += kb.piano_prop(s, f.angle, f.wood, line)
        el = kit.prune_hidden(el)
        out.block_model(f.name, el, [s], "large", particle=out.particle(f.shell))
        out.particle_only(f.name + "_part", s.texture)
        out.item_parent(f.name, f.name, kit.display(el))
