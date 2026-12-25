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


def load():
    """The free memory, the CPU load, the GPU load and the top other processes by CPU over 5 s (light)."""
    ps = (r"$o=Get-CimInstance Win32_OperatingSystem; $c=(Get-CimInstance Win32_Processor | Measure-Object LoadPercentage -Average).Average; "
          r"$a=@{}; Get-Process | ForEach-Object { $a[$_.Id]=$_.CPU }; Start-Sleep 5; "
          r"$p=Get-Process | Where-Object { $_.ProcessName -notin @('Idle','java','ffmpeg','python') -and $a.ContainsKey($_.Id) } | "
          r"ForEach-Object { [pscustomobject]@{n=$_.ProcessName; v=($_.CPU - $a[$_.Id]) / 5 * 100 / $env:NUMBER_OF_PROCESSORS} } | Sort-Object v -Descending | Select-Object -First 3; "
          r"$t=($p | ForEach-Object { $_.n + ' ' + [math]::Round($_.v, 1) + '%' }) -join ', '; "
          r"'free ' + [int]($o.FreePhysicalMemory/1024) + ' MB, CPU ' + $c + ' %, top: ' + $t")
    try:
        a = subprocess.run(['powershell', '-NoProfile', '-Command', ps], capture_output=True, text=True, timeout=60).stdout.strip()
        g = subprocess.run(['nvidia-smi', '--query-gpu=utilization.gpu,memory.used', '--format=csv,noheader'], capture_output=True, text=True, timeout=30).stdout.strip()
        return f'{a}; GPU {g}'
    except Exception as e:
        return f'load not read: {e}'


def c_free_gb():
    import shutil
    return shutil.disk_usage('C:\\').free / 1e9


def one(name):
    """One block (runs inside the lock)."""
    blocks = {b['name']: b for b in json.load(open(os.path.join(B, 'blocks.json')))}
    b = blocks[name]
    log = os.path.join(B, 'logs', name + '.log')
    os.makedirs(os.path.dirname(log), exist_ok=True)
    status(f'{name}: lock taken; at the start: {load()}')
    # the load of other programs during the block, each 2 min (a peak: another program with 10 % or more of the CPU)
    import threading, re
    def sample():
        while True:
            time.sleep(120)
            x = load()
            peak = any(float(v) >= 10.0 for v in re.findall(r' ([0-9.]+)%', x.split('top:')[1].split(';')[0])) if 'top:' in x else False
            open(os.path.join(B, 'logs', name + '_load.txt'), 'a').write(time.strftime('%H:%M:%S ') + ('PEAK ' if peak else '') + x + '\n')
    threading.Thread(target=sample, daemon=True).start()
    if name == 'A':
        rc = run.java('DeepBaselineLabMain', 'check', run.N, B + r'\ctx_m1220.json', B + r'\check_m1220.json', '10', log=log)
        if rc == 3: return 13          # the check found a difference
        if rc != 0: return 20 + rc     # an error of the run (not a check result)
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
    failed = []
    todo = blocks[a:z + 1]
    for attempt in (1, 2):
        for b in todo:
            if os.path.exists(STOP):
                status('STOP file: the loop stops'); return
            if c_free_gb() < 10.0:
                status(f'C: has {c_free_gb():.1f} GB free (under 10 GB): the loop stops'); return
            if done(b): continue
            status(f"{b['name']}: waits for the lock (about {b['seconds'] / 60:.0f} min), try {attempt}")
            what = f"TIME S5 deep search baseline block {b['name']} of {len(blocks)} (about {b['seconds'] / 60:.0f} min)"
            t = time.time()
            rc = subprocess.run([PY, '-I', os.path.join(MGR, 'heavy_lock.py'), 'run', '--who', 's5', '--what', what, '--',
                                 PY, '-I', os.path.join(B, 'loop.py'), 'one', b['name']]).returncode
            status(f"{b['name']}: rc {rc}, {(time.time() - t) / 60:.1f} min; after: {load()}")
            if rc != 0:
                if b['name'] == 'A' and rc == 13:
                    status('A: the app/copy check found a difference: the loop stops (no part B)'); return
                if b['name'] == 'A' and rc >= 20:
                    status(f'A: the check could not run (error, rc {rc - 20}; see logs/A.log): the loop stops (no part B)'); return
                failed.append((b['name'], rc))
                status(f"{b['name']}: fault rc {rc} (log logs/{b['name']}.log); the loop goes on")
                same = [x for x in failed if x[1] == rc]
                if attempt == 1 and len(same) >= 2:
                    status(f'two blocks failed with rc {rc}: the loop stops'); return
                if b['name'] == 'A':
                    status('A failed: no part B'); return
                continue
            if b['name'] == 'A':
                subprocess.run([PY, '-I', os.path.join(B, 'partA.py')], stdout=open(os.path.join(B, 'logs', 'partA.out'), 'w'))
                status('A: partA.md written')
            else:   # the replay: no models, light
                jobs = json.load(open(os.path.join(B, f"jobs_{b['mid']}.json")))
                run.java('DeepBaselineReplayMain', jobs['context'], B + r'\out', *b['frags'], log=os.path.join(B, 'logs', b['name'] + '_replay.log'))
            time.sleep(30)   # the lock stays free for a moment: other streams get their turn
        todo = [b for b in todo if any(f[0] == b['name'] for f in failed)]
        if not todo: break
        status('again: ' + ', '.join(b['name'] for b in todo))
    subprocess.run([PY, '-I', os.path.join(B, 'partB.py')], stdout=open(os.path.join(B, 'logs', 'partB.out'), 'w'))
    status('loop done; partB.md written')
    subprocess.run([PY, '-I', os.path.join(MGR, 'lab_status.py'), 'idle', '--who', 'S5'])


if __name__ == '__main__':
    if len(sys.argv) > 1 and sys.argv[1] == 'one':
        sys.exit(one(sys.argv[2]))
    loop(*(sys.argv[1:3]))
