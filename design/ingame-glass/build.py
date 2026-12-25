"""Builds velo-glass.html: one self-contained design prototype (design only, not game code)."""
import base64, io, json, pathlib
from PIL import Image

W = pathlib.Path(__file__).resolve().parents[2]
A = W / 'design/launcher-redesign/assets'
R = W / 'src/client/resources/assets/velo-client'
P = W / 'launcher-rs/velo-ui/assets/places'
V = W / 'launcher-rs/velo-app/assets/versions'
PETS = W / 'server/cosmetics-seed/pets'

def uri(data, mime):
    return 'data:%s;base64,%s' % (mime, base64.b64encode(data).decode())

def img(path, width=None, q=84, scale=None):
    i = Image.open(path)
    alpha = i.mode in ('RGBA', 'LA', 'P')
    i = i.convert('RGBA' if alpha else 'RGB')
    if scale:
        i = i.resize((i.width * scale, i.height * scale), Image.NEAREST)
    if width and i.width > width:
        i = i.resize((width, round(i.height * width / i.width)), Image.LANCZOS)
    b = io.BytesIO()
    if scale:
        i.save(b, 'PNG', optimize=True); return uri(b.getvalue(), 'image/png')
    i.save(b, 'WEBP', quality=q, method=5); return uri(b.getvalue(), 'image/webp')

imgs = {}
for n in ['cherry', 'snow', 'reef', 'end', 'nether', 'trial']:
    imgs['bg_' + n] = img(P / (n + '.jpg'), 1920)
for i, f in enumerate(sorted(V.glob('*.jpg'))[:8]):
    imgs['w%d' % i] = img(f, 640)
imgs['logo'] = img(R / 'textures/icon/logo.png', 160)
imgs['skin'] = img(A / 'skin_velo.png', scale=12)
imgs['head'] = img(A / 'head_velo.png', scale=8)
for n in ['ender', 'duck', 'pink', 'white', 'flannel', 'ghost']:
    imgs['h_' + n] = img(A / ('skin_%s.png' % n), scale=12)
for n in ['pouch', 'crate', 'chest', 'vault']:
    imgs['pack_' + n] = img(A / ('pack_%s_px.png' % n), scale=2)
imgs['coin'] = img(A / 'coin.webp', 64)
for n in ['koi_pond', 'velo_neon', 'heaven', 'eclipse', 'glacier', 'kintsugi', 'supernova', 'wildfire']:
    imgs['cl_' + n] = img(A / ('cloak_%s.webp' % n))
for n in ['phoenix', 'frost', 'angelic', 'raven']:
    imgs['wg_' + n] = img(A / ('wings_%s.webp' % n))
for n in ['galaxy', 'sakura', 'storm', 'koi']:
    imgs['au_' + n] = img(A / ('aura_%s.webp' % n))
for n in ['katana', 'blackhole']:
    imgs['ki_' + n] = img(A / ('kill_%s.webp' % n))
for n in ['capybara', 'bee', 'bunny', 'bone']:
    imgs['pet_' + n] = img(PETS / (n + '_preview.jpg'), 360)
for n in ['luckysmp', 'mythicempire', 'smtiers']:
    imgs['s_' + n] = img(A / ('srv_%s_icon.webp' % n), 128)
    imgs['sh_' + n] = img(A / ('srv_%s_hero.webp' % n), 900)
for n in ['sodium', 'iris', 'lithium', 'bsl-shaders', 'faithful-32x', 'complementary-reimagined', 'fresh-animations', 'xaeros-minimap']:
    imgs['m_' + n] = img(A / ('mod_%s.webp' % n), 96)

fonts = ''.join(
    "@font-face{font-family:'%s';font-weight:%d;src:url(%s)}" % (fam, wt, uri((R / 'font' / f).read_bytes(), 'font/ttf'))
    for fam, wt, f in [('Gab', 800, 'gabarito_extrabold.ttf'), ('On', 500, 'onest_medium.ttf'), ('On', 600, 'onest_semibold.ttf')])

here = pathlib.Path(__file__).parent
html = (here / 'app.html').read_text()
html = (html.replace('/*FONTS*/', fonts).replace('/*CSS*/', (here / 'app.css').read_text())
        .replace('/*IMG*/{}', json.dumps(imgs)).replace('/*JS*/', (here / 'app.js').read_text()))
out = here / 'velo-glass.html'  # open in a browser; not committed
out.write_text(html)
print(out, len(html) // 1024, 'KB')
