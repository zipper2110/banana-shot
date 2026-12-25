"""Pictures of the far tosses of the control window: for each time, the frames at -0.4, -0.2, 0, +0.2 s; a crop around
the saved far player (the box scaled from the lab picture size to the frame), with the box drawn and the wrist points.
Use: look_false2.py <id> <out name> t..."""
import json, sys, subprocess, os
from PIL import Image, ImageDraw
B = r'D:\bananashot-lab\ws\s5\a_pics'
FF = r'C:\w\banana-shot\.claude\worktrees\s5-speed-741909\target\native\windows-x64\ffmpeg\bin\ffmpeg.exe'
VIDEO = r'D:\PXL_20261015_1_Vika.mp4'
pid, name, ts = sys.argv[1], sys.argv[2], [float(x) for x in sys.argv[3:]]
j = json.load(open(f'{B}/control/{pid}.json')); people = j['people']; W0 = j['size'][0]
def entry(t): return min(people, key=lambda p: abs(p[0] - t))
rows = []
for t in ts:
    row = []
    for dt in (-0.4, -0.2, 0.0, 0.2):
        e = entry(t + dt)
        f = f'{B}/look/tmp.png'
        subprocess.run([FF, '-v', 'error', '-y', '-ss', f'{e[0]:.3f}', '-i', VIDEO, '-frames:v', '1', f], check=True)
        im = Image.open(f).convert('RGB'); k = im.width / W0; d = ImageDraw.Draw(im)
        read = {r[0]: r[1:] for r in e[3]}
        if e[5] < 0: row.append(Image.new('RGB', (300, 400), 'gray')); continue
        x1, y1, x2, y2 = [v * k for v in read[e[5]][:4]]; kp = read[e[5]][5:]
        for w in (9, 10):
            x, y, s = kp[3 * w] * k, kp[3 * w + 1] * k, kp[3 * w + 2]
            d.ellipse([x - 5, y - 5, x + 5, y + 5], outline=(255, 255, 0), width=2)
        d.rectangle([x1, y1, x2, y2], outline=(255, 0, 0), width=2)
        cx, cy, s = (x1 + x2) / 2, (y1 + y2) / 2, (y2 - y1) * 0.8
        row.append(im.crop((int(cx - s), int(cy - s), int(cx + s), int(cy + s))).resize((300, 300)))
    rows.append(row)
sheet = Image.new('RGB', (1200, 300 * len(rows)), 'white')
for r, row in enumerate(rows):
    for c, im in enumerate(row): sheet.paste(im, (300 * c, 300 * r))
os.remove(f'{B}/look/tmp.png')
sheet.save(f'{B}/look/{name}.png'); print(f'{B}/look/{name}.png')
