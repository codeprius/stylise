# Draws what the watch app needs before the first face arrives: its first tile look and the pictures in the watch's tile picker.
# Needs: pip install playwright && playwright install chromium. Run from the project folder after changing web/tiles.js.
import base64, functools, http.server, os, threading
from playwright.sync_api import sync_playwright
here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
quiet = type('Quiet', (http.server.SimpleHTTPRequestHandler,), {'log_message': lambda *a: None})
server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), functools.partial(quiet, directory=os.path.join(here, 'web')))
threading.Thread(target=server.serve_forever, daemon=True).start()
with sync_playwright() as p:
    browser = p.chromium.launch()
    page = browser.new_page()
    page.goto(f'http://127.0.0.1:{server.server_port}/LICENCES.txt')
    for name in ('engine', 'extras', 'apk', 'tiles'):
        page.add_script_tag(url=f'/{name}.js')
    made = page.evaluate('''async () => {
        await loadFonts('/'); const pic = new Image(); pic.src = '/samples/ridges.jpg'; await pic.decode();
        const c = canvas(N); placePhoto(c.getContext('2d'), pic, { zoom: 1, x: 0, y: 0 }, C, C, C); const a = analyse(c);
        const look = tileLook(buildFace('pulse', { a, palette: paletteFrom(a), look: 'soft' }), pic), shots = {};
        look.name = 'Stylise';
        for (const k in TILES) { const s = tileShot(look, k, { ...FILL, goal: '9,000' }), o = canvas(400), g = o.getContext('2d'); g.beginPath(); g.arc(200, 200, 200, 0, 7); g.clip(); g.drawImage(s, 0, 0, 400, 400); shots[k] = urlOf(await webp(o, .85)); }
        return { shots, json: JSON.stringify({ v: 1, goal: 6000, cell: CELL, across: ACROSS, sheet: SHEET, looks: [await tileParcel(look)] }) };
    }''')
    browser.close()
main = os.path.join(here, 'app/wear/src/main')
os.makedirs(f'{main}/assets', exist_ok=True)
os.makedirs(f'{main}/res/drawable-nodpi', exist_ok=True)
open(f'{main}/assets/tiles.json', 'w').write(made['json'])
for name, data in made['shots'].items():
    open(f'{main}/res/drawable-nodpi/tile_{name}.webp', 'wb').write(base64.b64decode(data.split(',')[1]))
print('ok')
