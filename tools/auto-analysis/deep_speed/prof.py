import sys; sys.path.insert(0, r'D:\bananashot-lab\ws\s5\a_speed'); import run
V = 'D:/PXL_20261219_1_Yana.mp4'
for a in (('528', '568', '0'), ('540', '550', '4')):
    print('== profile', a, flush=True)
    rc = run.java('old', 'DeepSpeedProfileMain', run.N, V, *a)
    if rc: sys.exit(rc)
