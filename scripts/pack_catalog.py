#!/usr/bin/env python3
"""Pack data/const.json and data/names.json into the offline catalog.

Output: shared/src/commonMain/composeResources/files/catalog.bin and names.json (a copy of data/names.json)
        data/normalize-golden.tsv (input TAB normalized, read by the Kotlin tests)

Every searchable text field of an entry (Japanese and romanized names, maker,
class, route, direction, weather, characters, colours, soundtrack credits) goes
into the entry's pre-normalized haystack. Course length, difficulty and section
lengths stay numeric fields and are not searched. Binary layout is documented
in Catalog.kt.
"""
from __future__ import annotations

import argparse
import json
import re
import struct
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MAGIC = 0x49444143
FORMAT = 1

KIND_COURSE, KIND_CAR, KIND_MUSIC = 0, 1, 2
CLASS_BIT = {"DH": 1, "AR": 2, "HC": 4}
CLASS_OF_STYLE = {0: "DH", 1: "AR", 2: "HC"}

# String field keys (u8 key, u16 pool index). Kept in step with CatalogFormat.kt.
F_TITLE, F_TITLE_JA, F_HAYSTACK, F_MAKER, F_DRIVE, F_TRANSMISSION, F_BASE_STYLE = 1, 2, 3, 4, 5, 6, 7
F_CHARACTERS_JA, F_CHARACTERS_EN, F_COLORS, F_LOCATION_EN, F_WEATHER, F_DIRECTION = 8, 9, 10, 11, 12, 13
F_DESCRIPTION, F_ARTIST, F_LYRICIST, F_COMPOSER, F_VERSION, F_SECTIONS, F_STYLE_IDS = 14, 15, 16, 17, 18, 19, 20
F_COLOR_HEX, F_TITLE_NORM = 21, 22
# Int field keys (u8 key, i32 value).
I_LENGTH_M, I_DIFFICULTY, I_ORDER, I_OPPOSITE_COURSE = 1, 2, 3, 4

# Characters a line reader may split on; replaced by spaces in the golden file, which normalization treats the same.
LINE_BREAKS = re.compile(r"[\t\r\n\v\f\x1c-\x1e\x85\u2028\u2029]")
COURSE_NAME = re.compile(r"^(?P<loc>[^（／]+)(?:（(?P<wx>[^）]+)）)?／(?P<dir>.+)$")


def normalize(text: str) -> str:
    """NFKC, lower case, katakana folded to hiragana, middle dots as spaces, whitespace collapsed."""
    text = unicodedata.normalize("NFKC", text).lower()
    out = []
    for ch in text:
        code = ord(ch)
        if 0x30A1 <= code <= 0x30F6:
            ch = chr(code - 0x60)
        elif ch == "・":
            ch = " "
        out.append(ch)
    return " ".join("".join(out).split())


def collapse(text: str) -> str:
    return " ".join(text.split())


class Pool:
    def __init__(self) -> None:
        self.items: list[str] = [""]
        self.index: dict[str, int] = {"": 0}

    def add(self, text: str) -> int:
        found = self.index.get(text)
        if found is None:
            found = len(self.items)
            self.items.append(text)
            self.index[text] = found
        return found


def build_entries(const: dict, names: dict) -> tuple[list[dict], dict[int, str]]:
    versions = {v["id"]: v["version_name"] for v in const["release_version"]}
    view = {v["course_name"]: v for v in const["view_course"]}
    entries: list[dict] = []

    wx_names = names["weather"]
    for course in sorted(const["course"], key=lambda c: (c["order_no"], c["course_id"])):
        m = COURSE_NAME.match(course["course_name"])
        if not m:
            raise SystemExit(f"unparsable course name: {course['course_name']!r}")
        loc, wx, direction = m["loc"], m["wx"] or "", m["dir"]
        loc_n, dir_n, wx_n = names["locations"][loc], names["directions"][direction], wx_names[wx]
        cls = course["route_style_name"]
        info = view.get(loc if not wx else f"{loc}（{wx}）")
        if info is None:
            raise SystemExit(f"no view_course row for {loc}/{wx}")
        pair = [r for r in info["route"] if r != course["course_id"]]
        base = names["baseStyles"][info["base_style_name"]]
        title = f"{loc_n['en']}" + (f" ({wx_n['en']})" if wx else "") + f" – {dir_n['en']}"
        hay = [
            course["course_name"], loc, wx, direction, loc_n["en"], loc_n["romaji"], wx_n["en"], wx_n["romaji"],
            dir_n["en"], dir_n["romaji"], cls, names["classes"][cls], info["base_style_name"], base["en"], base["romaji"],
            info["text"], versions[info["release_version"]], title,
            wx_n["ja"] if "ja" in wx_n else wx, names["classesJa"][cls], names["courseDescriptions"][collapse(info["text"])] if info["text"] else "",
        ]
        entries.append({
            "kind": KIND_COURSE, "id": course["course_id"], "mask": CLASS_BIT[cls],
            "str": {
                F_TITLE: title, F_TITLE_JA: course["course_name"], F_LOCATION_EN: loc_n["en"], F_WEATHER: wx_n["en"],
                F_DIRECTION: dir_n["en"], F_BASE_STYLE: base["en"], F_DESCRIPTION: collapse(info["text"]),
                F_VERSION: versions[info["release_version"]],
                F_SECTIONS: ",".join(str(s) for s in info["section"]),
            },
            "int": {I_LENGTH_M: info["full_length"], I_DIFFICULTY: info["difficulty_no"], I_ORDER: len(entries),
                    I_OPPOSITE_COURSE: pair[0] if pair else -1},
            "hay": hay,
        })

    style_class = {s["style_car_id"]: s["route_style_name"] for s in const["style"]}
    for car in sorted(const["car"], key=lambda c: (c["order_no"], c["car_id"])):
        classes = sorted({style_class[s] for s in car["style_car_id"]}, key=lambda c: CLASS_BIT[c])
        for s in car["style_car_id"]:
            if CLASS_OF_STYLE[s >> 16] != style_class[s]:
                raise SystemExit(f"style id {s} does not match class {style_class[s]}")
        mask = 0
        for c in classes:
            mask |= CLASS_BIT[c]
        name = collapse(car["car_name"])
        maker_en = names["makers"][car["maker_name"]]
        drive = names["driveSystems"][car["drive_system_name"]]
        trans = names["transmissions"][car["transmissions_name"]]
        base = names["baseStyles"][car["base_style_name"]]
        chars_ja = [collapse(c) for c in car["character_name"]]
        chars_en = [names["characters"][c.replace(" ", "").replace("\u3000", "")] for c in car["character_name"]]
        colors = [c["name"] for c in car["color"]]
        hay = [
            name, car["maker_name"], maker_en, car["drive_system_name"], drive, car["transmissions_name"], trans,
            car["base_style_name"], base["en"], base["romaji"], *chars_ja, *chars_en, *colors,
            names["makersJa"][car["maker_name"]], names["driveSystemsJa"][car["drive_system_name"]],
            *classes, *(names["classes"][c] for c in classes), *(names["classesJa"][c] for c in classes), versions[car["release_version"]], car["text"],
        ]
        entries.append({
            "kind": KIND_CAR, "id": car["car_id"], "mask": mask,
            "str": {
                F_TITLE: name, F_MAKER: maker_en, F_DRIVE: car["drive_system_name"], F_TRANSMISSION: trans,
                F_BASE_STYLE: base["en"], F_CHARACTERS_JA: "、".join(chars_ja), F_CHARACTERS_EN: ", ".join(chars_en),
                F_COLORS: "、".join(colors), F_COLOR_HEX: ",".join(c["hex"] for c in car["color"]),
                F_VERSION: versions[car["release_version"]], F_DESCRIPTION: collapse(car["text"]),
                F_STYLE_IDS: ",".join(str(s) for s in sorted(car["style_car_id"])),
            },
            "int": {I_ORDER: len(entries)},
            "hay": hay,
        })

    for track in sorted(const["music"], key=lambda t: t["order_no"]):
        title = collapse(track["music_name"])
        entries.append({
            "kind": KIND_MUSIC, "id": track["order_no"], "mask": 0,
            "str": {
                F_TITLE: title, F_ARTIST: collapse(track["artist_name"]), F_LYRICIST: collapse(track["lyricist_name"]),
                F_COMPOSER: collapse(track["composer_name"]),
            },
            "int": {I_ORDER: len(entries)},
            "hay": [title, track["artist_name"], track["lyricist_name"], track["composer_name"]],
        })
    return entries, versions


def u8(v: int) -> bytes:
    return struct.pack(">B", v)


def u16(v: int) -> bytes:
    return struct.pack(">H", v)


def pack(const: dict, names: dict) -> tuple[bytes, list[str]]:
    entries, _ = build_entries(const, names)
    pool = Pool()
    body = bytearray()
    body += u16(len(entries))
    normalized_samples: list[str] = []
    for e in entries:
        haystack = " ".join(dict.fromkeys(t for t in (normalize(h) for h in e["hay"]) if t))
        fields = dict(e["str"])
        fields[F_HAYSTACK] = haystack
        fields[F_TITLE_NORM] = " ".join(dict.fromkeys(t for t in (normalize(e["str"][k]) for k in (F_TITLE, F_TITLE_JA) if k in e["str"]) if t))
        normalized_samples.extend(e["hay"])
        body += u8(e["kind"]) + struct.pack(">i", e["id"]) + u8(e["mask"])
        body += u8(len(fields))
        for key in sorted(fields):
            body += u8(key) + u16(pool.add(fields[key]))
        body += u8(len(e["int"]))
        for key in sorted(e["int"]):
            body += u8(key) + struct.pack(">i", e["int"][key])
    head = bytearray(struct.pack(">IHH", MAGIC, FORMAT, const["current_version"]))
    if len(pool.items) > 0xFFFF:
        raise SystemExit("string pool overflow")
    head += u16(len(pool.items))
    for s in pool.items:
        raw = s.encode("utf-8")
        if len(raw) > 0xFFFF:
            raise SystemExit("string too long")
        head += u16(len(raw)) + raw
    return bytes(head + body), normalized_samples


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--const", type=Path, default=ROOT / "data/const.json")
    ap.add_argument("--names", type=Path, default=ROOT / "data/names.json")
    ap.add_argument("--out", type=Path, default=ROOT / "shared/src/commonMain/composeResources/files/catalog.bin")
    ap.add_argument("--golden", type=Path, default=ROOT / "data/normalize-golden.tsv")
    ap.add_argument("--names-out", type=Path, default=ROOT / "shared/src/commonMain/composeResources/files/names.json")
    args = ap.parse_args()
    const = json.loads(args.const.read_text(encoding="utf-8"))
    names = json.loads(args.names.read_text(encoding="utf-8"))
    blob, samples = pack(const, names)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_bytes(blob)
    args.names_out.write_bytes(args.names.read_bytes())
    golden = sorted({s for s in samples if s.strip()})
    args.golden.write_text("".join(f"{LINE_BREAKS.sub(' ', s)}\t{normalize(s)}\n" for s in golden), encoding="utf-8")
    print(f"catalog.bin {len(blob)} bytes, {len(golden)} golden normalization rows")


if __name__ == "__main__":
    main()
