"""Makes the template's empty image slots and the words of the watch's Customise screen."""
import os
from PIL import Image
from xml.sax.saxutils import escape
os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')); D = 'template/res/drawable-nodpi/'
FACES, IMAGES = 8, 360                                        # MOST in engine.js, SLOTS in apk.js
blank = Image.new('RGBA', (2, 2))
for i in range(FACES):
    blank.save(D + f'bg{i}.webp', lossless=True);
    for k in ('aod', 'fg'): blank.save(D + f'{k}{i}.webp', lossless=True)
for i in range(IMAGES): blank.save(D + f'img{i}.webp', lossless=True)
blank.save(D + 'preview.webp', lossless=True); blank.save(D + 'blank.webp', lossless=True)          # unused slots all share 'blank'
SHADES = ('Original', 'Gold', 'Coral', 'Mint', 'Sky', 'Violet', 'White')
W = {'app_name': 'My Stylise', 'cfg_face': 'Face', 'cfg_colour': 'Colour', 'cfg_backdrop': 'Background', 'cfg_sweep': 'Second hand', 'cfg_readings': 'Readings'}
W |= {f'face_{i}': f'~name{i}~' for i in range(FACES)} | {f'colour_{i}': n for i, n in enumerate(SHADES)} | {f'back_{i}': n for i, n in enumerate(('Original', 'Softer', 'Faint', 'Off'))}
open('template/res/values/strings.xml', 'w').write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + ''.join(f'  <string name="{k}">{escape(v)}</string>\n' for k, v in W.items()) + '</resources>\n')

# The fonts travel with the app in web/fonts; the template only needs their names, each a tiny font with a single letter
import glob
from fontTools import subset
from fontTools.ttLib import TTFont
for f in ['blank'] + [os.path.basename(p)[:-4] for p in glob.glob('web/fonts/*.ttf')]:
    t = TTFont('web/fonts/mono.ttf'); o = subset.Options(); o.layout_features = []; o.hinting = False; o.name_IDs = [1, 2, 4, 6]; s = subset.Subsetter(o); s.populate(text='0'); s.subset(t); t.save(f'template/res/font/{f}.ttf')
