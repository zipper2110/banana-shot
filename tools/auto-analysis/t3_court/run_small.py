"""S5 T3 small part: basecourt (10/s, the court rule) on jobs_court_small.json, then basetoss. Own class snapshot (t3/classes)."""
import os, subprocess, sys
R = r"C:\w\banana-shot\.claude\worktrees\s5-speed-741909"
N = R + r"\target\native\windows-x64"
B = r"D:\bananashot-lab\ws\s5\t3"
JAVA = r"C:\Users\leetv\.jdks\temurin-25.0.2\bin\java.exe"


def java(main, *args):
    cp = ";".join([B + r"\classes\test-classes", B + r"\classes\classes", open(os.path.join(B, "cp.txt")).read().strip()])
    af = os.path.join(B, "args.txt")
    open(af, "w").write('-cp "' + cp.replace("\\", "/") + '"\n')
    props = ["-Xmx4g", "-Dbananashot.appDataDir=" + r"D:\bananashot-lab\ws\s5\a_grid\appdata", "-Dbananashot.webgpuPlugin=" + N + r"\onnxruntime-webgpu",
             "-Donnxruntime.native.path=" + N + r"\onnxruntime"]
    cmd = [JAVA, *props, "--enable-native-access=ALL-UNNAMED", f"@{af}", "org.litvin.autodetect.rough." + main, *args]
    sys.stdout.flush()
    return subprocess.run(cmd, cwd=R).returncode


if __name__ == "__main__":
    jobs, out = B + r"\jobs_court_small.json", B + r"\small"
    rc = java("DeepPictureLabMain", "basecourt", N, jobs, out, "10")
    rc = rc or java("DeepPictureLabMain", "basetoss", jobs, out)
    print("RUN_RC=%d" % rc, flush=True)
    sys.exit(rc)
