"""Applies the name, colour and icon chosen in the admin panel (read from info.json) before the APK is built."""
import base64, io, json, os, re, shutil

try:
    info = json.load(open('info.json'))
except Exception:
    info = {}

name = re.sub(r'[\r\n]', '', str(info.get('appName') or '')).strip()[:40]
if name and os.environ.get('GITHUB_ENV'):
    with open(os.environ['GITHUB_ENV'], 'a') as f:
        f.write(f'APP_NAME={name}\n')

accent = str(info.get('accent') or '')
if re.fullmatch(r'#[0-9a-fA-F]{6}', accent):
    p = 'app/src/main/res/values/styles.xml'
    s = open(p).read()
    open(p, 'w').write(re.sub(r'(<color name="brand">)#[0-9A-Fa-f]{6}', r'\g<1>' + accent, s))

m = re.fullmatch(r'data:image/(?:png|jpeg|webp);base64,([A-Za-z0-9+/=]+)', str(info.get('icon') or ''))
if m:
    from PIL import Image
    img = Image.open(io.BytesIO(base64.b64decode(m.group(1)))).convert('RGBA')
    side = min(img.size)
    img = img.crop(((img.width - side) // 2, (img.height - side) // 2, (img.width + side) // 2, (img.height + side) // 2))
    transparent = img.getchannel('A').getextrema()[0] < 250
    canvas = Image.new('RGBA', (432, 432), (0, 0, 0, 0))
    if transparent:  # keep the artwork inside the safe zone of the round/squircle mask
        small = img.resize((288, 288), Image.LANCZOS)
        canvas.paste(small, (72, 72), small)
    else:            # a full square picture fills the whole icon
        canvas = img.resize((432, 432), Image.LANCZOS)
    os.makedirs('app/src/main/res/drawable-nodpi', exist_ok=True)
    canvas.save('app/src/main/res/drawable-nodpi/ic_fg.png')
    if os.path.exists('app/src/main/res/drawable/ic_fg.xml'):
        os.remove('app/src/main/res/drawable/ic_fg.xml')
    print('custom icon applied')
print('branding done:', name or '(default name)')
