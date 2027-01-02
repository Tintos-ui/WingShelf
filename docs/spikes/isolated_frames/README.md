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

## Process isolation test

Run `python3 -B -W error::ResourceWarning -m unittest test_frames test_tagger test_isolated_provider` on the disposable Linux host described above. No listener or network endpoint is opened. A child starts from pinned source with an empty environment and closed descriptors except for its standard streams. It installs the decoder's syscall allowlist before signaling readiness. The host checks for an additional seccomp filter, monitors process lifetime and terminates the child on cancellation, protocol error or timeout. Tests compare the pixel digest produced inside the separate child with the authenticated decoder receipt. No filename, library name, item identifier or prompt from a user enters the request.

This measures a deterministic RGB function on two neutral samples. The child implements just the four request shapes needed for the Ollama contract over framed pipes. The advertised test identity and capability responses cannot attest to a real vision model. The measured source and filter count assume a trusted Linux parent and interpreter. They do not constitute remote attestation. The gate for an actual PC remains closed. A dedicated runtime would need verified executable and weight provenance, a resource and network policy covering its descendants and GPU operations, and a separately reviewed enrollment lifecycle. Do not point this test at the shared daemon.

## Five sampled frames for one short action

`python3 -B -m unittest -v test_action` uses two pinned, generated 3.6-second GIFs. Both open on the same robot, envelope and box. Four later frames are reversed between the clips. The opt-in short-action-en contract requests 3–5 English sentences about the main action, with abstention on unclear motion. It is independent of UI language. A still cannot enter this preset.

The authenticated sandbox returns composition digests at 0, 720, 1440, 2160 and 2880 ms. The lab can only create payloads from the two fixed synthetic GIFs. It checks all five decoded pixel arrays against the receipt, strips metadata and passes five PNGs in order. A separate process returns a measurement of the ordered frames. The tests reject mismatched or missing frames and check that the two final digests differ. The worker is a pixel probe, **not** a description generator. Before enabling actual model inference, test whether a reviewed, isolated vision model correctly describes the two opposite actions without filename clues. No description quality has been established. Regeneration with make_action.py is for source review only. Review changes in Pillow output before changing any fixture digest.

## Controlled motion inference

Run `python3 -B -m unittest -v test_motion test_action test_isolated_provider` in this directory.
An optional, pinned Linux child fits a five-neighbour classifier on 675 synthetic linear
and arcing marker trajectories. Input is the decoded sequence, with a colour mask for
one orange marker. The first image is a shared poster. The estimator uses displacements
over the remaining four frames. It abstains on missing or ambiguous evidence. The
poster's presence alone never authorizes a request. The tagger returns a merge preview
and never saves tags.

The two robot clips were development cases that motivated including arcs. They are
not a blind validation set. Shifted circle sequences, static frames and reversed motion
are controls. This test only distinguishes two motion directions under controlled
conditions. It cannot infer the meaning of the action, recognize subjects, or describe
ordinary collections. The API envelope is simulated. No Ollama instance, model weights,
user media or app integration are involved. Production standalone tagging stays disabled.
