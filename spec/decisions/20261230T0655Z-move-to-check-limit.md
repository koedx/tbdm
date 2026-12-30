---
supersedes: []
---
# The check before Move to… has a time limit
What: 0.7.38. The write and space checks before Move to… and a new default folder run on their own thread for at most 20 s; after that the dialog says the storage didn't answer and nothing changes. Move to… → Default folder with no file to move skips the write test. Cancel gives up a check on this device, so it can't apply later. The check, its size and its duration are logged under "Destination".
Why: User (2026-12-30): Move to… → Default folder on an attached SD card stayed on "Checking…". The checks had no limit, and a blocked file call on a card can't be interrupted. What blocked it is unknown (UNVERIFIED: Android scanning the new card, or a download writing to it).
Limits: on an attached session, Cancel only closes the dialog; the host finishes its check and says what it did.
Self-check: no new check: `write-test` already tests the same folders. `RelocationTest` covers when the test is needed and the limit. `SessionParity`: no new screen, operation or table. No new setting.
