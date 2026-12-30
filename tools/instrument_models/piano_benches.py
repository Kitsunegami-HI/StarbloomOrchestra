"""三款配套琴凳。凳面和原琴凳同高，双人款沿 +x 延伸，乘坐点始终在中间。"""
import instrument_kit as kit
from instrument_kit import cube
from .keyboards import BENCH_TOP, pattern_deco, rod, tone
from .pianos import AUTUMN, FINISHES, NOCTURNE, TIDE


def bench_name(f, duet):
    return f.name.removesuffix("_grand_piano") + ("_duet_bench" if duet else "_bench")


PREVIEW = ["item/" + bench_name(f, duet) for f in FINISHES for duet in (False, True)]
kit.PALETTE["seafoam"] = kit.ramp("#306466", "#528684", "#79b2ac", "#a6d3c8", "#dbf2df")
kit.MATERIALS["seafoam"] = ("seafoam", kit.fabric, 2.1)
CLOTH = {NOCTURNE: "velvet_navy", AUTUMN: "velvet", TIDE: "seafoam"}


def upholstery(f):
    """交错拉扣，用凹窝的暗边和迎光的一针勾出菱格。"""
    def paint(img, w, h, rng):
        if f == TIDE:
            for x in range(w):
                z = (3, 3, 2, 2, 3, 4, 5, 5)[x % 8]
                img[z, x] = tone("celadon", 2.25)
                img[z - 1, x] = tone("ivory", 2.45)
            return img
        for row, z in enumerate((2, 5)):
            for x in range(2 + (2 * row if f == NOCTURNE else 0), w - 1, 4):
                img[z - 1, x] *= 0.72
                img[z, x - 1] *= 0.78
                img[z, x + 1] *= 0.86
                img[z + 1, x] *= 1.12
                img[z, x] = tone(f.trim, 3.3)
        return img
    return kit.custom(("bench_tuft", f.name), paint)


def apron(f, duet):
    """前后牙板的镶嵌与琴盖呼应。"""
    pattern = {
        NOCTURNE: ("...#...", ".#####.", "...#..."),
        AUTUMN: (".#.#.#.", "..###..", "...#..."),
        TIDE: ("..##...", ".#...#.", "..###.."),
    }[f]
    if duet:
        pattern = [row + "........." + row for row in pattern]
    return pattern_deco(pattern, {"#": (f.trim, 2.85)}, f.name)


def legs(s, f, end, duet):
    el = []
    for x in (2.5, end - 1.5):
        if f == TIDE:
            x += 0.85 if x < 4 else -0.85
            # 两翼向外打开，银柱从脚座正中托住凳框。
            el.append(cube((x - 1, 0, 3.45), (x + 1, 0.65, 12.55), f.trim, s))
            el.append(cube((x - 0.87, 0.65, 3.9), (x + 0.87, 1.35, 12.1), f.shell, s))
            for sign in (-1, 1):
                el.append(rod((x, 1.1, 8 + sign * 1.4), (x, 7.1, 8 + sign * 3.6), 1.35, 1.06, f.shell, s))
            el.append(cube((x - 0.36, 1.35, 7.64), (x + 0.36, 7, 8.36), f.trim, s))
        else:
            for z in (4.5, 11.5):
                def column(r, lo, hi, mat):
                    el.append(cube((x - r, lo, z - r), (x + r, hi, z + r), mat, s, grain="y"))
                if f == NOCTURNE:
                    column(0.82, 0, 0.76, f.trim)
                    column(0.66, 0.76, 3.45, f.wood)
                    column(0.83, 3.45, 5.3, f.wood)
                    column(0.94, 5.3, 5.66, f.trim)
                else:
                    column(0.55, 0.65, 5.66, f.wood)
                    for lo, hi, r in ((0, 0.86, 0.94), (2.3, 3.85, 1.04), (3.62, 4.28, 0.84)):
                        el += kit.polygon_prism((x, z), r, lo, hi, f.shell, s)
                    column(0.77, 5.22, 5.66, f.trim)
                column(1.07, 5.66, 7, f.shell)
            if duet:
                el.append(rod((x, 1.75, 4.85), (x, 1.75, 11.15), 0.78, 0.8, f.wood, s))
    if duet:
        height = 1 if f == TIDE else 1.76
        start = 3.35 if f == TIDE else 2.5
        el.append(rod((start, height, 8), (end + 1 - start, height, 8), 0.56, 0.52, f.wood, s))
    return el


def elements(s, f, duet):
    end = 31 if duet else 15
    el = legs(s, f, end, duet)
    cloth = CLOTH[f]
    # 凳框、金属滚边、软垫依次内收，坐垫保持一整张。
    for z, face in ((4.45, "north"), (11.55, "south")):
        el.append(cube((3.57, 3.85, z - 0.43), (end - 2.57, 7, z + 0.43), f.wood, s,
                       faces={face: {"deco": apron(f, duet)}}, grain="x"))
    for x in (2.5, end - 1.5):
        el.append(cube((x - 0.81, 5.32, 5.57), (x + 0.81, 7, 10.43), f.wood, s))
    el.append(cube((1, 7, 3), (end, 7.92, 13), f.shell, s))
    el.append(cube((1.15, 7.92, 3.15), (end - 0.15, 8.31, 12.85), f.trim, s))
    el.append(cube((1.26, 8.31, 3.26), (end - 0.26, 9.53, 12.74), cloth, s))
    el.append(cube((1.75, 9.53, 4), (end - 0.75, BENCH_TOP, 12), cloth, s,
                   faces={"up": {"deco": upholstery(f)}}))
    return el


def build(out):
    for f in FINISHES:
        for duet in (False, True):
            name = bench_name(f, duet)
            sheet = out.sheet(name)
            el = kit.prune_hidden(elements(sheet, f, duet))
            out.block_model(name, el, [sheet], "block", particle=out.particle(f.shell))
            if duet:
                out.particle_only(name + "_part", sheet.texture)
            out.item_parent(name, name, kit.display(el))
