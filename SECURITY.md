# Security

WingShelf is an unofficial, local-first companion. GitHub distributes software and updates; it does not host or sync user libraries.

- New installations default to password-protected browser access. Paired Android devices use separate credentials. Password-free test mode is optional and allows reachable devices on an allowed local subnet to read the visible catalog and files.
- Metadata editing is disabled by default and must be explicitly enabled for the open library. The write endpoint requires native paired-device bearer authentication even in test mode. Browser sessions and cookie-only requests cannot write. Only approved metadata fields are accepted; no delete, file replacement, shell or arbitrary file interface is exposed.
- Keep the desktop service on a trusted private network. It uses local HTTP, not TLS. Do not forward the service port, expose it to the public internet, or use a public tunnel.
- Only install releases from the official WingShelf repository. The built-in updater verifies signed manifests and update payloads. Android also checks the installed signing identity.
- Do not share pairing codes, passwords, private IP addresses, library content, or access tokens in public reports.

## Reporting vulnerabilities

Use GitHub's private vulnerability reporting feature if available (Security tab → Report a vulnerability). Avoid posting exploitable details in public issues or discussions. For normal bugs, use the public issue templates and sanitized reproduction steps. WingShelf is voluntarily maintained, with no guaranteed response time or support commitment.
