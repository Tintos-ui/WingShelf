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
