import pathlib
import sys
from fontTools.ttLib import TTCollection, TTFont
from fontTools import subset
from fontTools.varLib import instancer
OUT = pathlib.Path(__file__).resolve().parent.parent / "shared/src/commonMain/composeResources/font"
SRC = sys.argv[1]  # NotoSansCJK-VF.otf.ttc 2.004
coll = TTCollection(SRC)
idx = next(i for i, f in enumerate(coll.fonts) if f["name"].getDebugName(1) == "Noto Sans CJK JP")
print("JP index", idx, "axes", [(a.axisTag, a.minValue, a.maxValue) for a in coll.fonts[idx]["fvar"].axes])
codes = [int(x[2:], 16) for x in open("unicodes.txt").read().split(",")]
for name, wght in (("Regular", 400), ("Medium", 500), ("Bold", 700)):
    font = TTFont(SRC, fontNumber=idx)
    font = instancer.instantiateVariableFont(font, {"wght": wght}, inplace=False)
    opts = subset.Options()
    opts.layout_features = ["kern", "liga", "ccmp", "locl", "mark", "mkmk", "tnum", "pnum"]
    opts.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]
    opts.notdef_outline = True
    opts.hinting = False
    opts.drop_tables += ["DSIG", "vhea", "vmtx", "VORG", "BASE", "GSUB_vert"]
    sub = subset.Subsetter(opts)
    sub.populate(unicodes=codes)
    sub.subset(font)
    inst = font
    inst["name"].setName(f"Noto Sans CJK JP {name}", 4, 3, 1, 0x409)
    out = OUT / f"noto_sans_jp_{name.lower()}.otf"
    inst.save(out)
    print(out, wght)
