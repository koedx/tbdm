package app.softfog.tbdm.ui.rules

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import app.softfog.tbdm.data.PatternExplain
import app.softfog.tbdm.data.RuleTest

/** One background and text colour per kind of group, the same in the pattern, the names and the builder. */
class GroupColors(private val title: SpanStyle, private val year: SpanStyle, private val number: SpanStyle, private val other: SpanStyle) {
    fun of(group: String): SpanStyle = when (group) {
        "title" -> title
        "year" -> year
        "season", "episode" -> number
        else -> other
    }

    fun background(group: String): Color = of(group).background
    fun text(group: String): Color = of(group).color

    /** [name] with what each group took marked. */
    fun mark(name: String, spans: List<RuleTest.Span>): AnnotatedString = buildAnnotatedString {
        append(name)
        spans.forEach { addStyle(of(it.group), it.start, it.end) }
    }

    /** The pattern field: each named group in its colour. */
    val pattern = VisualTransformation { text ->
        val spans = PatternExplain.explain(text.text).groupSpans
        TransformedText(buildAnnotatedString { append(text.text); spans.forEach { (g, s, e) -> addStyle(of(g), s, e) } }, OffsetMapping.Identity)
    }
}

@Composable
fun groupColors(): GroupColors {
    val c = MaterialTheme.colorScheme
    return GroupColors(
        title = SpanStyle(c.onPrimaryContainer, background = c.primaryContainer),
        year = SpanStyle(c.onTertiaryContainer, background = c.tertiaryContainer),
        number = SpanStyle(c.inverseOnSurface, background = c.inverseSurface),
        other = SpanStyle(c.onSecondaryContainer, background = c.secondaryContainer),
    )
}
