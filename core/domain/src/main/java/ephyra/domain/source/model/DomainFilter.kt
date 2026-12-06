package ephyra.domain.source.model

/**
 * Immutable, domain-native source filter tree.
 *
 * Mirrors the legacy `eu.kanade.tachiyomi.source.model.Filter<*>` hierarchy (Header, Separator,
 * Select, Text, CheckBox, TriState, Group, Sort) but with `val` state, so the domain and the
 * feature layer never name the extension ABI. Conversion to/from the legacy tree lives in
 * `:source-bridge` ([ephyra.source.bridge]).
 */
sealed interface DomainFilter {

    val name: String

    data class Header(override val name: String) : DomainFilter

    data class Separator(override val name: String = "") : DomainFilter

    data class Select(
        override val name: String,
        val options: List<String>,
        val state: Int = 0,
    ) : DomainFilter

    data class Text(
        override val name: String,
        val state: String = "",
    ) : DomainFilter

    data class CheckBox(
        override val name: String,
        val state: Boolean = false,
    ) : DomainFilter

    data class TriState(
        override val name: String,
        val state: Int = STATE_IGNORE,
    ) : DomainFilter {
        fun isIgnored() = state == STATE_IGNORE

        fun isIncluded() = state == STATE_INCLUDE

        fun isExcluded() = state == STATE_EXCLUDE

        companion object {
            const val STATE_IGNORE = 0
            const val STATE_INCLUDE = 1
            const val STATE_EXCLUDE = 2
        }
    }

    data class Group(
        override val name: String,
        val filters: List<DomainFilter>,
    ) : DomainFilter

    data class Sort(
        override val name: String,
        val options: List<String>,
        val state: Selection? = null,
    ) : DomainFilter {
        data class Selection(val index: Int, val ascending: Boolean)
    }
}
