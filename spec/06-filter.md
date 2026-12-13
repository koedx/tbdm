# Filter

## Matcher
- A Kotlin port of fzf's matcher (MIT licence, credited in About):
  - V2 scoring. fzf's greedy V1 fallback (used by fzf only when its scratch memory runs out) is not ported; library paths are short enough for V2.
  - Path-scheme bonuses (`--scheme=path`): matches in the filename and right after `/` rank higher.
  - Extended syntax: space = AND, `'exact`, `^prefix`, `suffix$`, `!not`, `a|b`, smart case.
- Candidates are full relative file paths, lowercased once when the library loads.
- Matching runs off the main thread. Keystrokes are debounced (about 100 to 150 ms). When the query only grows, the previous result set is searched instead of the whole library.
- JVM tests cover cases taken from fzf's own tests. `tools/fzf-compare.fish` captures real fzf's ranking (`--scheme=path --tiebreak=pathname,length`) for a fixture path list on the tablet; once its output is committed as `app/src/test/resources/fzf/expected.txt`, a test checks the port against it.

## Tree ranking
- While filtering, the whole result tree is shown expanded. Results stay grouped under their parents. A folder's rank is its best descendant's rank.
- Siblings sort by rank; folders and files interleave by rank while filtering.
- Clearing the filter restores alpha or newest-first order.
- Selecting while filtered affects only visible files.

## Saved view
- The Saved view has the same filter field and help (D-120, `16-saved.md`), over each saved file's TorBox path. Its lists are small, so it matches as the query changes, without a debounce.

## Help
- An ⓘ icon at the end of the filter field opens a bottom sheet with the syntax and examples; tapping an example puts it in the field (D-051).
