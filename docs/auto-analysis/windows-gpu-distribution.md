# GPU for the detection on Windows: the ways to distribute it (B-85)

Status: decision document, 2026-12-22 (S4). The code waits for the device part of S6 (`OrtDevice`, `OrtSelector`).
Nothing of this document is in the app yet.

## The question

The app uses ONNX Runtime 1.32.0 from Maven (`com.microsoft.onnxruntime:onnxruntime`). On Windows its DLLs have only
the CPU. We need a GPU way that we can ship to users: signed files, a known license, and the CPU when the GPU is
missing, old or wrong.

## Facts that apply to all ways

Measured on the author's PC (i7-11800H, RTX 3060 Laptop, Intel UHD, Windows 11, Developer Mode off) with JDK 25.
Lab data: `D:\bananashot-lab\ws\s4\gpu\`.

- The official 1.32.0 jar on Windows lists only the providers CPU and AZURE. `addDirectML` gives "This binary was not
  compiled with DirectML support". `addWebGPU` gives "WebGPU execution provider is not supported in this build".
- The jar has the generic plugin calls: `OrtEnvironment.registerExecutionProviderLibrary(name, path)`,
  `getEpDevices()` and `SessionOptions.addExecutionProvider(List<OrtEpDevice>, Map)`. They work: the jar loads a
  plugin DLL and looks for its `CreateEpFactories` function.
- The Java part and the native DLL must agree. The 1.32 Java part with a 1.23 DLL stops with an exception (not a
  crash): "The requested API version [31] is not available, only API versions [1, 23]". A newer DLL with an older
  Java part is permitted by the API rule.
- JDK 22 (msvcp140.dll 14.36) crashes ONNX Runtime 1.32. The app runtime has 14.40 or later (Validate-AppImage.ps1).
- The release build signs each EXE and DLL that has no trusted signature (vpk). Files with a valid Microsoft or Intel
  signature keep it. Test-ReleaseSignatures.ps1 requires a valid signature with a timestamp on each file.
- One computer can need a different device for each model. With DirectML, the Intel UHD gives the right DINO output
  but it is slower than the CPU (220 ms against 122 ms a picture). The self-test for each model (B-84) covers this.

## Adapter name and driver version from Java

The saved self-test key uses the vendor ID, the device ID and the driver version. Windows gives a new LUID at each
restart, so the LUID only matches an adapter inside one run.

- `getEpDevices()` gives, for each GPU device of a loaded provider, `OrtHardwareDevice.getVendorId()`,
  `getDeviceId()`, `getVendor()` and `getMetadata()`: Description (the adapter name), LUID, DxgiAdapterNumber,
  DxgiHighPerformanceIndex, Discrete, DxgiVideoMemory. Measured with DirectML 1.23 and with the WebGPU and OpenVINO
  plugins in the official 1.32.0 jar.
- The driver version is not in the metadata. JNA (already a dependency: jna and jna-platform 5.18.1) can read it:
  DXGI `IDXGIAdapter::CheckInterfaceSupport` gives the user-mode driver version for the adapter with that LUID, or
  the registry value DriverVersion under the display class key `{4d36e968-e325-11ce-bfc1-08002be10318}`.

## The ways

### The measured devices

The models of the app, model time only (`session.run`), the median of 3 repeats after a warm-up. Pictures: the 40
pictures of E6 (detector: 3 tiles each; pose: the 181 boxes of the CPU detector) and 16 DINO pictures. "Right" =
the limits of PLAN.md (the same box count on 40 of 40 pictures and corners within 1 px; keypoints p99 under 1 px and
no wrist trigger change; DINO cosine 0.999 or more) and the self-test of S6 (the largest output difference on
`OrtTestInput`: 0.01 detector and DINO, 0.005 pose). The factor is the CPU time divided by the device time.

| Device | Detector (a tile) | Pose (a box) | DINO (a picture) | Output |
|---|---|---|---|---|
| ORT 1.32.0 CPU, 8 threads, Java | 219 ms | 49.7 ms | 161 ms | reference |
| WebGPU plugin 0.6.0, RTX 3060, Java 1.32.0 | 38.4 ms, x5.7 | 26.8 ms, x1.85 | 23.0 ms, x7.0 | right; self-test 0.0001 or less |
| WebGPU plugin 0.6.0, Intel UHD | 425 ms, x0.52 | 134 ms, x0.37 | 291 ms, x0.55 | right, slower than the CPU |
| OpenVINO plugin 1.9.0, Intel CPU | 156 to 187 ms, x1.2 to x1.4 | 37 to 38 ms, x1.3 | 87 to 109 ms, x1.5 to x1.8 | right |
| OpenVINO plugin 1.9.0, Intel UHD | 108 ms, x2.0 | 44 ms, x1.1 | 55 ms, x2.9 | **wrong**: 2 of 40 pictures with another box count, keypoints p99 14 px; self-test 0.78 / 0.013 / 0.18 |
| DirectML 1.23.0, RTX 3060, Python (E6 and this test) | 17.2 ms, x14 | 13.8 ms, x3.3 | 15.6 ms, x7.9 | right |
| DirectML 1.23.0, Intel UHD, Python | 189 ms | 85.7 ms | 220 ms | detector wrong (E6), DINO right |

- The OpenVINO CPU uses its own threads; the ORT CPU has 8. So the CPU factor of OpenVINO is not a like-for-like
  result. The wrong UHD output of OpenVINO is most probably its float16 default on a GPU (not tested).
- The first start: a session opens in 0.3 to 0.5 s on WebGPU and in 0.4 to 1.8 s on OpenVINO. The whole WebGPU RTX
  process (3 models, 4 passes each, the self-tests) took 44 s. The peak working set of the test process was 2.3 to
  2.7 GB for all devices (the CPU 2.3 GB; it includes the 0.7 GB of mapped test inputs). WebGPU writes no cache
  folder. The OpenVINO cache_dir option made no files in this test (not checked further).
- WebGPU on this PC: "Developer Mode is not enabled; skipping Agility SDK". The plugin then used the D3D12 of Windows,
  and the output was right. So the D3D12 folder of the wheel (the preview Agility SDK, 11 MB) is not necessary for
  users without Developer Mode.
- The WebGPU readme: one adapter in each process with the default context. The self-test must not open two WebGPU
  adapters in one process (S6, `OrtSelector`).

### The ways

| Way | Works from Java | Files and size | Signature | Version against 1.32.0 | Updates and life | No GPU, old driver | Work for us |
|---|---|---|---|---|---|---|---|
| (a) Our own build of ORT 1.32 with DirectML and Java (GitHub Actions) | Yes in principle: the DirectML build lists DirectML as an EP device, and the generic call works (Python, the same C API) | onnxruntime.dll about 21 MB (replaces the CPU DLL) + DirectML.dll 18.5 MB | ours (vpk); DirectML.dll Microsoft | the same | a new build for each ORT update; the ORT CI builds DirectML with a 210 min limit; DirectML has "sustained engineering" (no new operators) | DirectML.dll and d3d12.dll load only when needed; the CPU works; Windows 10 1903 or later | high: a native build job, a natives release, tests |
| (b) The official DirectML DLL with its Java version (the whole app or Windows on ORT 1.24) | Yes: the 1.24.3 jar needs API 24, the 1.24.4 DLL has it (not run) | 1.24.4 DLL about 21 MB + DirectML.dll 18.5 MB | Microsoft | **1.24.x only**: no DirectML package after 1.24.4 (2026-03-17); by the API rule the 1.32 jar does not load a 1.24 DLL (tested with 1.23) | none: the line stops at 1.24.4 | as (a) | medium: two ORT versions (Windows 1.24, Mac 1.32) are possible only with a build profile for each OS and code that uses only the common API; we lose 8 versions of fixes on Windows, and the Mac tests of S6 are on 1.32.0 |
| (c) Windows ML | Not directly: no Java API; a flat C API exists (JNI or FFM) | about 41 MB self-contained, or the Windows App SDK runtime | Microsoft | its own ORT | the GPU maker providers are downloaded at run time from the catalog and need Windows 11 24H2 | DirectML is included | high, and not proven from Java |
| (d1) **WebGPU plugin** 0.6.0 (Microsoft, MIT) | **Proven**: `registerExecutionProviderLibrary` in the official 1.32.0 jar; it lists the RTX and the UHD | onnxruntime_providers_webgpu.dll 13.4 MB + dxcompiler.dll 17.2 MB = 32 MB, 13.8 MB compressed | Microsoft, with a timestamp | matched to 1.32.0 (ORT 1.32.0 notes); needs 1.24.4 or later | new plugin versions with ORT; "Beta" label | no GPU device = the CPU; D3D12 of Windows; AMD and other DX12 GPUs in principle (not tested) | low: one device class, the files in `native-dependencies.json` |
| (d2) OpenVINO plugin 1.9.0 (Intel, MIT; OpenVINO runtime) | **Proven** in the official 1.32.0 jar; it lists the Intel CPU and the UHD | 224 MB unpacked (77.7 MB wheel); the NPU files alone 107 MB | Intel, with a timestamp | matched | Intel releases often | Intel only | medium; the UHD output is wrong as delivered |
| (d3) CUDA (onnxruntime_gpu 1.32.0) | Yes (the official jar) | jar 399 MB + cuBLAS 383 MB + cuDNN 409 MB (compressed wheels) | NVIDIA and Microsoft | the same | NVIDIA only; CUDA 13 | NVIDIA only | low code, too large |
| (d4) TensorRT RTX plugin (NVIDIA) | Not tested | about 200 MB | NVIDIA | tested with ORT 1.25 to 1.30 only | RTX 30 or newer, driver 580.88 or later | NVIDIA RTX only | medium; no NuGet package yet |

Licenses: ONNX Runtime and both plugins are MIT. The WebGPU wheel has LICENSE and ThirdPartyNotices.txt (Dawn, LLVM
and others); the notices go next to the DLLs, as for ONNX Runtime today. DirectML.dll: the Microsoft license permits
the DLL in our application on Windows, with the notices kept and not as a stand-alone offering. The OpenVINO wheel has
only third-party-programs.txt; the OpenVINO license text itself is not in it. CUDA and cuDNN: the NVIDIA licenses
permit the runtime DLLs with conditions (for NVIDIA GPUs only).

## Recommendation

**Way (d1), the WebGPU plugin, in the installer for everyone.**

- It is the only way that is proven from Java with the official 1.32.0 jar and no build of our own. The files are
  signed by Microsoft, the version is matched to the app's ONNX Runtime, and the license is MIT.
- The RTX output is right on all three models and inside the self-test limits of S6, at x5.7, x1.85 and x7.0. This is
  more than the limit of x1.5 and the 0.8 time rule of `OrtSelector`. The UHD output is right, but the UHD is slower,
  so the self-test keeps the CPU there.
- 32 MB on disk, 13.8 MB compressed: no separate download is necessary. A separate download needs its own
  download, check and update code, and only saves about 14 MB.
- The cost: on the RTX, DirectML is faster (detector x14 against x5.7, pose x3.3 against x1.85). Way (a) can come
  later if this speed is necessary. It needs a native build of our own; (d1) does not block it.
- Ship only `onnxruntime_providers_webgpu.dll`, `dxcompiler.dll`, LICENSE and ThirdPartyNotices.txt, in a natives
  release with a checksum. The D3D12 folder (a preview Agility SDK) is not used without Developer Mode.
- Not recommended: OpenVINO now (the UHD output is wrong as delivered, the CPU gain is small, the size is 224 MB),
  CUDA (over 1 GB), Windows ML (no Java API, Windows 11 24H2 for the GPU maker providers) and the 1.24 line (no
  updates).

Open before the code: a test on an AMD GPU and on a computer with no GPU; the beta label of the WebGPU plugin (a
version pin and the self-test protect us); the notice text of dxcompiler.dll in THIRD-PARTY-NOTICES.txt.

## Sources

- ONNX Runtime DirectML provider: "DirectML is in sustained engineering", new features move to Windows ML:
  https://onnxruntime.ai/docs/execution-providers/DirectML-ExecutionProvider.html
- NuGet Microsoft.ML.OnnxRuntime.DirectML (newest 1.24.4, 2026-03-17):
  https://www.nuget.org/packages/Microsoft.ML.OnnxRuntime.DirectML
- DirectML license (redistribution in your applications, Windows and Xbox only, keep the notices):
  https://www.nuget.org/packages/Microsoft.AI.DirectML/1.15.4/License
- WebGPU plugin: https://pypi.org/project/onnxruntime-ep-webgpu/ ,
  https://onnxruntime.ai/docs/execution-providers/WebGPU-ExecutionProvider.html
- OpenVINO plugin: https://pypi.org/project/onnxruntime-ep-openvino/
- Windows ML: https://learn.microsoft.com/en-us/windows/ai/new-windows-ml/distributing-your-app ,
  https://learn.microsoft.com/en-us/windows/ai/new-windows-ml/supported-execution-providers
- TensorRT RTX plugin: https://nvidia.github.io/TensorRT-RTX-EP-ABI/prerequisites.html
- CUDA: https://onnxruntime.ai/docs/execution-providers/CUDA-ExecutionProvider.html , https://docs.nvidia.com/cuda/eula/index.html
- DirectML build in the ONNX Runtime CI: https://github.com/microsoft/onnxruntime/blob/main/.github/workflows/windows_dml.yml
