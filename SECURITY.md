# Security Policy

## Supported Versions

Only the latest release receives security updates and LeatherTrust advisories:

| Component | Supported |
| :--- | :--- |
| Leather Client Launcher (`Launch/`) | Latest `1.2.x` release |
| Leather Companion & Bridge (`1.21.x`, `26.x`) | Latest signed manifest in `assets/mods/versions.json` |
| Leather Companion (`1.8.9`) | Archived / not supported |
| LeatherAuthBridge (`LeatherAuthBridge/`) | Latest release |

## Reporting a Vulnerability

Please do **not** open a public GitHub issue, pull request, or Discord thread for security vulnerabilities.

Instead, report it privately by emailing **hi@leatherclient.net** (or using GitHub's **Report a vulnerability** button in the Security tab) with:

- A clear description of the vulnerability and its impact
- Affected component and version
- Step-by-step reproduction instructions (or a minimal proof of concept)

## What to Expect

- We will review your report and respond as quickly as possible.
- Once confirmed, we will develop a fix, push a dual-key signed update if companion/bridge jars are affected, and issue a **LeatherTrust** security advisory (`https://api.leatherclient.net/security/<id>`) for critical issues so affected launchers alert users automatically.
- Please give us reasonable time to ship a fix before disclosing details publicly.

## Scope & Rules

- Good-faith security research and local testing on this source-available code is welcome (see Section 3(b) of [LICENSE.txt](LICENSE.txt)).
- Do not test against other users' accounts, run denial-of-service attacks against `api.leatherclient.net`, or access data that does not belong to you.
