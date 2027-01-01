"""Subset + rename open-licensed fonts, with metrics centred on cap height so text sits centred everywhere."""
import sys
from fontTools.ttLib import TTFont
from fontTools import subset
from fontTools.pens.boundsPen import BoundsPen
S=sys.argv[1]
L=[("condensed","barlow-condensed",600),("poster","big-shoulders-display",800),("geometric","outfit",500),("rounded","fredoka",600),("serif","playfair-display",600),
   ("slab","zilla-slab",600),("tech","oxanium",600),("mono","jetbrains-mono",600),("stencil","saira-stencil-one",400),("pixel","silkscreen",400),("gothic","pirata-one",400),("comic","bangers",400),("neon","tilt-neon",400),("terminal","vt323",400),("deco","limelight",400),("retro","audiowide",400),("brush","caveat-brush",400),("roman","cinzel",600),("segment","dseg",700)]
chars="".join(map(chr,range(32,127)))+"°–—·’éÉñüöä"
for out,pkg,w in L:
    f=TTFont(f"{S}/../dseg/fonts/DSEG14-Classic/DSEG14Classic-Bold.ttf" if pkg=="dseg" else f"{S}/{pkg}/files/{pkg}-latin-{w}-normal.woff2"); f.flavor=None
    o=subset.Options(); o.layout_features=['kern']; o.name_IDs=['*']; o.notdef_outline=True
    s=subset.Subsetter(o); s.populate(text=chars); s.subset(f)
    gs=f.getGlyphSet(); b=BoundsPen(gs); gs[f.getBestCmap()[ord('H')]].draw(b); cap=int(b.bounds[3]); u=f['head'].unitsPerEm; pad=int(u*.24)
    f['hhea'].ascent=f['OS/2'].sTypoAscender=f['OS/2'].usWinAscent=cap+pad; f['hhea'].descent=f['OS/2'].sTypoDescender=-pad; f['OS/2'].usWinDescent=pad
    f['hhea'].lineGap=f['OS/2'].sTypoLineGap=0
    n="Slipring "+out.capitalize()
    for r in f['name'].names:
        if r.nameID in(1,3,4,6,16): r.string=n if r.nameID!=6 else n.replace(' ','')
    if out=="rounded":                       # outlined digits must not show their inner seams
        from fontTools.ttLib.removeOverlaps import removeOverlaps; removeOverlaps(f)
    f.save(f"web/fonts/{out}.ttf"); print(out,round(cap/u,3))
