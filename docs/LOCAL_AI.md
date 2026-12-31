# Local AI · development preview

This optional feature starts disabled. It uses an existing paired Eagle library and an installed Ollama service on the Connect PC. Use only a trusted private LAN. Existing Connect HTTP traffic including prompts, replies and images is unencrypted. Avoid sensitive content.

## Reconnecting after cancellation

When the phone disconnects during a library check, Connect releases the request slot. Late completion of the old check cannot send a cancelled prompt. Reconnect to the paired library and request the models again. If the grant has been revoked, enable it again in Connect. Rate limits still apply to cancelled jobs.

## Enable one session

1. Verify [local-only Ollama](https://docs.ollama.com/cloud) on the PC. Connect requires 127.0.0.1:11434 to report `cloud.disabled: true` at the experimental `/api/status` endpoint. Missing status blocks use. WingShelf never changes settings or downloads models.
2. In Connect → Devices choose **Allow local AI** for one paired phone. It can see names and digests and use the current eligible local models in this library until revoked or Connect stops. Choose **Stop local AI** or unpair to revoke. Reauthorize after changing the installed set.
3. On Android open Settings → Privacy → **Local AI · Models and chat**. Find a model and check its name and digest prefix. Only the current message goes to the model. Recent replies stay in the dialog. Clear chat or close it to discard them. Backgrounding closes the dialog.
4. From a connected JPEG or PNG choose **Suggest metadata** and select a vision model. **Load PC image** requests a small file, possibly the original. Review the image and original or thumbnail label. **Analyze this image** allows local inference using those exact PC bytes including embedded metadata. The phone sends the selected item ID and reviewed revision with the model choice. No phone file is uploaded. Select text to copy individual suggestions into the existing editor. Review them before saving. Nothing is applied automatically.

## Limits and evidence

- No automatic context, user-supplied file paths or provider URLs. Trust the local daemon. Checks before and after inference detect model drift but cannot make the daemon immutable.
- One job at a time, 20 requests per phone per minute. Static JPEG or PNG up to 512 KiB, 4,096 pixels per side and 4,194,304 pixels total. Larger items need a smaller available preview. Android prompts are limited to 4,096 characters. Generation is limited to 512 tokens and 30 seconds. Cancel discards late results. GPU cancellation depends on the daemon.
- Test Lab uses synthetic media and a simulated provider. Loopback HTTP tests cover redirects, oversize responses, revocation and retry. Before distribution check the paired route with a synthetic picture and real local model. Verify offline recovery and resource use. Keep real user content out of test logs.

See the [implementation plan](superpowers/plans/2026-12-31-local-ai.md) and [evidence map](../test-lab/versions/0.10.7.json).
