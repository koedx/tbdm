# Prints real fzf's ranking for the matcher test fixtures, so the Kotlin port can be checked
# against it (spec 06-filter.md). Run from the repo root on the tablet:
#   fish tools/fzf-compare.fish > app/src/test/resources/fzf/expected.txt
# Output: for each query, a "## <query>" line, then fzf's matches best first.
set -l dir (status dirname)/../app/src/test/resources/fzf
if not command -q fzf
    echo "fzf not found: pkg install fzf" >&2
    exit 1
end
echo "# fzf "(fzf --version | string split ' ')[1]" --scheme=path --tiebreak=pathname,length"
while read -l q
    test -z "$q"; and continue
    echo "## $q"
    fzf --filter="$q" --scheme=path --tiebreak=pathname,length < $dir/paths.txt
end < $dir/queries.txt
