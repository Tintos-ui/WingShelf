# Independent PC AI · proposal for security review

## Why the existing gate stays

Connect currently authorizes a specific device and Eagle library. Android MainActivity rejects standalone requests. The AI handler accepts reviewed PC item IDs and revisions, not phone files. The current private LAN transport is HTTP. Reusing it for mobile originals or prompts across libraries would expand access and expose content.

A successful loopback connection does not establish local inference. [List models](https://docs.ollama.com/api/tags) exposes digests and optional remote fields. [Show](https://docs.ollama.com/api-reference/show-model-details) describes capabilities. [Running models](https://docs.ollama.com/api/ps) reports current residency. Absence of remote fields, model names and an empty running list cannot prove local routing. Check selected name, digest, capabilities and absence of remote descriptors before each request and recheck after. A post-check can discard stale output, but cannot undo a disclosure. Keep the existing fail-closed status check before transmitting any text or pixels.

## Recommended isolation

Subject to approval, separate a user-started PC companion from Eagle. Leave the normal daemon and all system settings alone. Use an independently managed loopback instance with process-only OLLAMA_NO_CLOUD=1 and OLLAMA_HOST set to a distinct 127.0.0.1 endpoint, as described in the [FAQ](https://docs.ollama.com/faq). Verify process ownership and exclusive endpoint binding, reject a pre-existing listener, and require cloud.disabled=true from this instance. No redirects, proxy, automatic fallback, pulls, model creation, management routes or arbitrary endpoint configuration. Verify the installed binary and version support these controls first. Use an approved read-only snapshot of selected local models until concurrency, cleanup and model-store safety are demonstrated. Never run pruning or writes against the normal store. Allow one job, release idle models and report GPU contention or insufficient space. Never stop the ordinary daemon.

A separate AI pairing must confer no Eagle, filesystem, gallery or model-management rights. Require authenticated encrypted transport using a reviewed library, certificate binding verified by a one-time physical pairing and revocable per-device grants. No public listener or raw Ollama exposure. Decide whether an independent private-LAN listener is acceptable before implementation. Restrict local network scope, cap concurrent clients, reject replay and drop sessions on reset. Keep the existing Eagle route isolated.

## UI and tests

Show **Local AI** in every library with PC status, pairing, model choice and local text chat. Explain that an offline catalog still needs a reachable PC. Default to no context. On explicit selection, locally render up to four previews, remove metadata by re-encoding, bound dimensions and total bytes and show each exact preview, destination and model before Send. No hidden background transfers. Bind the result to the active library, item IDs, revisions and grant. Cancel on navigation, timeout, permission loss or background. Review suggestions individually before applying through existing authorized editors. No prompt or image logs.

Start with synthetic loopback fixtures for absent status, remote aliases, digest replacement, stopped daemon, port conflicts, cancellation and revoked pairing. Require zero inference requests on every rejected preflight. Test wrong PC, replay, network changes, simultaneous GPU use, read-only model store and cleanup in an isolated lab before a real opt-in test. No live inference or new service has been enabled by this proposal.

Visual embeddings require evidence of image input and a comparable vector output for the chosen model. Text or vision chat capability alone is insufficient. A separately approved caption comparison may suggest shared scene details but can hallucinate. No identity recognition, named-person matching, automatic grouping or writes. Check precision on generated variants and unrelated controls before proposing model changes.

## Synthetic preflight study

Run `node --test docs/spikes/independent-ai.test.mjs`. The in-memory model assumes independent trusted controls and makes zero network calls. Simulated mobile-library consent is single-use and pins the target PC, grant epoch, model digest, library, item, revision and hash of a reviewed two-pixel buffer. Tests reject mutable buffers, replay, unexpected destinations, unknown model identities and stale output. Cancellation cannot recall bytes already sent. The mock checks suppression of late output, not termination of GPU work.

A production spike must demonstrate both gates independently. Prove possession of the enrolled PC identity on an encrypted channel before any prompt. Prove local-only execution in a separately isolated worker with no outbound network path, including DNS, proxies and subprocesses. The LAN-facing companion must not offer generic forwarding. Verify denied egress with a controlled synthetic sink and an offline run with Eagle closed. Treat unknown isolation status as unavailable. Use short job deadlines and test termination plus revocation during decode and inference. Never accept isolation flags supplied by a client. No live daemon or OS security settings were used in this design model.

### Disposable Linux experiment

Run from docs/spikes with Python 3.12, OpenSSL 3 and libseccomp.so.2 using
`python -B -m unittest -v test_private_transfer`. No service listens. Fresh
test certificates simulate enrollment. TLS 1.3 authenticates both ends over
an in-process socket pair before a one-shot two-pixel sample is released.
The only worker response is its SHA-256. A disposable worker starts in
isolated Python mode with closed extra descriptors and an empty environment.
Before accepting bytes it installs a default-deny syscall filter, checks that
IPv4, IPv6 and Unix socket creation fail, then signals readiness. The parent
kills and reaps a delayed worker on cancellation, revocation or timeout.

This demonstrates transport and a minimal Linux hash worker. The pairing
ceremony, trusted provider inventory, revocation events and revision changes
are simulated. The peer host and launcher remain trusted. This filter does
not support a GPU runtime or prove Windows or Ollama isolation. No daemon,
models or user data are used. Keep the production gate unchanged pending
review of deployment, enrollment, revocation and process-tree isolation.

### Review and regression record

The initial isolated snapshot `b08d2de1a608e181e3ef5363a5434a81029595ab`
passed seven tests. Three Node tests modeled transport versus execution gates,
single-use reviewed bytes, and cancellation with stale responses. Four Linux
tests covered matching bytes under mutual TLS, impostors on both sides,
preflight rejection, and cancellation, timeout or context changes after send.

A synchronized two-caller test then reproduced two successful sends against
one approval. This revision admits one job at a time and atomically consumes
the approval before transfer. It checks a trusted mock model inventory, binds
the ready reply to the reviewed digest and rejects provider or revision
changes. Four additional Linux tests cover competing callers, a revoked
grant, unknown or remote provider metadata, and external revocation after
worker input. The last test kills and reaps the delayed worker. The sender
cannot retract data already transferred. Run the two suites above for all
eleven tests. No pairing UI, real LAN service or production provider has
been enabled.

### Standalone Android status and isolated fixture

Expose a standalone drawer entry only when the bundled native client advertises
the new capability. Keep the existing paired-library AI actions separate.
The release variant may describe unavailable pairing and local alternatives.
Only debug may offer a generated two-pixel sample. Preview before consent,
allow cancellation and suppress stale results on dismissal or library change.
Use a non-exported isolated Android test service, no network, file access,
model, permission or metadata writes. Verify the actual drawer, review,
cancellation, response and unchanged original on the API 37 emulator.
Inspect the release package for absence of the debug component.

### Windows feasibility and decision boundary

The Linux syscall experiment and the Android isolated service each exercise
a different part of the design. Neither establishes that a Windows inference
engine is offline. The TLS test also trusts pre-enrolled, disposable peers.
Neither test connects to the other, to Eagle, or to a real model.

A Windows feasibility test would first run a synthetic worker in an
[AppContainer](https://learn.microsoft.com/en-us/windows/win32/secauthz/appcontainer-isolation)
with no Internet, private network or server capabilities, no loopback
exemption and no inherited sockets. Pass fixed-size work through dedicated
restricted handles. Limit descendants with a non-breakaway
[Job Object](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects)
and terminate the job on cancellation, broker loss or revocation. Job
membership controls lifetime and resources. It does not enforce networking.
Verify denial against controlled IPv4, IPv6, DNS, proxy and local relay
sinks for the full worker tree before sending any bytes. Check model and
runtime integrity and grant read-only access to the selected model snapshot.

Ollama normally requires a local HTTP endpoint and may launch additional
runners. A no-network container may therefore prevent normal operation.
Test service startup, GPU access, runner containment, scratch storage and
concurrent resource use offline in a disposable Windows lab. A separate
process with [OLLAMA_NO_CLOUD](https://docs.ollama.com/faq) and a verified
cloud-disabled status would be additional protection. The existing shared
daemon must stay unchanged. If internal networking is necessary, stop for
review of a dedicated isolated environment or non-network runtime. Do not
grant a broad exemption or fall back to the shared daemon.

Before shipping, approve the separate PC broker, authenticated enrollment
and revocation UX, key custody, encrypted transport and enforcement for
all worker processes. Require separate device tests for actual reviewed
bytes, identity changes and revoked sessions. No such Windows service,
listener, or enrollment is part of this branch.
