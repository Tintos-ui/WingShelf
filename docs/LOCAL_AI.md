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
