package ephyra.domain.source.model.legacy

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.Filter].
 */
sealed class LegacyFilter<T>(val name: String, var state: T) {
    open class Header(name: String) : LegacyFilter<Any>(name, 0)
    open class Separator(name: String = "") : LegacyFilter<Any>(name, 0)
    abstract class Select<V>(name: String, val values: Array<V>, state: Int = 0) : LegacyFilter<Int>(name, state)
    abstract class Text(name: String, state: String = "") : LegacyFilter<String>(name, state)
    abstract class CheckBox(name: String, state: Boolean = false) : LegacyFilter<Boolean>(name, state)
    abstract class TriState(name: String, state: Int = STATE_IGNORE) : LegacyFilter<Int>(name, state) {
        fun isIgnored() = state == STATE_IGNORE
        fun isIncluded() = state == STATE_INCLUDE
        fun isExcluded() = state == STATE_EXCLUDE

        companion object {
            const val STATE_IGNORE = 0
            const val STATE_INCLUDE = 1
            const val STATE_EXCLUDE = 2
        }
    }
    abstract class Group<V>(name: String, state: List<V>) : LegacyFilter<List<V>>(name, state)
    abstract class Sort(name: String, val values: Array<String>, state: Sort.Selection? = null) :
        LegacyFilter<Sort.Selection?>(name, state) {
        data class Selection(val index: Int, val ascending: Boolean)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LegacyFilter<*>) return false
        return name == other.name && state == other.state
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + (state?.hashCode() ?: 0)
        return result
    }
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.FilterList].
 */
data class LegacyFilterList(val list: List<LegacyFilter<*>>) : List<LegacyFilter<*>> by list {
    constructor(vararg fs: LegacyFilter<*>) : this(if (fs.isNotEmpty()) fs.asList() else emptyList())

    companion object {
        val EMPTY = LegacyFilterList()
    }

    override fun equals(other: Any?): Boolean = false
    override fun hashCode(): Int = list.hashCode()
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.UpdateStrategy].
 */
enum class LegacyUpdateStrategy {
    ALWAYS_UPDATE,
    ONLY_FETCH_ONCE,
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.UnmeteredSource].
 */
interface LegacyUnmeteredSource

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.ConfigurableSource].
 */
interface LegacyConfigurableSource : LegacySource {
    fun getSourcePreferences(): Any
    fun setupPreferenceScreen(screen: Any)
}
