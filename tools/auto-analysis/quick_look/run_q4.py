"""S5 quick look 4/s: DeepSpeedCheckMain with all close-look variants ("first close4 variants"), quick-look rate 1 and 4.
Own class snapshot qlook/classes4. Usage: run_q4.py small | yana | igor [rates, default "1,4"]. Each call alone under the
heavy lock, in limit.py; not without the manager's GO."""
import os, subprocess, sys
R = r"C:\w\banana-shot\.claude\worktrees\s5-speed-741909"
N = R + r"\target\native\windows-x64"
B = r"D:\bananashot-lab\ws\s5\qlook"
JAVA = r"C:\Users\leetv\.jdks\temurin-25.0.2\bin\java.exe"
CTX = {"small": B + r"\ctx_m1220_small.json", "yana": r"D:\bananashot-lab\ws\s5\a_base\ctx_m1220.json",
       "igor": r"D:\bananashot-lab\ws\s5\a_base\ctx_m1116.json"}


def java(ctx, out, rate):
    cp = ";".join([B + r"\classes4\test-classes", B + r"\classes4\classes", open(os.path.join(B, "cp.txt")).read().strip()])
    af = os.path.join(B, "args4.txt")
    open(af, "w").write('-cp "' + cp.replace("\\", "/") + '"\n')
    props = ["-Xmx6g", "-Dbananashot.appDataDir=" + r"D:\bananashot-lab\ws\s5\a_grid\appdata", "-Dbananashot.webgpuPlugin=" + N + r"\onnxruntime-webgpu",
             "-Donnxruntime.native.path=" + N + r"\onnxruntime"]
    cmd = [JAVA, *props, "--enable-native-access=ALL-UNNAMED", f"@{af}", "org.litvin.autodetect.rough.DeepSpeedCheckMain",
           N, ctx, out, "-", str(rate), "first", "close4", "variants"]
    print("RUN", rate, ctx, "->", out, flush=True)
    return subprocess.run(cmd, cwd=B).returncode


if __name__ == "__main__":
    what = sys.argv[1]
    rates = (sys.argv[2] if len(sys.argv) > 2 else "1,4").split(",")
    rc = 0
    for r in rates:
        out = B + rf"\q4_{what}_r{r}.json"
        if os.path.exists(STOP := r"D:\bananashot-lab\ws\s5\a_arm\STOP"): print("STOP file"); rc = 3; break
        rc = rc or java(CTX[what], out, r)
    print("RUN_RC=%d" % rc, flush=True)
    sys.exit(rc)
