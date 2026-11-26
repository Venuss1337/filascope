"""Builds FilaScope's bundled Inter subsets.

Usage: python tools/subset_fonts.py <directory with Inter 4.1 static TTFs> <output directory>

The FilaMCUI text renderer uses FreeType without a shaping engine. This script
bakes the two OpenType behaviours FilaScope relies on into tables FreeType reads
directly: tabular figures are mapped into the character map, and GPOS pair
kerning is flattened into a legacy format 0 'kern' table.
"""
import pathlib
import sys

from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont, newTable
from fontTools.ttLib.tables._k_e_r_n import KernTable_format_0

FACES = {
    "Inter-Regular.ttf": "inter_regular.ttf",
    "Inter-Medium.ttf": "inter_medium.ttf",
    "Inter-SemiBold.ttf": "inter_semibold.ttf",
    "InterDisplay-Light.ttf": "inter_display_light.ttf",
    "InterDisplay-Regular.ttf": "inter_display_regular.ttf",
}

RANGES = [
    (0x20, 0x7E), (0xA0, 0x17F), (0x391, 0x3C9), (0x2007, 0x2007), (0x2009, 0x200A),
    (0x2010, 0x2027), (0x202F, 0x202F), (0x2030, 0x2030), (0x2032, 0x203A), (0x20AC, 0x20AC),
    (0x2122, 0x2122), (0x2190, 0x2195), (0x2212, 0x2212), (0x221E, 0x221E), (0x2248, 0x2248),
    (0x2260, 0x2260), (0x2264, 0x2265), (0x25A0, 0x25A1), (0x25B2, 0x25BC), (0x25CF, 0x25CF),
]
MAX_PAIRS = 10_000


def unicodes():
    return [cp for start, end in RANGES for cp in range(start, end + 1)]


def lookups(table, tag):
    indices = []
    for record in table.FeatureList.FeatureRecord:
        if record.FeatureTag == tag:
            indices.extend(i for i in record.Feature.LookupListIndex if i not in indices)
    for index in indices:
        lookup = table.LookupList.Lookup[index]
        subtables = []
        for subtable in lookup.SubTable:
            if lookup.LookupType in (7, 9):
                subtable = subtable.ExtSubTable
            subtables.append(subtable)
        yield subtables


def bake_tabular_figures(font):
    mapping = {}
    for subtables in lookups(font["GSUB"].table, "tnum"):
        for subtable in subtables:
            mapping.update(getattr(subtable, "mapping", {}) or {})
    for table in font["cmap"].tables:
        for codepoint in range(ord("0"), ord("9") + 1):
            glyph = table.cmap.get(codepoint)
            if glyph in mapping:
                table.cmap[codepoint] = mapping[glyph]


def pair_value(subtable, first, second):
    """Returns (applies, advance). Format 2 always applies once the first glyph is covered."""
    coverage = subtable.Coverage.glyphs
    if first not in coverage:
        return False, 0
    if subtable.Format == 1:
        pair_set = subtable.PairSet[coverage.index(first)]
        for record in pair_set.PairValueRecord:
            if record.SecondGlyph == second:
                value = record.Value1
                return True, getattr(value, "XAdvance", 0) or 0 if value else 0
        return False, 0
    class1 = subtable.ClassDef1.classDefs.get(first, 0)
    class2 = subtable.ClassDef2.classDefs.get(second, 0)
    value = subtable.Class1Record[class1].Class2Record[class2].Value1
    return True, (getattr(value, "XAdvance", 0) or 0) if value else 0


def flatten_kerning(font):
    glyphs = sorted(set(font.getBestCmap().values()))
    pairs = {}
    for subtables in lookups(font["GPOS"].table, "kern"):
        for first in glyphs:
            for second in glyphs:
                for subtable in subtables:
                    applies, advance = pair_value(subtable, first, second)
                    if applies:
                        if advance:
                            pairs[(first, second)] = pairs.get((first, second), 0) + advance
                        break
    pairs = {pair: value for pair, value in pairs.items() if value}
    total = len(pairs)
    if len(pairs) > MAX_PAIRS:
        ascii_glyphs = {glyph for codepoint, glyph in font.getBestCmap().items() if codepoint < 0x80}
        # Prefer pairs that occur in English interface text, then the largest adjustments.
        kept = sorted(pairs.items(), key=lambda item: (
            not (item[0][0] in ascii_glyphs and item[0][1] in ascii_glyphs), -abs(item[1])))[:MAX_PAIRS]
        pairs = dict(kept)
    kern = newTable("kern")
    kern.version = 0
    table = KernTable_format_0()
    table.version = 0
    table.coverage = 1
    table.kernTable = pairs
    kern.kernTables = [table]
    font["kern"] = kern
    return len(pairs), total


def build(source, target):
    font = TTFont(source)
    options = Options()
    options.layout_features = ["kern", "tnum"]
    options.name_IDs = ["*"]
    options.name_languages = ["*"]
    options.notdef_outline = True
    options.hinting = False
    subsetter = Subsetter(options)
    subsetter.populate(unicodes=unicodes())
    subsetter.subset(font)
    bake_tabular_figures(font)
    count, total = flatten_kerning(font)
    for tag in ("GSUB", "GPOS", "GDEF", "STAT"):
        if tag in font:
            del font[tag]
    font.save(target)
    print(f"{target.name}: {len(font.getGlyphOrder())} glyphs, {count} of {total} kerning pairs, {target.stat().st_size} bytes")


def main():
    source, output = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    output.mkdir(parents=True, exist_ok=True)
    for name, target in FACES.items():
        build(source / name, output / target)


if __name__ == "__main__":
    main()
