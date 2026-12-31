# Local AI · development preview

This optional feature starts disabled. It uses an existing paired Eagle library and an installed Ollama service on the Connect PC. Use only a trusted private LAN. Existing Connect HTTP traffic including prompts, replies and images is unencrypted. Avoid sensitive content.

## On-device libraries

Open **Local AI → Libraries** to inspect existing connections or add a library. This closes the current dialog and discards any chat. Back returns without switching. A disconnected library requires pairing again. An offline PC must reconnect before model discovery.

The gallery entry shows the current local library and its unpaired status.
A paired Eagle library grants no access to phone files. Independent pairing
requires authenticated encrypted transport and proof of local-only execution.
A cloud-enabled shared Ollama daemon remains unsupported. Opening this page
does not change any settings or contact a server.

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
   device library. Temporary public certificates travel via the trusted emulator
   harness. The private client key stays in Android Keystore. A deliberately
   incorrect server certificate must fail before any sample transfer.
2. Approve the authenticated test peer, then cancel at review. The server must
   see zero sample bytes. Reconnect and explicitly approve the fixed red/blue
   sample once. Both peers require TLS 1.3 and check exact peer certificates.
3. The isolated worker restricts system calls before readiness. Only the fixed
   eight bytes can reach it. Verify the nonce and digest, revoke the session
   and reconnect with a new key. Inspect bridge.log and paired-runner.png in
   device-37. Never upload key material.

This verifies a disposable exchange, not a persistent pairing ceremony. A real
runner requires separately reviewed enrollment and key storage, revocation on
both devices, verified model provenance, and enforceable denial of network
egress for the actual inference worker. Do not install this test helper as a
service, expose Ollama, or change the shared daemon. No prompts, chat tests,
real media or Windows setup are part of this exercise.
