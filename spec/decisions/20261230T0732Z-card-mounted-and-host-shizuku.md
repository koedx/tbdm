---
supersedes: []
---
# Android says which cards are in; the host's silent install is a session setting
What: 0.7.39.
- Whether a card is attached comes from `StorageManager`'s mounted volumes. A card's folder existing no longer counts, and a card that isn't mounted has no free space figure.
- Files added again also lose a rule set on the file itself that points at a card that is out, without needing a saved record. The log says why added files keep a folder of their own.
- When no file moves and the default folder stays, a storage check that doesn't answer within 20 s no longer stops Move to….
- On Android 10, a write test that fails because nobody picked the card's folder in Android's picker says to pick it on the device that holds the card: an attached device can't give a SAF grant.
- `silentInstall` is a session setting: Settings shows SoftFog Core's Shizuku switch, and an attached Owner sees and sets the host's, with Shizuku's state there. The reply to a host update and the strip say whether someone must tap Update on the host, and why.
Why: User (2026-12-30): with 0.7.38 the files still went to the wrong place. The host's log shows them queued with no "isn't attached" line, so the old card was taken for attached or the files had no saved record; both are covered. The same log shows rules-only moves refused because the card didn't answer in 20 s. The user also asked whether the host's Shizuku setting can be seen and set while attached, and why the strip asked for a tap.
UNVERIFIED: that the removed card's folder stays on the host; that Shizuku's dialog opens on the host while TBxDM is in the background.
Rejected: showing the host's About while attached (its updater and licences belong to the running app; the strip already carries the host's update actions).
Self-check: `write-test` uses the same attached test; `install-updates` already shows the switch and Shizuku's state. Tests: `DestinationRulesTest`, `RelocationTest`, `HostUpdateTest`, `StorageTest`, `SettingsSyncTest`. `SessionParity`: the host update's reason changes; no new screen, operation or table.
