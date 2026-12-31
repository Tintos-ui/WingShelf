# WingShelf isolated runner checks

Use a disposable Linux x86-64 workspace with Python 3.12, OpenSSL 3 and
libseccomp.so.2 already available. No installation or administrator access is
required. Do not use real keys, models, accounts or libraries. This package
tests synthetic input and local socket pairs. It provides no production service,
model, LAN listener or Windows installer.

1. Extract the private test archive into an empty temporary directory and
   change into that directory. Verify its supplied SHA-256 before extraction.
2. Run `sha256sum -c SHA256SUMS.txt` in the extracted package.
3. Run `python3 -B -m unittest -v test_private_transfer` from that directory
   (or from docs/spikes in a reviewed source checkout). Expect eleven tests.
   A missing OpenSSL executable or denied seccomp setup must fail the test.
   Do not disable the restrictions.
4. Close the disposable environment and remove only the extracted directory.
   No service, persistent certificates or user configuration is installed.

The separate API 37 test requires the exact repository checkout, Android SDK,
hosted emulator and Test Lab workflow. See docs/LOCAL_AI.md in that checkout.
The Linux tests do not stand in for Android enrollment or real inference.
