"""T3 long window: the picture at the toss of each new false find of the court rule (ON 0.40 and 0.50).
Green: the far player of the court rule (t3/small) with its wrists; red: the far player of the rule of the middle
(a_pics/base10). The boxes are in the lab picture size (1920 px), scaled to the frame. Reads only; writes t3/look."""
import json, os, subprocess
from PIL import Image, ImageDraw

T = r'D:\bananashot-lab\ws\s5\t3'
B = r'D:\bananashot-lab\ws\s5\a_pics'
FF = r'C:\w\banana-shot\.claude\worktrees\s5-speed-741909\target\native\windows-x64\ffmpeg\bin\ffmpeg.exe'
VIDEO = r'D:\PXL_20261015_1_Vika.mp4'
SERVES = [t + 0.63 for t in (2743.0, 2764.5, 2783.7, 2970.5, 2975.0, 2982.3)]  # toss times + 0.63: the picture is at the toss
new = json.load(open(f'{T}/court_m1015/w-m1015-07.json'))
old = json.load(open(f'{B}/base10/w-m1015-07.json'))
W0 = new['size'][0]
os.makedirs(f'{T}/look', exist_ok=True)


def entry(j, t): return min((p for p in j['people'] if len(p) > 3), key=lambda p: abs(p[0] - t))


def far(e):
    read = {r[0]: r[1:] for r in e[3]}
    return read.get(e[5])


out = []
for s in SERVES:
    en = entry(new, s - 0.63)
    eo = entry(old, en[0])
    f = f'{T}/look/tmp.png'
    subprocess.run([FF, '-v', 'error', '-y', '-ss', f'{en[0]:.3f}', '-i', VIDEO, '-frames:v', '1', f], check=True)
    im = Image.open(f).convert('RGB'); k = im.width / W0; d = ImageDraw.Draw(im)
    for q, col in ((far(eo), (255, 0, 0)), (far(en), (0, 255, 0))):
        if not q: continue
        x1, y1, x2, y2 = [v * k for v in q[:4]]
        d.rectangle([x1, y1, x2, y2], outline=col, width=3)
        if col == (0, 255, 0):
            kp = q[5:]
            for w in (9, 10):
                x, y = kp[3 * w] * k, kp[3 * w + 1] * k
                d.ellipse([x - 6, y - 6, x + 6, y + 6], outline=(255, 255, 0), width=3)
    crop = im.crop((int(700 * k), int(280 * k), int(1260 * k), int(560 * k)))
    name = f"{T}/look/false_{int(s // 60)}m{s % 60:04.1f}s.png"
    crop.save(name); out.append(name)
    print(name, 'picture', round(en[0], 2), 'old pick', [round(v) for v in far(eo)[:4]] if far(eo) else None, 'new pick', [round(v) for v in far(en)[:4]] if far(en) else None)
os.remove(f'{T}/look/tmp.png')
