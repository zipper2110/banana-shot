import sys; sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_speed'); import run
C = r'D:\bananashot-lab\ws\s5\a_base\ctx_m1220.json'
for b in sys.argv[3:]:
    rc = run.java(b, 'DeepSpeedCheckMain', run.N, C, rf'D:\bananashot-lab\ws\s5\a_speed\cpu_{b}.json', sys.argv[1], log=rf'D:\bananashot-lab\ws\s5\a_speed\cpu_{b}.log', extra=['-D' + sys.argv[2] + '=cpu'])
    print(b, 'rc', rc, flush=True)
    if rc: sys.exit(rc)
