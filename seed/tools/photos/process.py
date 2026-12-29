"""raw/*.png|jpg → out/<name>.webp 800x600 (центр-кроп 4:3) + sheet.jpg (контактный лист для проверки)."""
import sys, pathlib
from PIL import Image, ImageOps, ImageDraw
raw, out = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]); out.mkdir(exist_ok=True)
thumbs = []
for f in sorted(list(raw.glob('*.png')) + list(raw.glob('*.jpg')) + list(raw.glob('*.webp'))):
    im = ImageOps.fit(Image.open(f).convert('RGB'), (800, 600), Image.LANCZOS)
    dst = out / (f.stem + '.webp'); im.save(dst, 'WEBP', quality=78, method=6)
    t = im.resize((320, 240)); ImageDraw.Draw(t).text((6, 6), f.stem, fill='white'); thumbs.append(t)
cols = 4; rows = (len(thumbs) + cols - 1) // cols
sheet = Image.new('RGB', (cols * 320, rows * 240), 'black')
for i, t in enumerate(thumbs): sheet.paste(t, ((i % cols) * 320, (i // cols) * 240))
sheet.save(sys.argv[3], quality=80)
print(len(thumbs), sum((out / (p.stem + '.webp')).stat().st_size for p in raw.iterdir()) // 1024, 'KB')
