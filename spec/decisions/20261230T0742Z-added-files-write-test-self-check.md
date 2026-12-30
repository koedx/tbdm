---
supersedes: []
---
# Added files never wait for a card that is out; the self-check fills in as it runs
What: 0.7.40.
- Every file the user adds whose destination is on storage that isn't attached gets a `FOLLOW_DEFAULT` rule, whether or not it was saved before. This widens 20261230T0630Z-download-again-detached-card and 20261230T0732Z-card-mounted-and-host-shizuku, which kept torrent and folder rules for files never saved. Rules on the torrent or folder stay for the files not added.
- After a write, the volumes check and a copy between volumes read the size again for up to 3 s. A late size passes with a note. A size that stays wrong is a Problem that says how many bytes can be read back.
- The self-check lists every check from the start, marks the running one with what it does, and shows results as they are found. An attached device asks the host for one check at a time.
- Hosting's check lists the addresses of a phone that shares its internet, and isn't a Check while a device is attached.
Why: User (2026-12-30), with the host's self-check report (Android 14): it lists both old cards as not attached, so 0.7.38 didn't take them for attached, as assumed in 20261230T0732Z; the rule kept for files without a saved record is the case left (UNVERIFIED: the log didn't say which rule applied). The write test read a size of 0 after writing 64 KiB, on internal storage and on the card. Hosting said "No local network" with a device attached. The user asked for a skeleton of the report with the running stage, instead of a blank screen under a bar.
Rejected: a new protocol frame for progress (one request per check needs none, and an older host still answers); running checks in parallel (the write test and TorBox's answer would disturb each other's times on a slow device).
Self-check: `write-test` and `hosting` change as above. Tests: `DestinationRulesTest`, `StorageTest`, `SelfCheckRunTest`. `SessionParity`: no new screen, operation or table. No new setting.
