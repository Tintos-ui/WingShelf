# Independent Auto Tagger · engineering preview

A disposable Linux test host and a test phone are required. The 0.10.53 release offers a session and model load check only.
Phone library analysis remains disabled in release builds. It is independent of Eagle. It cannot connect directly
to a shared, cloud-enabled Ollama instance. It is not a Windows installer.

## Trust and setup

* Use only a trusted development computer with an already authorized disposable
  Android 10+ target. ADB authorization gives the host broader access than this
  app. Do not enable it for unknown PCs. The tunnel carries a separately pinned
  TLS 1.3 connection. A one-use 120-second invitation binds the server certificate
  and a random secret. The server then requires the same Android Keystore leaf
  via mutual TLS. Invitations are private. Do not log, upload or reuse them.
* For image review only, build the debug client with the Gradle option `-PwingShelfUsb=true`. A normal
  release cannot enable this option. The dedicated host needs Python 3.11+,
  OpenSSL, iproute2, util-linux, available unprivileged user/network namespaces
  and Ollama with an existing authorized local model store. Do not change OS
  restrictions to run it. No background install, downloads or persistent pairing.
* Prepare a local JSON array of up to 12 objects with fields `name` (exact installed
  tag, e.g. qwen3-vl:8b-instruct) and `digest` (its verified 64 lowercase hex
  characters). No credentials. Use a trusted, stable model store. The dedicated
  process has its own temporary HOME, loopback-only network namespace and
  process-local cloud disablement. No shared daemon settings change. It checks
  cloud status, model identity and vision and completion capabilities before and
  after each call. It rejects remote wrappers. This is network isolation, not
  protection from a malicious host, malicious model files or compromised binaries.
  A second process can compete for RAM/VRAM. There is no automatic unloading of
  other programs' models.
* Forward only the test target with `adb reverse --no-rebind tcp:49523 tcp:49523`.
  Run `python3 tools/vision/host.py /path/to/allowlist.json` in a private terminal.
  The host accepts one session. For a connection-only test choose Local AI →
  Test USB. To analyze, start a fresh session and use Gallery →
  Select & manage → select 1–4 local items → More → Auto Tagger. Enter the
  invitation, verify the displayed model and digest prefix and choose it.
  Loading allows 180 seconds at the provider, analysis 120 seconds per request.
* Review the exact JPEG derivatives before Send. GIF uses first, middle and
  last composited frames (duplicates by index omitted). Video seeks near
  10%, 50% and 90%. Short events may be missed. Only these frames reach
  the PC, without filenames or catalog data. Check suggestions for errors.
  Choose individual items and edit fields. Tags merge, title and description
  are opt-in. Confirm the summary. Undo from Gallery actions before another edit.
  No automatic write to Eagle. Closing or leaving cancels pending work. A lost
  connection needs a new session. Cancel does not retract frames already sent.
* End the host process, remove the tunnel with `adb reverse --remove tcp:49523`
  and remove the test allowlist if no longer needed. No shared Ollama restart.

## Evidence boundaries

The JVM transport tests use a disposable certificate and actual TLS sockets.
The hosted emulator test uses synthetic files and a loopback HTTP substitute
for Ollama. It checks ordered JPEG digests and gallery writes/undo. The
substitute is host-side only. Neither test establishes model quality, runtime
isolation on a specific desktop or a working phone-to-Windows deployment.
The manually launched runner and an actual approved model need a separate
acceptance run. No remote recognition or identity lookup is provided.
