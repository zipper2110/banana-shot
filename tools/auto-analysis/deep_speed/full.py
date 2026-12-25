"""S5 deep speed: the check runs, each under its own TIME lock; STOP file checked before each. Use: full.py"""
import os, subprocess, sys, time
sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_speed'); import run
B = r'D:\bananashot-lab\ws\s5\a_speed'
PY = r'D:\bananashot-lab\venv\Scripts\python.exe'
MGR = r'C:\w\banana-shot\.claude\worktrees\mgr-docs\tools\auto-analysis'
STOP = r'D:\bananashot-lab\ws\s5\a_arm\STOP'
CTX = r'D:\bananashot-lab\ws\s5\a_base\ctx_{}.json'
JOBS = [('cpu', None, None, 6), ('m1220', 'old', None, 10), ('m1220', 's12', None, 9), ('m1220', 's2', None, 9),
        ('m1116', 'old', None, 13), ('m1116', 's12', None, 11)]


def status(t):
    line = time.strftime('%H:%M:%S ') + t
    open(os.path.join(B, 'full_status.txt'), 'a').write(line + '\n'); print(line, flush=True)
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'now', '--who', 'S5', '--text', 'deep speed: ' + t[:150]])


def one(m, b):
    if m == 'cpu':
        return subprocess.run([PY, '-I', os.path.join(B, 'cpu.py'), '3', 'bananashot.ortDevice', 'old', 's12']).returncode
    return run.java(b, 'DeepSpeedCheckMain', run.N, CTX.format(m), os.path.join(B, f'full_{m}_{b}.json'), log=os.path.join(B, f'full_{m}_{b}.log'))


if __name__ == '__main__':
    if sys.argv[1:2] == ['one']:
        sys.exit(one(sys.argv[2], sys.argv[3]))
    for m, b, _, minutes in JOBS:
        if os.path.exists(STOP): status('STOP file: stops'); break
        out = os.path.join(B, f'full_{m}_{b}.json') if m != 'cpu' else os.path.join(B, 'cpu_s12.json')
        if os.path.exists(out): continue
        status(f'{m} {b or "old+new"}: waits for the lock (about {minutes} min)')
        t = time.time()
        rc = subprocess.run([PY, '-I', os.path.join(MGR, 'heavy_lock.py'), 'run', '--who', 's5', '--what', f'TIME S5 deep speed {m} {b or "cpu"} (about {minutes} min)', '--',
                             PY, '-I', os.path.join(B, 'full.py'), 'one', m, str(b)]).returncode
        status(f'{m} {b}: rc {rc}, {(time.time() - t) / 60:.1f} min')
        if rc: break
        time.sleep(30)
    status('done')
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'idle', '--who', 'S5'])
