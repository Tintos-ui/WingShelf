# WingShelf shared Android viewer and managed service

This directory contains the paired-only service launched by WingShelf Connect, shared live/offline Android viewer assets, and synthetic test fixtures.

The standalone PC browser viewer and its Windows launchers were retired in v0.8.2. Start the production service from the Eagle plugin. Assets, media and catalog endpoints require a valid paired-device credential; a one-time pairing code is issued in the plugin. Legacy browser authentication paths remain in isolated test fixtures for regression coverage and are disabled in production.

Use `npm test` to run the Node test suite. For local browser layout testing only, start `node test/browser/serve.mjs` (synthetic media and no actual Eagle library), then run `python test/browser/v082.py <fixture-url>` with Playwright and a Chromium executable. Never run an anonymous test service against a real library.
