package app.softfog.tbdm.data

/**
 * The rule tester's Reference tab: the pieces a show rule is usually made of. A tap puts [before]
 * and [after] around the selected part of the pattern, or at the cursor.
 */
enum class PatternReference(val label: String, val before: String, val after: String, val meaning: String) {
    Separator("Separator", "[ ._-]+", "", "One or more spaces, dots, underscores or dashes: what sits between words in a release name"),
    Title("Keep as {title}", "(?<title>", ")", "Keeps what is inside as {title}, for the folder name. Select the words first"),
    Year("Year", "(?<year>(?:19|20)\\d\\d)", "", "A year from 1900 to 2099, kept as {year}"),
    SeasonEpisode("S01E02", "S(?<season>\\d{1,2})E(?<episode>\\d{1,4})", "", "Season and episode, kept as {season} and {episode}"),
    Cross("1x02", "(?<season>\\d{1,2})x(?<episode>\\d{2,3})", "", "The other way to write season and episode"),
    AnyText("Any text", ".+?", "", "Any characters, as few as needed for the rest to match"),
    AnyWord("Any word", "[^ ._-]+", "", "Characters up to the next separator"),
    Digit("Number", "\\d+", "", "One or more digits"),
    Optional("May be missing", "(?:", ")?", "What is inside may be there or not. Select it first"),
    Either("One or the other", "(?:US|UK)", "", "Either text; add more with |"),
    Dot("A real dot", "\\.", "", "A dot alone means any character; with \\ it is a dot"),
    Start("Start of the name", "^", "", "Nothing may come before"),
    End("End of the name", "$", "", "Nothing may come after"),
    WordEnd("Whole word", "(?![\\p{L}\\d])", "", "No letter or digit may follow, so Office doesn't match Officer"),
    IgnoreCase("Ignore case", "(?i)", "", "Capital and small letters count as the same from here on; goes first"),
}
