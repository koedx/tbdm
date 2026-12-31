---
supersedes: []
---
# A silent update that Shizuku doesn't answer goes on with Android's installer
What: 0.7.48, SoftFog Core 0.11.1.
- When Shizuku is ready but its install helper doesn't start within 30 s, the update goes to Android's installer. Before, it ended with "Update cancelled; nothing was installed." after 15 s.
- The session strip and Self-check → Installing updates say so ("Tap Update on Phone to finish (Shizuku's install helper didn't start within 30 s)").
- The "update ready" notification opens Android's confirmation.
Why: User (2026-12-31): updating the Android 14 phone (v0.7.40) from a session showed the download, then "update cancelled", with Shizuku running and silent install on. The cause is in SoftFog Core (its decision `20261231T0720Z-shizuku-timeout-is-no-cancel`).
UNVERIFIED: why the helper didn't start on that phone.
Self-check: `install-updates` names the reason. Tests: `HostUpdateTest`; SoftFog Core's `UpdaterTest`. No new setting, screen, operation or table.
