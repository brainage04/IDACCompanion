import json, pathlib, re, sys
root = pathlib.Path(__file__).resolve().parent.parent
cps = set(range(0x20, 0x7F)) | set(range(0xA0, 0x100))
cps |= set(range(0x3000, 0x3100))          # CJK punctuation, hiragana, katakana
cps |= set(range(0xFF01, 0xFF5F)) | {0xFF5E, 0x2014, 0x2013, 0x2026, 0x00B7, 0x00D7, 0x2192, 0x2190}
def add(text):
    for ch in text:
        if ord(ch) >= 0x20 and not (0xD800 <= ord(ch) <= 0xDFFF): cps.add(ord(ch))
for p in list((root / "data").rglob("*")) + list(root.glob("shared/src/**/*.kt")) + list(root.glob("shared/src/**/*.json")):
    if p.is_file() and p.suffix in (".json", ".kt", ".tsv"):
        add(p.read_text(encoding="utf-8", errors="ignore"))
blob = (root / "shared/src/commonMain/composeResources/files/catalog.bin").read_bytes()
add(blob.decode("utf-8", errors="ignore"))
# keep only printable text planes the font can have
keep = sorted(c for c in cps if c < 0x3000 or 0x3000 <= c <= 0x9FFF or 0xFF00 <= c <= 0xFFEF or c in (0x2014,0x2026))
pathlib.Path("unicodes.txt").write_text(",".join(f"U+{c:04X}" for c in keep))
print(len(keep), "codepoints;", sum(1 for c in keep if c >= 0x4E00 and c <= 0x9FFF), "han")
