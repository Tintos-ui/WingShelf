# Local AI · development preview

This optional feature starts disabled. It uses an existing paired Eagle library and an installed Ollama service on the Connect PC. Use only a trusted private LAN. Existing Connect HTTP traffic including prompts, replies and images is unencrypted. Avoid sensitive content.

## On-device libraries

Open **Local AI → Libraries** to inspect existing connections or add a library. This closes the current dialog and discards any chat. Back returns without switching. A disconnected library requires pairing again. An offline PC must reconnect before model discovery.

The gallery entry shows the local library and its unpaired status. In 0.10.53
**Local AI → Test USB** checks one session on Android 10 or newer. Enter a
private invitation from a trusted isolated runner. Verify the model and digest
prefix before loading. This can consume PC memory. Loading ends the connection.
This mode has no image or prompt permission. It does not enable Auto Tagger.

The [runner](../tools/vision/README.md) requires Linux Ollama in its own
network namespace. Having Windows Ollama or WSL alone is insufficient.
No automatic installation, discovery, downloads or changes to the shared
daemon are performed. Stop if the isolation or prerequisites are missing.
A paired Eagle library grants no access to phone files. Independent pairing
requires authenticated encrypted transport and proof of local-only execution.
A cloud-enabled shared Ollama daemon remains unsupported. Opening this page
does not contact a server until you explicitly connect.

In debug builds on API 35 or later, **Review sample** verifies an explicit,
non-exported isolated Android service before offering two generated pixels.
The service receives no library identifier. The UI binds a one-use request
to the active library, isolated UID, challenge and exact reviewed bytes for
up to one minute. Cancel before dispatch sends no pixels. Results can be
edited, merged into a temporary example and undone. Leaving the screen
discards the session. This measures colors only. It establishes neither PC
enrollment nor model quality. The separate six-file Auto Tagger remains a lab.

## Reconnecting after cancellation

When the phone disconnects during a library check, Connect releases the request slot. Late completion of the old check cannot send a cancelled prompt. Reconnect to the paired library and request the models again. If the grant has been revoked, enable it again in Connect. Rate limits still apply to cancelled jobs.

## Enable one session

1. Verify [local-only Ollama](https://docs.ollama.com/cloud) on the PC. Connect requires 127.0.0.1:11434 to report `cloud.disabled: true` at the experimental `/api/status` endpoint. Missing status blocks use. WingShelf never changes settings or downloads models.
2. In Connect → Devices choose **Allow local AI** for one paired phone. It can see names and digests and use the current eligible local models in this library until revoked or Connect stops. Choose **Stop local AI** or unpair to revoke. Reauthorize after changing the installed set.
3. On Android open **Local AI · PC library** in the gallery menu or Settings → Privacy → **Local AI · Models and chat**. Find a model and check its name and digest prefix. Only the current message goes to the model. Recent replies stay in the dialog. Clear chat or close it to discard them. Backgrounding closes the dialog.
4. From a connected JPEG or PNG choose **Suggest metadata** and select a vision model. **Load PC image** requests a small file, possibly the original. Review the image and original or thumbnail label. **Analyze this image** allows local inference using those exact PC bytes including embedded metadata. The phone sends the selected item ID and reviewed revision with the model choice. No phone file is uploaded. Select text to copy individual suggestions into the existing editor. Review them before saving. Nothing is applied automatically.

## Review several PC images

In a connected Eagle gallery on Android, use **Select & manage** to select two to four loaded JPEG or PNG items. Open **More selection actions → Review with local AI**. Both the Connect viewer and Android app need build 927 or later. Offline copies, restored-only items and on-device libraries are excluded.

1. Choose an authorized local vision model. **Review selected images** requests PC previews in selection order. Each preview can be the original, including embedded metadata. Use a trusted private LAN because the existing connection is unencrypted.
2. Choose **Include image** or **Skip image** on each preview. Check the approved IDs and model. **Review again** revisits included items. Close and restart to change a skipped choice.
3. **Analyze approved images** sends one approved ID and its byte revision at a time to Connect. The local model receives the corresponding PC image. The phone never uploads a file. Watch the current ID and remaining count. Cancel stops the queue and discards late replies.
4. Check the title, description and tags under each ID and model digest. Select and copy text into the existing editor manually. Confirm the destination item before saving. No edit, tag or Eagle write happens in this dialog.

An error pauses the queue. Completed suggestions stay available in the dialog while it remains open. **Retry review** requires fresh approvals for unfinished images. An unavailable preview can be skipped. If the library connection is lost, reopen the selection after reconnecting. Closing or backgrounding clears the dialog. See the [queue plan](superpowers/plans/2026-12-31-review-queue.md) and [build 927 evidence map](../test-lab/versions/0.10.25.json).

## Limits and evidence

- No automatic context, user-supplied file paths or provider URLs. Trust the local daemon. Checks before and after inference detect model drift but cannot make the daemon immutable.
- One job at a time, 20 requests per phone per minute. Static JPEG or PNG up to 512 KiB, 4,096 pixels per side and 4,194,304 pixels total. Larger items need a smaller available preview. Android prompts are limited to 4,096 characters. Generation is limited to 512 tokens and 30 seconds. Cancel discards late results. GPU cancellation depends on the daemon.
- Test Lab uses synthetic media and a simulated provider. Loopback HTTP tests cover redirects, oversize responses, revocation and retry. Before distribution check the paired route with a synthetic picture and real local model. Verify offline recovery and resource use. Keep real user content out of test logs.

See the [implementation plan](superpowers/plans/2026-12-31-local-ai.md) and [evidence map](../test-lab/versions/0.10.7.json).

## Independent connection proposal

See the [separate security review plan](superpowers/plans/2026-12-31-independent-ai.md). Independent PC pairing and sending phone previews are proposals only. An installed model with a digest does not establish offline inference. The existing cloud-disabled gate still applies.

## On-device libraries · experimental branch

Open the library drawer and choose **Local AI · Not paired**. This screen
explains the unavailable connection. A library created on Android cannot use
a PC library's grant. The release variant contains no test service.

In the debug build, **Review sample** shows a fixed red and blue pixel pair.
**Run sample once** compares those eight bytes with a reply from an isolated
Android process. Cancel review, cancel the pending test or leave the app to
discard it. No library item, file picker, metadata change, AI inference or
network connection is involved. See the [separate PC design and test
limits](superpowers/plans/2026-12-31-independent-ai.md).

## Synthetic review and pairing checks (0.10.33)

In the debug sample catalog, choose **Include in batch** for each reviewed
proposal. Editing a marked proposal clears that choice. Two or more marked
items enable a group action with a count and explicit replacement warning
for tag replacement. All revisions and edits are validated before applying.
Undo restores the group. Closing discards the sample catalog.

The separate Linux lab uses temporary mutually authenticated TLS 1.3 peers
over an in-process socket pair. Both public certificate fingerprints must
match the reviewed pair, including on the actual TLS sockets. A one-minute
grant, worker isolation, revision, provider and reviewed-byte checks still
apply. Out-of-band review is simulated. No production enrollment, PC runtime
or model is installed. The release app has no sample service.

Run from the project root with the existing lab dependencies:

```sh
(cd docs/spikes && python -m unittest test_private_transfer)
node docs/spikes/independent-ai.test.mjs
node docs/spikes/auto-tagger.test.mjs
python docs/spikes/test_auto_tagger.py
```

## Disposable Android transport lab · Build 936

This is a development test, unavailable in the signed app. Run WingShelf Test
Lab on a disposable hosted runner at the reviewed commit. The existing API 37
standalone stage runs the actual debug gallery and an ephemeral Python TLS
server (OpenSSL, libseccomp, ADB). It listens only on runner loopback, reached
via the emulator alias. No user PC, real service, address input or model needed.

1. The instrumentation-only switch exposes **Pair test runner** for the current
   device library. The test driver types a simulated invitation using an ADB-fed
   private test file in place of reading a separate screen. The app itself
   accepts only a typed port, full SHA-256 fingerprint and one-time random
   128-bit token. It shows the fingerprint before connecting. It fetches
   public DER from the fixed emulator host, compares the full pin, verifies
   TLS and the host IP, then registers the public Android Keystore certificate
   with the token inside TLS. No client certificate file is exchanged through
   ADB. Wrong pins and stale tokens must fail before sample transfer.
2. Approve the authenticated test peer, then cancel at review. The server must
   see zero sample bytes. Reconnect and explicitly approve the fixed red/blue
   sample once. Both peers require TLS 1.3 and check exact peer certificates.
3. The isolated worker restricts system calls before readiness. Only the fixed
   eight bytes can reach it. Verify the nonce and digest, revoke the session
   and reconnect with a new key. Inspect bridge.log and paired-runner.png in
   device-37. Never upload key material.

The disposable exchange does not establish production enrollment. A real
runner requires separately reviewed enrollment and key storage, revocation on
both devices, verified model provenance, and enforceable denial of network
egress for the actual inference worker. Do not install this test helper as a
service, expose Ollama, or change the shared daemon. No prompts, chat tests,
real media or Windows setup are part of this exercise.


### Invitation test and production boundaries (0.10.35)

On a disposable GitHub-hosted Linux runner use the repository Test Lab workflow
and its API 37 stage. Keep the SDK, Python and emulator setup pinned as in that
workflow. The standalone stage starts scripts/ci/bridge_fixture.py, binds an
ephemeral loopback socket and invokes DeviceLabTest.enterRunnerInvitation.
Check bridge.log for wrong pin, stale token, cancellation and two verified
receipts. Do not deploy this test server. It requires the test harness.

Each invitation permits one registration attempt within 30 seconds. The
runner consumes it before requiring mutual TLS with the enrolled certificate.
Each new enrollment uses a fresh phone key. The existing foreground, library,
reviewed-byte and nonce checks apply. Leaving or revoking ends that session.
A dropped connection requires fresh consent. There is no automatic retry, LAN scanning or model selection in this experiment.

For a real runner, show the invitation only on an authenticated local console.
Compare the complete fingerprint independently on both displays and approve
the new phone key at the runner. A stolen invitation could race the legitimate
phone. Never log it. Require expiring, rate-limited registration, durable
per-device denial and per-library grants, key rotation with re-enrollment,
and explicit confirmation before sending reviewed bytes. The emulator input
channel cannot prove independent human verification. Production stays
blocked until that ceremony and offline model containment are independently
tested. Keep the shared daemon unchanged.


### Short-lived saved peer (debug lab only)

After verifying a receipt, choose **Remember test peer for 5 minutes**.
This keeps the Android Keystore key and a private no-backup record containing
the port, server fingerprint, monotonic creation time, boot count and random
identifier. The alias binds this record to the device library. No invitation
token, per-transfer grant, private key bytes, model inputs or library name go
into the record. Only a fixed emulator host and generated sample are accepted.

Reopen Local AI and explicitly reconnect. Changed server certificates fail
before client authentication. Authenticate again with the existing key and
review the transfer anew. Revoking the current grant ends only that request.
**Forget test runner** removes the local binding and key. A fresh invitation
creates a different key. On expiry or reboot the app refuses reuse. Forget
the expired record manually. Clearing the disposable emulator removes lab state.

Test scope is activity recreation on one boot. Process death, Windows service
persistence, remote revocation and independent human fingerprint verification
remain separate production gates. An interrupted write could leave an unused
Keystore alias. Production requires key lifecycle cleanup, explicit server-side
rejection and revocation of previous enrollments, and independent review of
the isolation boundary before any real file or inference is permitted.

## Development candidate after 0.10.53

From a phone library's home screen choose **Auto Tagger · Local preview**.
Search titles or tags and select one to four items. The count includes checked
items hidden by the current search. Review the still, GIF frames or sampled video
times, then change the selection or close to discard. Only supported originals
in the active library are eligible. Close the preview before changing libraries.
This entry works without Eagle or any PC. Inference remains unavailable in the
normal build. The USB connection check remains a separate action.

With the development-only USB flag, a trusted test runner can receive the
reviewed JPEGs after model verification and a separate explicit send. Include
items individually, edit suggestions and enable each desired replacement.
Tags merge by default. The final summary shows exactly which items and fields
will change. Undo is available before another edit in this library. Changing
a catalog revision invalidates the review. The synthetic provider is a test
program outside both APKs and produces fixed replies without model inference.

### Hybrid capability boundaries

Local tagging, title and description suggestions and a future visual index
require a local model. Enabling future web search in chat must grant no access
to previews or the index. Search for new media and reverse image lookup each
require a separate deliberate action, a visible destination and a review of
the exact query or selected image. Import proposals need their own review.
No online action is part of this preview.

A possible future runner for Ollama 0.40.26 would advertise a separate
versioned local execution policy at authenticated model discovery. A pending
design requires the runner to validate the complete installed manifest digest,
GGUF and vision projector, reject remote wrappers and map the selected
allowlisted digest to `sha256:<64 lowercase hex digits>:local` server-side.
Use the same pinned identity for load and inference. Revalidate it at request
time and on return. Reject unsupported resolver versions, missing or ambiguous
local files, fallback, redirects, downloads, external tools and mismatched
responses. A label or short digest in the UI is insufficient. The current
client displays a prefix but binds the full digest. Adding policy information
requires a negotiated protocol revision because existing clients validate the
model list strictly. Unknown policies must leave media transfer disabled.

A local resolver alone does not prove network isolation. The existing isolated
runner and release restrictions remain in force. The target design leaves the
shared daemon's cloud setting unchanged. Test both positive and negative
requests against the exact supported version before any production approval.

### Compatibility review of the Windows experiment

The independently supplied digest contract (SHA-256
`594c441ec30f5b1571282acc5d1339f52fe385ab585f2360416873f4b713c32d`)
checks a normalized single-image POST to loopback `/api/generate`, the
lowercase full selector echoed in `model`, a completed stop and plain text
`response` limited to 256 characters. Its fixed architecture and manifest,
weight and projector hashes belong to one test model only.

The current bridge instead loads via `/api/chat` with empty messages, then
submits one to three JPEG previews with a structured schema and reads
`message.content`. A successful generate test cannot attest either call.
Keep the Windows experiment separate pending these checks.

* Pair first. Negotiate the execution policy, protocol version, expiry and
  allowed operations on the pinned, mutually authenticated channel. Bind a
  runner-side verified manifest and projector to the session. Reject an
  unknown contract, a changed digest or an unapproved capability.
* The phone sends the selected list entry back unchanged. The runner resolves
  the full digest internally. Never accept a client-supplied URL, prompt,
  model override, arbitrary tools or a pull request. Require the exact
  selector in both load and inference responses.
* Prove one-image and multi-image calls for that resolver, including a cold
  start, cancellation, malformed results, offline, policy loss and model swap.
  For chat, validate the assistant role and strict JSON with only title
  (120), description (500) and up to 12 tags (48 each). A generate adapter
  would need its own reviewed schema, size bound and distinct load semantics.
  Do not reinterpret free text as a successful metadata reply.
* Verify the request reaches only the approved local model, including when
  shared cloud features are available, before granting access to private
  previews. A future web action requires independent consent and must not
  inherit any local tagging permissions.

### Independent Windows transport experiment

The Windows loopback proof used a synthetic single-image client. Its proposed
v1 inspect contract accepts one JPEG or PNG (1 MiB maximum), its checksum,
a fresh request ID and a locally verified full manifest digest. It is not
wire-compatible with the Android session that lists models, loads one
and reviews multiple JPEG frames. A short unstructured answer cannot
safely populate title, description and tag fields.

For a cross-device trial, agree on a versioned schema and prove a single
explicitly approved synthetic JPEG first. Pin the server fingerprint at
one-time enrollment, prove Android Keystore key possession and bind grants
to the client certificate, library and reviewed content. Require mutual TLS
for media, enforce replay and size limits before decoding, and test expiry,
revocation and cancellation during inference. Reject incompatible versions
or capabilities without falling back to HTTP or a name-based resolver.
Only after separate authorization, allow one temporary bridge listener on
one private Wi-Fi address, restricted to the test phone on a private network
profile. Keep Ollama on loopback. Remove the rule, listener and test grant
afterward. No LAN exposure or Windows configuration is part of this patch.

## Role and capability boundary

The phone routes an operation deterministically. A model alias, free-form response or prompt cannot choose the next operation. Each connection has one role and one selected name and full digest from that authenticated peer. The VisionLink v1 list is for vision only. A duplicate name, unlisted choice, changed digest or unsupported role fails locally. The peer must independently verify the installed model and policy before loading it. A successful model load grants no access to media.

| Role | Input after explicit review | Additional preconditions |
| --- | --- | --- |
| Vision | Bounded JPEG samples | Vision support, verified projector and structured response |
| Chat | Text and individually approved references | Bound context grant and advertised chat capability |
| Writing | Text and selected context | User-selected writing model, no implied vision or tools |
| Text embedding | Reviewed captions or query text | Verified dimension, recipe, digest and version namespace |

Only Vision is routable through v1. Media review remains development-only. Chat, writing and text embeddings require separate versioned contracts. A caption index describes text similarity. Comparing a query directly to image vectors needs a verified shared encoder. Neither route supplies automatic identities.

Future defaults belong to the library and trusted peer. Store the role and validated model identity, never a live grant. A changed digest, protocol, namespace, library or peer requires a fresh choice. The PC schedules one active GPU request and services short cancellable batches. Recheck grants before every item and when applying a result. Do not evict other applications' models. An unavailable role never falls back to another model or online service. Search, reverse-image lookup and media resolution are separate tools with distinct user-visible transfer consent, independent of local model selection.

### Prepare a library question offline

In a nonempty on-device library on Android 10 or newer, open **Library chat · Prepare sources**.
The first page reports eligible local media and how many have descriptions. Search uses a local
text projection, including exact IDs, titles, tags and descriptions. Multiple words may match
different fields. The page shows up to eight hits. Narrow a query to find a specific record.
The projection uses up to 96 title characters, 320 description characters and eight tags
of up to 48 characters. Catalogs above 4,096 rows are scanned on demand without retaining
a second full set of projected records. The underlying catalog reader still parses the document.

Pick up to four sources and explicitly select the fields to quote. Review the question and
numbered excerpts together. Removing a source renumbers the rest. Discarding, leaving the
activity or changing the active library ends the draft. The catalog and trash revisions are
checked before the preview. No model or tool receives this text. Embedded links within selected
text remain visible. No file bytes, separate source URL fields or revision identifiers are attached.

The model roles screen distinguishes vision, caption embedding, chat and writing. The draft has
no paired provider, inferred answers, model fallback, semantic ranking or web tools. A caption
count measures metadata coverage only. A future index needs a verified model digest, dimension
and library revision. A future chat request needs a separate review and authenticated transport.

### Local description coverage

Use **With description** or **Missing description** to narrow the metadata results. Both filters
work without a provider. **Reset search** clears the text and the active filter. The cached
description filter appears only when the current library has matching entries in an existing
private caption database. Cache coverage counts all stored model versions. It cannot establish
a connected model or enable semantic queries.

The local reader checks the current catalog and trash revisions before using a derived index.
When the draft opens, removed items, hidden items, incomplete files, changed media revisions
and edited descriptions invalidate previous whole-item entries. Changing tags alone preserves
the description embedding. The query contract requires independently verified embedding
identity and a matching processing version. No raw captions or queries enter the SQLite database.
There is no background model connection, vector generation or online search in this change.
