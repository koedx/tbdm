---
supersedes: []
---
# Main refills the checks' Gradle cache when it skips the checks
What: when `checks` on `main` finds the files already checked, a separate job `cache` runs the same Gradle tasks and saves the Gradle cache under the `checks` job's name. Nothing waits for it, and publishing doesn't depend on it.
Why: replaces the limit stated in 20261230T0719Z-faster-ci. Pull requests can only read caches saved on `main`, and `main` almost always skips the checks, so `checks` would never have saved one: once the old single job's cache expired, each pull request would have started from the release build's cache and downloaded lint and test libraries and rebuilt SoftFog Core's debug variant again.
Self-check: no self-check: it changes only how the app is built. No new setting, screen, operation or table.
