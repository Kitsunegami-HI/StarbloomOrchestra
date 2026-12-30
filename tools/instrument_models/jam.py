"""八音盒与合奏音叉。黄铜滚筒朝左右，正面为北，盖内嵌星辰花和蔓叶。"""
import instrument_kit as kit
from instrument_kit import cube
from . import drums, winds
from .keyboards import pattern_deco, rod

PREVIEW = ["item/jam_tuning_fork", "block/jam_music_box", "block/jam_music_box_on"]


def clean(el):
    return winds.unfight(kit.prune_hidden(el))


def fork(s):
    """两个等长银叉齿、削肩、调音砝码、包皮握柄和花形尾锤。"""
    e = []
    for d in (-1, 1):
        x = 8 + 1.92*d
        e.append(cube((x-.47, 8.25, 7.52), (x+.47, 17.4, 8.48), "silver", s, tone=2.95))
        e.append(cube((x-.69, 15.7, 7.3), (x+.69, 16.65, 8.7), "gilt", s))
        e.append(rod((x, 8.35, 8), (8+.61*d, 7.02, 8), .94, .94, "silver", s))
    e += [cube((6.98, 6.6, 7.4), (9.02, 7.57, 8.6), "brass", s),
          cube((7.32, 1.3, 7.32), (8.68, 6.7, 8.68), "rosewood", s, grain="y"),
          cube((7.13, 5.45, 7.12), (8.87, 6.11, 8.88), "gilt", s),
          cube((7.11, 1.44, 7.09), (8.89, 2.06, 8.91), "brass", s),
          cube((6.84, .08, 6.84), (9.16, 1.46, 9.16), "gilt", s, faces={"north": "ivory"}),
          cube((7.54, 6.69, 7.16), (8.46, 7.52, 7.46), "velvet_navy", s)]
    return clean(e)


def box(s, playing):
    """掀盖展示簧梳和带针滚筒。播放时曲柄翻到上方，锁扣和星心同时亮起。"""
    e = []
    def part(a, b, mat, **kw):
        e.append(cube(a, b, mat, s, **kw))

    # 胡桃木箱身、双层镶边、四只包铜矮足。
    for x in (2.45, 13.55):
        for z in (3.05, 11.9):
            part((x-.82, 0, z-.82), (x+.82, .98, z+.82), "brass")
            part((x-.59, .09, z-.59), (x+.59, 1.24, z+.59), "ebony")
    part((1.06,.85,1.5), (14.94,1.45,13.55), "rosewood")
    part((1.22,1.42,1.68), (14.78,1.77,13.39), "gilt")
    part((1.41,1.75,1.85), (14.59,4.86,13.18), "walnut", grain="x", tone=2.55)
    part((1.19,4.68,1.65), (14.81,5.17,13.36), "rosewood", faces={"up": "gilt"})
    part((2.04,5.15,2.45), (13.96,5.31,12.57), "velvet_navy")
    for x in (1.76,14.24):
        part((x-.44,1.76,1.72), (x+.44,4.73,2.62), "brass")
        part((x-.29,1.67,12.64), (x+.29,4.81,13.3), "brass")
    part((6.61,2.5,1.38), (9.39,4.95,1.91), "gilt")
    part((7.38,2.97,1.15), (8.62,4.14,1.42), "ivory" if playing else "ebony")
    for x in (3.9,12.1):
        part((x-1.45,3.22,1.63), (x+1.45,3.48,1.92), "gilt")
    # 丝绒内盖。拼花用专门的十二像素字模，盖背另画深木纹。
    art = ["*....o.....*", "..o.oOo..*..", ".+.oOWOo..+.", "..+.oOo..+..", "...++o+++...", ".o..+.+...o."]
    flower = pattern_deco(art, {"*": ("ivory",3), "+": ("gilt",1.9), "o": ("gilt",3.4),
                               "O": ("ivory",2.7), "W": ("ivory",4) if playing else ("brass",2)}, "flower")
    part((1.24,5.05,12.36), (14.76,13.53,13.46), "walnut", grain="x")
    for x in (2.14, 13.86):
        part((x-.55,5.33,13.29), (x+.55,7.27,13.66), "brass")
        part((x-.22,6.63,13.6), (x+.22,7.04,13.78), "iron")
    part((2.88,8.89,13.38), (13.12,9.17,13.54), "gilt")
    part((7.23,8.32,13.36), (8.77,9.74,13.61), "gilt")
    part((7.58,8.67,13.55), (8.42,9.39,13.76), "velvet_navy")
    part((1.72,5.65,12.14), (14.28,13.08,12.44), "gilt")
    part((2.05,6.11,11.96), (13.95,12.68,12.22), "velvet_navy", faces={"north":{"deco":flower}})
    part((1.07,13.28,12.19), (14.93,13.84,13.55), "rosewood", faces={"up":"gilt"})
    part((7.15,13.56,11.93), (8.85,14.16,13.36), "brass")
    for x in (2.07,13.93):
        part((x-.85,5.18,11.7), (x+.85,5.99,12.81), "brass")
        e.append(rod((x,5.32,7.52), (x,8.61,12.14), .31,.33,"gilt",s))
        part((x-.32,8.28,11.59), (x+.32,8.93,12.07), "gilt")
    # 滚筒的铜皮、两圈端箍、偏置小针，簧片长短逐渐变化。
    part((2.9,6.34,7.46), (13.31,6.79,7.91), "steel")
    for x in (3.23,12.77):
        part((x-.43,5.23,6.54), (x+.43,7.14,8.9), "brass")
        part((x-.26,6.8,7.2), (x+.26,7.58,8.23), "gilt")
    e += drums.strips((6.64,7.7),1.19,4.17,11.83,"brass",s,sides=10,axis="x",tone=2.55)
    for x in (4.26,11.74):
        e += drums.strips((6.64,7.7),1.3,x-.3,x+.3,"gilt",s,sides=8,axis="x")
    for i in range(11):
        x = 4.93 + i*.61
        z = 7.1 + ((i*3 + int(playing)) % 5)*.28
        part((x-.11,7.6,z-.14), (x+.11,8.07,z+.14), "ivory")
        part((x-.22,5.43,3.42+i*.087), (x+.22,5.79,6.95), "silver", grain="z")
    part((3.81,5.27,3.74), (12.19,5.53,5.26), "ebony")
    part((3.92,5.76,4.31), (12.08,6.04,4.94), "gilt")
    for x in (4.21,11.79):
        part((x-.16,5.94,4.4), (x+.16,6.2,4.86), "iron")
    # 纸带卷轴、引纸舌与右侧折柄。
    part((3.75,5.77,10.19), (12.25,6.26,10.68), "rosewood")
    part((4.55,5.32,9.81), (11.45,6.71,11.21), "ivory", grain="x")
    part((4.82,5.37,8.59), (11.18,5.59,9.87), "ivory")
    for x in (4.23,11.77):
        part((x-.22,5.25,9.68), (x+.22,6.86,11.3), "copper")
    dy = 1.98 if playing else -1.98
    part((14.45,2.82,6.91), (15.48,3.59,7.68), "brass")
    e.append(rod((15.24,3.2,7.3), (15.24,3.2+dy,8.43), .32,.39,"gilt",s))
    part((15.05,2.85+dy,8.13), (15.99,3.55+dy,8.81), "rosewood")
    return clean(e)


def build(out):
    name = "jam_tuning_fork"
    s = out.sheet(name)
    el = fork(s)
    out.item_model(name, el, [s], "tool", kit.display(el, gui_rot=(14, 202, -35), gui=15.6, third=12, first=12))
    name = "jam_music_box"
    s = out.sheet(name)
    for playing in (False, True):
        el = box(s, playing)
        out.block_model(name + ("_on" if playing else ""), el, [s], "block", particle=out.particle("walnut"))
        if not playing:
            out.item_parent(name, name, kit.display(el, gui_rot=(26, 216, 0)))
