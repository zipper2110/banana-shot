"""Picture test, step A (plan version 3): the blocks in order. check-<m>: the lab 1/s + 4/s on the missed-point pieces
of part B (normal lock), then check.py (a difference stops the loop). A2-<m>: the app of today on the label windows (quick
1/s, close 4/s and 10/s; TIME lock). A1-<m>: the baseline at 10/s on the label windows, all people saved, one file for
each window (normal lock), then the tosses (no model). A3: the baseline on each frame near the serves (normal lock).
A STOP file (D:/bananashot-lab/ws/s5/a_arm/STOP) stops the loop before the next block. Done files are skipped.
Version 4 (2026-12-25): first the second m1116 pair of the deep speed check (speed-old, speed-s12: the app deep search
old and with the 2 speed-ups, ws/s5/a_speed); last step B: the quick looks 2/s and 4/s with the close looks 4/s and
10/s (TIME lock). Use: loop_a.py [first block]"""
import json, os, subprocess, sys, time, glob, threading, re
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_pics')
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
import run
from loop import load, c_free_gb
B = r'D:\bananashot-lab\ws\s5\a_pics'
PY = r'D:\bananashot-lab\venv\Scripts\python.exe'
MGR = r'C:\w\banana-shot\.claude\worktrees\mgr-docs\tools\auto-analysis'
STOP = r'D:\bananashot-lab\ws\s5\a_arm\STOP'
MIDS = ('m1015', 'm1020', 'm1021', 'm1030')
MISS = ('m1015', 'm1016', 'm1021', 'm1030', 'm1220')
SPEED = r'D:\bananashot-lab\ws\s5\a_speed'
BLOCKS = [('speed-old', True, 13), ('speed-s12', True, 12)] + [('check-' + m, False, 3) for m in MISS] + [('A2-' + m, True, 10) for m in MIDS] + [('A1-' + m, False, 31) for m in MIDS] + [('A3', False, 45)] + [('B-' + m, True, 16) for m in MIDS]


def status(text):
    line = time.strftime('%Y-%m-%d %H:%M:%S') + ' ' + text
    open(os.path.join(B, 'status.txt'), 'a', encoding='utf-8').write(line + '\n')
    print(line, flush=True)
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'now', '--who', 'S5', '--text', 'picture test: ' + text[:150]])


def pieces(jf):
    return [p['id'] for p in json.load(open(jf))['pieces']]


def done(name):
    kind, _, m = name.partition('-')
    if kind == 'speed': return os.path.exists(f'{SPEED}/full_m1116_{m}_2.json')
    if kind == 'B': return all(os.path.exists(f'{B}/b/{p}.json') for p in pieces(f'{B}/jobs_{m}.json'))
    if kind == 'check': return all(os.path.exists(f'{B}/check/{p}.json') for p in pieces(f'{B}/jobs_miss_{m}.json'))
    if kind == 'A2': return all(os.path.exists(f'{B}/a2/{p}.json') for p in pieces(f'{B}/jobs_{m}.json'))
    if kind == 'A1': return all(os.path.exists(f'{B}/base10/{p}_toss.json') for p in pieces(f'{B}/jobs_{m}.json'))
    return all(os.path.exists(f'{B}/base0/{p}_toss.json') for m in MIDS if os.path.exists(f'{B}/jobs_a3_{m}.json') for p in pieces(f'{B}/jobs_a3_{m}.json')) \
        and all(os.path.exists(f'{B}/jobs_a3_{m}.json') for m in MIDS)


def one(name):
    log = os.path.join(B, 'logs', name + '.log')
    os.makedirs(os.path.dirname(log), exist_ok=True)
    status(f'{name}: lock taken; at the start: {load()}')
    def sample():
        while True:
            time.sleep(120)
            x = load()
            peak = any(float(v) >= 10.0 for v in re.findall(r' ([0-9.]+)%', x.split('top:')[1].split(';')[0])) if 'top:' in x else False
            open(os.path.join(B, 'logs', name + '_load.txt'), 'a').write(time.strftime('%H:%M:%S ') + ('PEAK ' if peak else '') + x + '\n')
    threading.Thread(target=sample, daemon=True).start()
    kind, _, m = name.partition('-')
    if kind == 'speed':
        sys.path.insert(0, SPEED)
        import importlib.util
        spec = importlib.util.spec_from_file_location('speedrun', SPEED + r'\run.py'); sr = importlib.util.module_from_spec(spec); spec.loader.exec_module(sr)
        return sr.java(m, 'DeepSpeedCheckMain', sr.N, r'D:\bananashot-lab\ws\s5\a_base\ctx_m1116.json', f'{SPEED}\\full_m1116_{m}_2.json', log=f'{SPEED}\\full_m1116_{m}_2.log')
    if kind == 'B': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_{m}.json', f'{B}\\b', '2,4', log=log)
    if kind == 'check': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_miss_{m}.json', f'{B}\\check', '1', log=log)
    if kind == 'A2': return run.java('DeepPictureLabMain', 'pics', run.N, f'{B}\\jobs_{m}.json', f'{B}\\a2', '1', log=log)
    if kind == 'A1':
        rc = run.java('DeepPictureLabMain', 'base', run.N, f'{B}\\jobs_{m}.json', f'{B}\\base10', '10', log=log)
        return rc or run.java('DeepPictureLabMain', 'basetoss', f'{B}\\jobs_{m}.json', f'{B}\\base10', log=log)
    rc = subprocess.run([PY, '-I', f'{B}\\a3.py', 'jobs'], stdout=open(log, 'a')).returncode
    for m in MIDS:
        rc = rc or run.java('DeepPictureLabMain', 'base', run.N, f'{B}\\jobs_a3_{m}.json', f'{B}\\base0', '0', log=log)
        rc = rc or run.java('DeepPictureLabMain', 'basetoss', f'{B}\\jobs_a3_{m}.json', f'{B}\\base0', log=log)
    return rc


def loop(first=None):
    names = [b[0] for b in BLOCKS]
    todo = BLOCKS[names.index(first) if first else 0:]
    status('loop starts: ' + ', '.join(b[0] for b in todo))
    failed = []
    for attempt in (1, 2):
        for name, timed, minutes in todo:
            if os.path.exists(STOP): status('STOP file: the loop stops'); return
            if c_free_gb() < 10.0: status(f'C: has {c_free_gb():.1f} GB free (under 10 GB): the loop stops'); return
            if name == 'check-' + MISS[-1] and done(name) and attempt == 1:
                rc = subprocess.run([PY, '-I', f'{B}\\check.py', f'{B}\\check'], stdout=open(os.path.join(B, 'logs', 'check.out'), 'w')).returncode
                if rc != 0: status('the check found a difference against part B (logs/check.out): the loop stops'); return
            if done(name): continue
            what = ('TIME ' if timed else '') + f'S5 picture test {name} (about {minutes} min)'
            status(f'{name}: waits for the lock (about {minutes} min), try {attempt}')
            t = time.time()
            rc = subprocess.run([PY, '-I', os.path.join(MGR, 'heavy_lock.py'), 'run', '--who', 's5', '--what', what, '--',
                                 PY, '-I', os.path.join(B, 'loop_a.py'), 'one', name]).returncode
            status(f'{name}: rc {rc}, {(time.time() - t) / 60:.1f} min; after: {load()}')
            if rc != 0:
                failed.append((name, rc))
                status(f'{name}: error rc {rc} (log logs/{name}.log); the loop goes on')
                if attempt == 1 and len([x for x in failed if x[1] == rc]) >= 2: status(f'two blocks failed with rc {rc}: the loop stops'); return
                continue
            if name == 'check-' + MISS[-1]:
                rc = subprocess.run([PY, '-I', f'{B}\\check.py', f'{B}\\check'], stdout=open(os.path.join(B, 'logs', 'check.out'), 'w')).returncode
                if rc != 0: status('the check found a difference against part B (logs/check.out): the loop stops'); return
                status('the check passed (logs/check.out)')
            time.sleep(30)
        todo = [b for b in todo if any(f[0] == b[0] for f in failed)]
        failed = []
        if not todo: break
        status('again: ' + ', '.join(b[0] for b in todo))
    for v in ('old', 's12'):
        if os.path.exists(f'{SPEED}/full_m1116_{v}_2.json'):
            subprocess.run([PY, '-I', f'{SPEED}\\cmp.py', f'{SPEED}\\full_m1116_old.json', f'{SPEED}\\full_m1116_{v}_2.json'], stdout=open(os.path.join(B, 'logs', f'speed_{v}.out'), 'w'))
    subprocess.run([PY, '-I', f'{B}\\score.py'], stdout=open(os.path.join(B, 'logs', 'score.out'), 'w'))
    subprocess.run([PY, '-I', f'{B}\\a3.py', 'score'], stdout=open(os.path.join(B, 'logs', 'a3.out'), 'w'))
    status('steps (a), A and B done; score.md, a3.md and logs/speed_*.out written')
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'idle', '--who', 'S5'])


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == 'one':
        sys.exit(one(sys.argv[2]))
    loop(*(sys.argv[1:2]))
