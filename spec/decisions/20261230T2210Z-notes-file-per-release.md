---
supersedes: []
---
# One notes file per release, and the newest sets the version
What: 0.7.46.
- `CHANGELOG.md` is replaced by `changelog/X.Y.Z.md`, one file per release (`12-updates.md`, Releases). The newest file sets `APP_VERSION` and `REVISION_DATE`, which are no longer written in `app/build.gradle.kts`. CI checks the files, and the build joins them for About.
- The old Unreleased section, 208 changes since 0.5.0, is split into the 66 versions they came with. Version and date come from git: the first commit on main that had the line. Each got a one-line summary; highlights that only repeated a line of the same version were dropped. 0.7.0's one change had been reworded in 0.7.1 and was put back by hand.
- "Safer pairing", a 0.6.5 change that a mass edit had copied into 24 older sections, is removed from them.
- SoftFog Core 0.11.0: Full changelog as summaries with a breadcrumb, position readout and outline (softfog 20261230T2205Z-notes-files-and-position).
Why: User (2026-12-30): the entry for 0.7.41 was "massive", with no dates or versions in it. Only a stable release closed Unreleased, and tbdm has had only dev builds since 0.5.0. Design approved on a decision card the same day. 16 of 19 past merges had conflicted in `CHANGELOG.md` and 14 in the version line; both are now one file name.
Rejected: closing a `CHANGELOG.md` section with every version (keeps the conflicts). A commit after each merge that joins fragments (one more commit and build per change).
Self-check: no self-check; CI refuses a bad notes file before a build exists. Session parity: unchanged, the changelog is always this device's own.
