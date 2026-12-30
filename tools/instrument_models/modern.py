"""现代乐队。吉他以弦枕朝上、面板朝北制作。鼓手面朝北，落点见 StationPoses.kit。"""
import math

import numpy as np

import instrument_kit as kit
from instrument_kit import cube
from . import drums, strings, winds
from .keyboards import tone, hnoise, world_face, rod, rows, keyboard_deco, key_front_deco, pattern_deco

GUITARS = ("electric_guitar", "electric_bass", "acoustic_guitar")
PREVIEW = ["item/" + name for name in (*GUITARS, "electronic_keyboard", "drum_kit", "pedalboard")]
PREVIEW += ["block/hexen_music_stand_" + name for name in GUITARS]

for name, colors in {
    "ruby": ("#280d18", "#640e20", "#ac1928", "#e83631", "#ff8360"),
    "ocean": ("#090f21", "#122853", "#17497e", "#2578aa", "#6accdd"),
    "wine_shell": ("#370f1b", "#5b1324", "#842432", "#ba3c41", "#ef8962"),
    "lcd": ("#103540", "#137088", "#33a4b6", "#67e6db", "#caffed"),
}.items():
    kit.PALETTE[name] = kit.ramp(*colors)
    kit.MATERIALS[name] = (name, kit.lacquer, 2.1)


def clean(el):
    """先删遮挡面，再给小五金和转动件的接缝留出间隔。"""
    return winds.unfight(kit.prune_hidden(el))


def guitar(s, name):
    bass, acoustic = name == "electric_bass", name == "acoustic_guitar"
    paint = "spruce" if acoustic else "ocean" if bass else "ruby"
    wood = "rosewood" if acoustic else paint
    # 共鸣箱的梨形双弧、实心琴的收腰与切角。电琴上肩另接两片长短不同的角。
    if acoustic:
        profile = [(1.8, 0.3), (3.6, 1), (4.7, 2.6), (4.65, 4.4), (3.22, 6.5),
                   (3.65, 8.4), (3.32, 9.8), (2, 11.15), (1.1, 11.4)]
    elif bass:
        profile = [(1.85, 0.4), (3.45, 1.2), (4, 3.3), (3.6, 5), (3.05, 6.7), (3.8, 9), (1.2, 9.25)]
    else:
        profile = [(2, 0.3), (3.7, 1.2), (4.4, 3.1), (4, 4.8), (3.07, 6.4), (4.1, 8.75), (1, 9)]
    ol = strings.Outline(8, profile)
    front = 6.25 if acoustic else 6.95
    back = 9.75 if acoustic else 9.05

    def face(x, y, dx, dy):
        u = abs(x - 8)
        if acoustic:
            grain = 0.34 * (hnoise(x, 0, 2) - 0.5)
            img = tone("spruce", 2.65 + grain - 0.16 * (x > 8))
            # 深褐色护板贴在音孔一侧，音孔和镶圈由下方独立的八边形承担。
            return np.where(((x > 9.68) & (y > 4.54) & (y < 7.82))[..., None], tone("rosewood", 2.5), img)
        gloss = 3.7 - 2.4 * (u / ol.hw(y))**2 - 0.45 * np.cos(y * 1.2)
        img = tone(paint, gloss)
        guard = (u < 1.65) | ((x > 8) & (u < 3.2) & (y > 2.4) & (y < 8.2))
        return np.where((guard & (y > 2))[..., None], tone("lacquer_black" if bass else "ivory", 2.6), img)

    def rear(x, y, dx, dy):
        return tone(wood, 2.15 + 0.36 * np.cos(x * 2 + 0.21 * y))

    el, _ = strings.bowed_body(s, ol, front, back, 0.8, dict(rib=wood, top=paint, back=wood,
                              edge_tone=1.45 if acoustic else 0.85), face, rear, name)
    if acoustic:
        # 让音孔轮廓在斜看时仍然清楚。琴弦在镶圈前，指板末端压在镶圈上方。
        el += drums.strips((8, 6.66), 1.48, 6.03, 6.65, "shadow", s, sides=8, axis="z", top=None)
        el += drums.ring_z((8, 6.66), 1.36, 1.89, 5.94, 6.52, "rosewood", s, sides=10,
                          faces={"north": "gilt"})
    else:
        for side, length in ((-1, 3.6 if bass else 2.9), (1, 1.8)):
            el.append(rod((8 + 3.05 * side, 8.05, 8), (8 + 3.95 * side, 8.6 + length, 8),
                          1.88, 1.62, paint, s, tone=2.05))
            el.append(rod((8 + 3.94 * side, 8.34 + length, 8), (8 + 3.48 * side, 9.07 + length, 8),
                          1.55, 1.24, paint, s))
        # 琴角内侧的斜削面衔接琴颈根，挡住从背面看得见的接缝。
        for side in (-1, 1):
            el.append(rod((8 + side * 0.74, 8.7, 8), (8 + side * 3.2, 8.77, 8), 1.74, 1.43, paint, s))
    # 枫木琴颈、深色指板。品丝逐渐密集。
    end = 26.1 if bass else 23.2
    nut = 6.46 if not acoustic else 5.95
    el.append(cube((7.08, 8.6, nut + 0.37), (8.92, end, 8.6), "maple", s, grain="y"))
    el.append(cube((6.98, 8.55, nut), (9.02, end, nut + 0.37), "rosewood", s, grain="y",
                   faces={"north": {"deco": rows({i: ("maple", 2.9) for i in (3, 6, 9, 11, 13)}, name)}}))
    for y in (10.1, 11.45, 13, 14.8, 16.9, 19.3, 21.9):
        el.append(cube((7, y, nut - 0.09), (9, y + 0.15, nut), "steel", s, faces={"south": None}))
    el.append(cube((6.91, end - 0.32, nut - 0.18), (9.09, end, 7.7), "ivory", s))
    head = "maple" if bass else wood
    el.append(cube((6.85, end, nut + 0.26), (9.15, end + 4.6, 8.4), head, s, grain="y",
                   faces={"north": {"deco": kit.stamp(kit.STARBLOOM_SMALL)}}))
    if not acoustic:
        for k in range(4 if bass else 3):
            y = end + 0.62 + k * (1.05 if bass else 1.39)
            for side in ((1,) if bass else (-1, 1)):
                x = 8 + 0.68 * side
                el.append(cube((x - 0.22, y - 0.23, nut - 0.08), (x + 0.22, y + 0.23, nut + 0.28), "steel", s))
    for i in range(4 if bass else 3):
        y = end + 0.62 + i * (1.05 if bass else 1.39)
        for side in ((1,) if bass else (-1, 1)):
            x = 8 + side * 1.44
            el.append(cube((x - 0.48, y - 0.27, 7.18), (x + 0.48, y + 0.27, 8.03), "silver", s))
    el.append(cube((6.38, 3.2, front - 0.53), (9.62, 4.04, front + 0.28), "rosewood" if acoustic else "silver", s))
    if not acoustic:
        for y in ((5.25, 7.6) if bass else (4.83, 6.45, 7.9)):
            el.append(cube((6.66, y, 6.55), (9.34, y + 0.58, 7.28), "ebony", s, grain="x"))
        for x, y in ((10.3, 4.1), (10.8, 3.04), (10.11, 2.27)):
            el.append(cube((x - 0.32, y - 0.28, 6.41), (x + 0.32, y + 0.28, 7.18), "silver", s))
    # 弦沿面板平行排列；留出深色指板和拾音器的间隙。
    for x in np.linspace(7.3, 8.7, 4 if bass else 6):
        w = 0.074 if bass else 0.046
        el.append(cube((x - w, 3.68, nut - 0.24), (x + w, end - 0.1, nut - 0.16), "steel", s, tone=2.95))
    return clean(el)


def build_guitars(out):
    st = out.sheets.get("hexen_music_stand")
    for name in GUITARS:
        s = out.sheet(name)
        el = guitar(s, name)
        d = kit.display(el, gui_rot=(10, 205, -38), gui=15.6, third=13, first=13, ground=7, fixed=14)
        d["thirdperson_lefthand"] = winds.mirror(d["thirdperson_righthand"])
        out.item_model(name, el, [s], "held", d)
        fp = {"rotation": [12, 184, -67], "translation": [-5.7, 6.6, 0.1], "scale": [0.49] * 3}
        out.item_model(name + "_playing", el, [s], "held",
                       d | {"firstperson_righthand": fp, "firstperson_lefthand": winds.mirror(fp)})
        # 肩带只在演奏姿势里画，从尾钉绕过非惯用手肩头，回到长角。
        strap = [(5.1, 1.3, 8.5), (5, 5, 14.5), (14.3, 18.7, 15), (14.3, 18.7, 10.6), (11.2, 9.45, 8.4)]
        held = el + [rod(a, b, 0.42, 1.04, "walnut" if name == "acoustic_guitar" else "ebony", s)
                     for a, b in zip(strap, strap[1:])]
        out.item_model(name + "_held", clean(held), [s], "held", d)
        if st:
            leaning = kit.scaled(el, 0.73, (8, 0, 8))
            leaning = kit.rigid(leaning, kit.euler(x=6, z=12), (8, 0, 8))
            leaning = kit.shifted(leaning, 5, 0.26, -5.1)
            out.block_model("hexen_music_stand_" + name, clean(winds.music_stand_elements(st) + leaning),
                            [st, s], "block", particle=out.particle("walnut"))


def panel(img, w, h, rng):
    """从演奏者一侧看，有两排音色键、液晶屏、推子和两端扬声器网罩。"""
    for x in range(w):
        for z in range(h):
            if min(x, w - 1 - x) < 5:
                img[z, x] = tone("lacquer_black", 0.55 + (x + z) % 2 * 0.95)
            elif abs(x - w / 2) < 2.4 and 0 < z < h - 1:
                img[z, x] = tone("lcd", 3.6 if (x + z) % 4 else 1.5)
            elif z == 1 and x % 2:
                img[z, x] = tone("ruby" if x < w / 2 else "ivory", 2.7)
            elif z == 3:
                img[z, x] = tone("steel", 1.1 + x % 3)
    return img


def keyboard(s):
    """两格宽的舞台电子琴，前沿 z=0.5，键面 y=14.5。双 X 架在交点处分前后层。"""
    case = "lacquer_black"
    el = []
    for z in (2.7, 8.3):
        for side in (-1, 1):
            zz = z + side * 0.55
            el.append(rod((16 + 10.4 * side, 0.8, zz), (16 - 9 * side, 11.65, zz), 1, 1.06, case, s))
        el += drums.strips((16, 6.6), 1.26, z - 1.34, z + 1.34, "iron", s, axis="z", sides=8)
        el.append(cube((15.57, 6.17, z - 1.47), (16.43, 7.03, z + 1.47), "silver", s))
    for x in (5.6, 26.4):
        el.append(cube((x - 0.66, 0.15, 0.72), (x + 0.66, 1.27, 10.79), case, s))
        for z in (1, 10.5):
            el.append(cube((x - 0.86, 0, z - 0.7), (x + 0.86, 1.4, z + 0.7), "ebony", s))
    for x in (7, 25):
        el.append(cube((x - 0.86, 10.9, 1.5), (x + 0.86, 12.11, 9.8), "iron", s))
    el.append(cube((1, 12, 0.35), (31, 13.5, 11.32), case, s, grain="x",
                   faces={"north": {"deco": rows({-1: ("wine_shell", 2.8)}, "stage_stripe")}}))
    el.append(cube((2.5, 13.5, 0.5), (29.5, 14.5, 5.6), "ivory", s, faces={
        "up": {"deco": keyboard_deco("stage", offset=1), "bevel": 0},
        "north": {"deco": key_front_deco("stage", offset=1), "bevel": 0}}))
    for i in range(0, 27, 2):
        if (i // 2) % 7 in (0, 1, 3, 4, 5):
            el.append(cube((2.5 + i, 14.5, 2.55), (3.5 + i, 14.78, 5.6), "ebony", s))
    for x in (1, 29.5):
        el.append(cube((x, 13.5, 0.35), (x + 1.5, 15.08, 11.32), "wine_shell", s))
    el.append(cube((2.5, 13.5, 5.6), (29.5, 15.22, 11.32), case, s, grain="x",
                   faces={"up": {"deco": kit.custom("stage_panel", panel)},
                          "south": {"deco": rows({1: ("iron", 1.2)}, "stage_io")}}))
    for i in range(5):
        x = 9.0 + i * 0.86
        el.append(cube((x, 15.22, 8.55), (x + 0.55, 15.76, 9.13), "silver" if i else "ruby", s))
    for i in range(3):
        x = 19.7 + i * 1.1
        z = 7.36 + 0.63 * (i % 2)
        el.append(cube((x, 15.22, z), (x + 0.66, 15.63, z + 0.5), "silver", s))
    for x in (2.15, 2.93):
        el.append(cube((x, 14.5, 3.5), (x + 0.5, 15.45, 4.77), "iron", s))
    return clean(el)


def pedalboard(s, effect=0):
    """斜坡踏板箱：三个不同的单块、脚钉、旋钮、状态灯与跳线。脚跟后面留站位。"""
    el = [cube((1.05, 0.12, 0.42), (14.95, 0.66, 5.82), "lacquer_black", s)]
    for x in (1.25, 13.9):
        el.append(cube((x, 0, 0.68), (x + 0.85, 0.8, 5.6), "ebony", s))
    for i, (x, mat) in enumerate(((3.6, "ruby"), (8, "gilt"), (12.4, "ocean"))):
        el.append(cube((x - 1.66, 0.66, 0.8), (x + 1.66, 1.59, 5.46), mat, s,
                       faces={"up": {"deco": rows({2: ("ivory", 2)}, ("pedal", i))}}))
        el.append(cube((x - 1.33, 1.59, 3.54), (x + 1.33, 1.83, 5.19), "ebony", s))
        el.append(cube((x - 0.44, 1.83, 3.92), (x + 0.44, 2.43, 4.76), "silver", s))
        for dx in (-0.97, 0, 0.97):
            el.append(cube((x + dx - 0.33, 1.59, 1.17), (x + dx + 0.33, 2.38, 1.93), "lacquer_black", s,
                           faces={"up": "steel"}))
        el.append(cube((x - 0.25, 1.59, 2.21), (x + 0.25, 1.83, 2.71), "lcd" if effect == i+1 else "shadow", s, tone=3.8 if effect == i+1 else 1.0))
        if i:
            el.append(cube((x - 2.76, 0.92, 2.15), (x - 1.61, 1.34, 2.67), "silver", s))
            el.append(rod((x - 2.55, 1.1, 2.4), (x - 2.16, 0.85, 4.3), 0.35, 0.39, "ebony", s))
    return clean(el)


def kit_head(cx, cy, r, kick=False):
    """按整张鼓皮的位置画压圈、磨痕、底鼓商标与拾音孔。"""
    def paint(pts):
        x, y = pts[..., 0] - cx, pts[..., 1 if kick else 2] - cy
        d = np.hypot(x, y)
        if kick:
            img = tone("lacquer_black", 2.7 - d * 0.16)
            for j, line in enumerate(kit.STARBLOOM):
                for i, ch in enumerate(line):
                    if ch == "#":
                        img = np.where(((abs(x - i + 2) < 0.53) & (abs(y + j - 3.6) < 0.56))[..., None], tone("ivory", 3), img)
            hole = np.hypot(x - 2.7, y + 2.5)
            img = np.where((hole < 1.58)[..., None], tone("iron", 2), img)
            img = np.where((hole < 1.1)[..., None], tone("shadow", 0), img)
        else:
            img = tone("skin", 3.05 - 0.35 * (d < 1.7) + 0.16 * hnoise(x, y, 16))
        return np.where((d > r - 0.61)[..., None], tone("silver", 2.2 + 0.9 * np.sin(x + y)), img)
    return paint


def drum_kit(s):
    """底鼓朝北。后排中心留给鼓凳，军鼓和踩镲在鼓手左手边，落地通鼓与叮叮镲在右手边。"""
    el = []
    def pole(x, z, y, r=0.31, bottom=0.2, mat="silver"):
        el.append(cube((x-r, bottom, z-r), (x+r, y, z+r), mat, s, grain="y"))

    def tripod(x, z, y, spread):
        pole(x, z, y, bottom=1.35)
        pole(x, z, 3.72, 0.5, 2.84, "iron")
        for deg in (30, 150, 270):
            a = math.radians(deg)
            dx, dz = spread * math.cos(a), spread * math.sin(a)
            el.append(rod((x, 3.08, z), (x+dx, 0.36, z+dz), 0.44, 0.49, "silver", s))
            pole(x+dx, z+dz, 0.64, 0.42, 0, "ebony")

    # 黑色前鼓皮、酒红漆腔、两道金属压圈，八组张力拉杆。
    kick = drums.strips((8, 7), 6.64, 2.1, 13.24, "wine_shell", s, sides=12, axis="z", top="skin", bottom=None)
    for i, e in enumerate(kick):
        world_face(e, "north", s, ("kick", i), kit_head(8, 7, 6.64, True))
    el += kick
    for z in (1.8, 12.81):
        el += drums.ring_z((8, 7), 6.28, 6.94, z, z+0.86, "silver", s)
    for i in range(8):
        a = i * math.pi / 4 + math.pi / 8
        x, y = 8 + 6.79 * math.cos(a), 7 + 6.79 * math.sin(a)
        el.append(rod((x, y, 2.51), (x, y, 12.88), 0.38, 0.4, "steel", s))
    for sign in (-1, 1):
        el.append(rod((8+sign*6.1, 5.4, 4), (8+sign*8.48, 0.38, 2.28), 0.64, 0.65, "iron", s))
        pole(8+sign*8.48, 2.28, 0.7, 0.54, 0, "ebony")
    pole(8, 7.8, 16.3, bottom=13.15)
    el.append(rod((3.24, 14.55, 7.8), (13.04, 14.55, 7.8), 0.73, 0.79, "steel", s))

    def shell(x, z, top, radius, depth, snare=False):
        finish = "iron" if snare else "wine_shell"
        side = {"mat": finish, "deco": rows({0: ("silver", 3.3), -1: ("silver", 1.55)}, "kit_tom")}
        parts = drums.strips((x, z), radius, top-depth, top, finish, s, sides=12, side=side, top=None, bottom="skin")
        for i, e in enumerate(parts):
            world_face(e, "up", s, ("skin", i), kit_head(x, z, radius))
        el.extend(parts)
        for deg in (30, 90, 150, 210, 270, 330):
            a = math.radians(deg)
            pole(x+radius*math.cos(a), z+radius*math.sin(a), top-0.45, 0.24, top-depth+0.46)

    shell(3.22, 10, 18.0, 3.86, 4.8)
    shell(12.73, 10, 18.0, 4.28, 4.78)
    shell(2.39, 17.92, 12, 4.04, 3.61, True)
    tripod(2.39, 17.92, 8.68, 3.23)
    shell(19.39, 18.66, 12, 5.23, 7.44)
    for dx, dz in ((-4.8, 1.86), (3.63, 3.68), (1.1, -5.04)):
        pole(19.39+dx, 18.66+dz, 7.7, 0.31, 0.01)

    def cymbal(x, z, y, radius, tilt, hat=False):
        def lathe(pts):
            u, v = pts[..., 0]-x, pts[..., 2]-z
            r = np.hypot(u, v)
            return tone("bronze", 2.55 + 0.82 * np.cos(2*np.arctan2(v,u) + 1.37)
                        + 0.21*np.sin(r*3) - 0.72*(r > radius-0.53))
        plates = []
        for h in ([y, y-0.92] if hat else [y]):
            disk = drums.strips((x, z), radius, h-0.54, h, "bronze", s, sides=10, top=None)
            for i,e in enumerate(disk):
                world_face(e, "up", s, ("lathe", i), lathe)
            plates.extend(disk)
        plates += drums.strips((x, z), 1.4, y-0.2, y+0.62, "brass", s, sides=8)
        el.extend(kit.rigid(plates, kit.euler(x=tilt), (x,y,z)))
        tripod(x, z, y+1.53, 3.67)
        pole(x, z, y+1.21, 0.57, y+0.53, "ebony")

    cymbal(-6.6, 9.42, 22.3, 6.58, 10)
    cymbal(22.13, 10.65, 21.32, 6.9, 12)
    cymbal(-5.98, 19.64, 15, 4.34, 0, True)
    # 鼓凳、两只脚踏和底鼓槌。
    tripod(8, 25, 8.95, 3.3)
    el += drums.strips((8,25), 4.06, 8.49, 10, "lacquer_black", s, sides=12, top="velvet")
    for x in (5.12, 10.88):
        el.append(cube((x-0.94, 0.08, 15.2), (x+0.94, 0.51, 21.3), "iron", s))
        el.append(rod((x, 1.82, 15.41), (x, 0.62, 21.17), 1.41, 0.45, "silver", s))
    el.append(rod((10.88, 1.52, 15.56), (10.88, 6.31, 13.97), 0.37, 0.39, "steel", s))
    el.append(cube((10.18, 5.89, 13.29), (11.58, 7.46, 14.72), "felt", s))
    # 脚踩镲的连杆与底鼓槌横轴，前后两段在支座相接。
    el.append(rod((-5.98, 1.65, 19.64), (5.12, 1.38, 16.24), 0.34, 0.34, "iron", s))
    el.append(rod((9.5, 1.8, 15.56), (12.3, 1.8, 15.56), 0.5, 0.5, "steel", s))
    for x in (9.5, 12.3):
        pole(x, 15.56, 2.15, 0.34, 0.04, "iron")
    return clean(el)


def build(out):
    build_guitars(out)
    for name, fn, mat in (("drum_kit", drum_kit, "wine_shell"), ("electronic_keyboard", keyboard, "lacquer_black"), ("pedalboard", pedalboard, "iron")):
        sheet = out.sheet(name)
        el = fn(sheet)
        out.block_model(name, el, [sheet], "large" if name == "drum_kit" else "block", particle=out.particle(mat))
        if name == "pedalboard":
            for effect in range(1, 4):
                out.block_model(f"pedalboard_{effect}", pedalboard(sheet, effect), [sheet], "block", particle=out.particle(mat))
        else:
            out.particle_only(name + "_part", sheet.texture)
        out.item_parent(name, name, kit.display(el, gui_rot=(36, 205, 0)))
