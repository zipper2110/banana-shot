"""S5 picture test: run one lab tool (java) with the app natives and the lab app data (WebGPU)."""
import os, subprocess, sys
R = r"C:\w\banana-shot\.claude\worktrees\s5-speed-741909"
N = R + r"\target\native\windows-x64"
B = r"D:\bananashot-lab\ws\s5\a_pics"
JAVA = r"C:\Users\leetv\.jdks\temurin-25.0.2\bin\java.exe"


def java(main, *args, log=None):
    cp = ";".join([B + r"\classes\test-classes", B + r"\classes\classes",  # a snapshot of the s5/deep-baseline build with the speed-ups (version 4, 2026-12-25)
          open(os.path.join(B, "cp.txt")).read().strip()])
    af = os.path.join(B, "args.txt")
    open(af, "w").write('-cp "' + cp.replace("\\", "/") + '"\n')
    props = ["-Xmx4g", "-Dbananashot.appDataDir=" + r"D:\bananashot-lab\ws\s5\a_grid\appdata", "-Dbananashot.webgpuPlugin=" + N + r"\onnxruntime-webgpu",
             "-Donnxruntime.native.path=" + N + r"\onnxruntime"]
    cmd = [JAVA, *props, "--enable-native-access=ALL-UNNAMED", f"@{af}", "org.litvin.autodetect.rough." + main, *args]
    out = open(log, "a") if log else None
    return subprocess.run(cmd, cwd=R, stdout=out, stderr=subprocess.STDOUT if out else None).returncode


if __name__ == "__main__":
    sys.exit(java(sys.argv[1], *sys.argv[2:]))
