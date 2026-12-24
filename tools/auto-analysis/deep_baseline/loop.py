"""S5 deep search baseline: the heavy run, block by block (blocks.json). Each block runs under its own TIME lock
(heavy_lock.py); the lock is free between the blocks, so other streams get their turn. A STOP file
(D:/bananashot-lab/ws/s5/a_arm/STOP) stops the loop before the next block. Block A: the check (the app and the copy
of the tracker on 10 gaps of m1220 must give the same people; else the loop stops) and the tracker log of all gaps of
m1220 and m1116. Blocks B: DeepBaselineLabMain frag on the fragments of the block, then the replay (no models).
Done blocks are skipped (the frag tool also skips done fragments). Status: status.txt and lab_status.py.
Use: loop.py [first block] [last block] (names as in blocks.json; default all)."""
import json, os, subprocess, sys, time
sys.path.insert(0, 'D:/bananashot-lab/ws/s5/a_base')
import run
B = r'D:\bananashot-lab\ws\s5\a_base'
PY = r'D:\bananashot-lab\venv\Scripts\python.exe'
MGR = r'C:\w\banana-shot\.claude\worktrees\mgr-docs\tools\auto-analysis'
STOP = r'D:\bananashot-lab\ws\s5\a_arm\STOP'


def status(text):
    line = time.strftime('%Y-%m-%d %H:%M:%S') + ' ' + text
    open(os.path.join(B, 'status.txt'), 'a', encoding='utf-8').write(line + '\n')
    print(line, flush=True)
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'now', '--who', 'S5', '--text', 'deep baseline: ' + text[:150]])


def one(name):
    """One block (runs inside the lock)."""
    blocks = {b['name']: b for b in json.load(open(os.path.join(B, 'blocks.json')))}
    b = blocks[name]
    log = os.path.join(B, 'logs', name + '.log')
    os.makedirs(os.path.dirname(log), exist_ok=True)
    if name == 'A':
        rc = run.java('DeepBaselineLabMain', 'check', run.N, B + r'\ctx_m1220.json', B + r'\check_m1220.json', '10', log=log)
        if rc != 0: return 10 + rc
        for m in ('m1220', 'm1116'):
            rc = run.java('DeepBaselineLabMain', 'track', run.N, B + rf'\ctx_{m}.json', B + rf'\track_{m}.json', log=log)
            if rc != 0: return rc
        return 0
    jobs = json.load(open(os.path.join(B, f"jobs_{b['mid']}.json")))
    jobs['frags'] = [f for f in jobs['frags'] if f['id'] in b['frags']]
    jf = os.path.join(B, 'logs', f'jobs_{name}.json')
    json.dump(jobs, open(jf, 'w'), indent=1)
    rc = run.java('DeepBaselineLabMain', 'frag', run.N, jf, B + r'\out', log=log)
    return rc


def done(b):
    if b['name'] == 'A': return os.path.exists(os.path.join(B, 'track_m1116.json'))
    return all(os.path.exists(os.path.join(B, 'out', f + '.json')) for f in b['frags'])


def loop(first=None, last=None):
    blocks = json.load(open(os.path.join(B, 'blocks.json')))
    names = [b['name'] for b in blocks]
    a = names.index(first) if first else 0
    z = names.index(last) if last else len(names) - 1
    status(f'loop starts: blocks {names[a]} to {names[z]}')
    for b in blocks[a:z + 1]:
        if os.path.exists(STOP):
            status('STOP file: the loop stops'); return
        if done(b): continue
        status(f"{b['name']}: waits for the lock (about {b['seconds'] / 60:.0f} min)")
        what = f"TIME S5 deep search baseline block {b['name']} of {len(blocks)} (about {b['seconds'] / 60:.0f} min)"
        t = time.time()
        rc = subprocess.run([PY, '-I', os.path.join(MGR, 'heavy_lock.py'), 'run', '--who', 's5', '--what', what, '--',
                             PY, '-I', os.path.join(B, 'loop.py'), 'one', b['name']]).returncode
        status(f"{b['name']}: rc {rc}, {(time.time() - t) / 60:.1f} min")
        if rc != 0:
            status(f"{b['name']}: fault, the loop stops (log logs/{b['name']}.log)"); return
        if b['name'] != 'A':   # the replay: no models, light
            jobs = json.load(open(os.path.join(B, f"jobs_{b['mid']}.json")))
            run.java('DeepBaselineReplayMain', jobs['context'], B + r'\out', *b['frags'], log=os.path.join(B, 'logs', b['name'] + '_replay.log'))
        time.sleep(30)   # the lock stays free for a moment: other streams get their turn
    status('loop done')
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'idle', '--who', 'S5'])


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == 'one':
        sys.exit(one(sys.argv[2]))
    loop(*(sys.argv[1:3]))
