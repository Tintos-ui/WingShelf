# Reviewed frame input for an independent local runner

This isolated Linux experiment connects the [mutual TLS lab](../RUNNER_LAB.md)
to a disposable decoder. It exercises the input side of a potential local vision
provider. No inference, content tags, catalog edits or production service.

From the source checkout with Linux x86-64, Python 3.12, Pillow with JPEG,
PNG and animated WebP support, OpenSSL 3 and libseccomp.so.2 already available:

```sh
cd docs/spikes/isolated_frames
python3 -B -W error::ResourceWarning -m unittest -v test_frames
```

Use a disposable environment only. The tests use the three SHA-256-pinned
synthetic Auto Tagger files in the Android debug sources. They require no
user path, model, listener, configuration or account. Trust setup reuses
temporary test certificates and simulated confirmation. A changed worker
source must be reviewed before updating its pinned digest. A missing
dependency, unavailable sandbox or failed TLS handshake blocks transfer.

## What passes through the boundary

1. A single in-memory broker binds one approval to a library, item, revision,
   source digest and reviewed worker digest. The approval expires within
   30 seconds and is consumed even on failed dispatch. A new approval
   replaces a pending one. The local caller must cancel on scope changes.
2. Two TLS 1.3 peers authenticate over a local socket pair and check both
   certificate fingerprints. No port is opened. The child runs the exact
   checked script bytes in isolated Python mode with empty environment,
   closed extra descriptors and separate pipes. The broker waits for the
   child to report readiness before issuing a fresh challenge.
3. Before any media crosses TLS, the worker installs a default-deny Linux
   syscall filter and checks denial of IPv4, IPv6, Unix sockets and opening
   a file. The filter permits memory allocation, synchronization, reading
   and writing existing descriptors, signal return and exit. File opens,
   new sockets, process creation and execution remain unavailable. Limits
   include 256 MiB virtual address space, two CPU seconds, no core dumps
   and a three-second result deadline. Cancellation kills a running child
   and suppresses late results. The active slot requires confirmed cleanup.
4. The broker checks the echoed challenge, length and approved source digest.
   Only encoded image bytes reach the decoder pipe. It accepts at most
   64 KiB, 320 × 240 pixels and eight frames. A full RGB frame is available
   locally for a future reviewed provider. Only dimensions, frame start time
   and hashes leave the decoder. No provider URL, filenames, keys, model
   commands or gallery identifiers reach the child.
5. Tests verify every decoded RGB byte by hash for a still JPEG and PNG
   and the green, blue and red WebP frames at 0, 280 and 760 ms. Negative
   tests cover changed scope and bytes, tampered worker, wrong peers, expiry,
   replay, revocation, simultaneous dispatch, cancellation and an injected
   timeout followed by a fresh approval.

## Remaining gates

This lab trusts the host, interpreter, installed native decoder libraries
and local approval source. Pinning the worker script does not attest these
dependencies. Enrollment and both peers run on one machine. A long-lived
service would require a separate authenticated grant registry, persistent
revocation, independent peer verification and disconnect handling. Scope
is checked locally and is absent from the worker payload.

The allowed fixtures are opaque and have no EXIF orientation. No real media,
hardware, model accuracy, model provenance, GPU memory, Windows containment,
Android interoperability with this lab or remote host isolation was tested.
No model can be selected or launched here. Real inference requires separate
review of runtime and weights, process-tree isolation and egress denial on the
target platform. Keep existing production gates and shared Ollama unchanged.
See the [independent connection plan](../../superpowers/plans/2026-12-31-independent-ai.md).

## Auto Tagger adapter (development only)

Run both the decoder and adapter suites from this directory:

```sh
python3 -B -W error::ResourceWarning -m unittest -v test_frames test_tagger
```

`tagger.py` implements the [Ollama chat request](https://docs.ollama.com/api/chat)
and strict structured response validation for one approved still. The only
transport supplied here is the in-memory fake in `test_tagger.py`. It returns
fixed text even for different images. The test measures byte correspondence
and review policy only. It cannot measure model quality.

1. A dedicated runner owns one `Lab` and one `Tagger`. Inject
   `exchange(path, body, deadline, cancel)`, an independent
   `isolated_runtime(model)` measurement and `authorized(review)`. A trusted
   grant must check the exact enrolled peer, library, item, revision, image
   hash, approved model name/digest and runtime. A callback returning a
   caller-supplied hash is a simulation, never an acceptable production proof.
2. Call `review(scope, data, model)` with a pinned lab PNG or JPEG and
   display those exact bytes and identities locally. Require explicit
   affirmative input before `suggest(review, confirmed=True, cancel=event)`.
   A decline (omit confirmation), replacement or failed attempt consumes
   the pending review. The capability expires within 30 seconds.
3. The isolated decoder first verifies the approved fixture. The adapter
   checks cloud-disabled status, unique local inventory digest and vision
   plus completion capabilities. Only the original single approved still
   and fixed prompt enter the chat payload. The response must match the
   selected model, complete normally and pass policy and inventory rechecks.
   The adapter rejects remote wrappers, duplicate JSON keys, unknown output
   fields, oversized text and control characters. Reconfirm to retry.
4. Render the immutable proposal as untrusted plain text with source hash,
   decoded frame receipt and model identity. `merge_preview(existing)` shows
   proposed additions while keeping manual tags. There is no catalog write
   method. A future commit needs separate field review, authorization,
   revision validation and atomic undo.

`exchange` must return bounded JSON bytes, use GET for absent bodies and
POST otherwise, enforce the monotonic deadline, poll cancellation, and stop
before returning. The adapter checks between calls and rejects late replies.
It cannot interrupt a blocked callback or attest to runtime isolation itself.
The decoder sandbox does not cover the injected exchange. A future runner
must enforce process isolation, deny egress and prevent model swaps throughout
inference. Inventory rechecks alone cannot prove this. No transport for a
running daemon is included. Shared Ollama, production policy, model files,
animated input, Android UI and external connections are outside this experiment.
