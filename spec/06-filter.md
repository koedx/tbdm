# Filter

## Matcher
- A Kotlin port of fzf's matcher (MIT licence, credited in About):
  - V2 scoring, with fzf's greedy V1 fallback for very long inputs.
  - Path-scheme bonuses (`--scheme=path`): matches in the filename and right after `/` rank higher.
  - Extended syntax: space = AND, `'exact`, `^prefix`, `suffix$`, `!not`, `a|b`, smart case.
- Candidates are full relative file paths, lowercased once when the library loads.
- Matching runs off the main thread. Keystrokes are debounced (about 100 to 150 ms). When the query only grows, the previous result set is searched instead of the whole library.
- A JVM test suite compares rankings with real fzf output on a fixed path list.

## Tree ranking
- Results stay grouped under their parents. A folder's rank is its best descendant's rank.
- Siblings sort by rank; folders and files interleave by rank while filtering.
- Clearing the filter restores alpha or newest-first order.
- Marking while filtered affects only visible files.
