---
supersedes: []
---
# Show rules get a tester and builder, and a place in Settings
What: 0.7.43.
- Settings → Tidy paths → Show rules lists the rules in the order they are tried, with what each matches now; drag to reorder, tap to edit, + for a new one, ⋮ Forget. An edited rule keeps its place (before, an edit moved it to the end).
- A rule opens in the rule tester: Test on the library's own names, Build from the pieces of a real name, Explain, Reference (`17-auto-sorting.md`, Rule tester). Collect into show… → Advanced opens the same screen instead of a bare pattern field.
- `ShowRule` gains `examples`: names marked "must match" or "must not". Older versions ignore the field, and drop it when they save rules.
- A pattern is saved only when it can be read, compiles on the device, and is fast on names grown a few characters at a time.
Why: User (2026-12-28): a regex tester and builder like regex101.com for the parsing. Mockup approved 2026-12-30 ("lgtm"). Android's regex engine has no time limit and can't be interrupted, and rules run when downloads start, so a slow pattern has to be refused before it is stored.
Rejected: opening regex101.com (needs internet, sends the user's file names to a website, and tests another engine). Running patterns in a process that can be killed (heavy on a low-RAM tablet, and sorting would still hang). A tester for the built-in name parser: its rules are frozen, since the places of files on disk follow from them.
Self-check: `show-folders` also reports a saved rule that can hang and one that does otherwise than its marked names say. Tests: `RuleTestTest`, `PatternExplainTest`, `PatternBuilderTest`, `PatternReferenceTest`. Settings: `showRules` in `SettingsRegistry`, Settings and `22-settings.md`; not sent as a setting value, since an attached Owner changes rules through `setShows`. `SessionParity`: screen `ShowRules` and operations `saveShowRule`, `orderShowRules` ask `setShows`; `testShowRule` and `torrentNamesNow` read the synced copy, so testing works on the device that shows it.
