import sys; sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_speed'); import run
C = r'D:\bananashot-lab\ws\s5\a_base\ctx_m1220.json'
for b in sys.argv[2:]:
    rc = run.java(b, 'DeepSpeedCheckMain', run.N, C, rf'D:\bananashot-lab\ws\s5\a_speed\smoke_{b}.json', sys.argv[1], log=rf'D:\bananashot-lab\ws\s5\a_speed\smoke_{b}.log')
    print(b, 'rc', rc, flush=True)
    if rc: sys.exit(rc)
