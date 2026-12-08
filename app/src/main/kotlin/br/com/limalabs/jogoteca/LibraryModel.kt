package br.com.limalabs.jogoteca

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

internal class LibraryModel(
    catalog: List<Entry>,
    private val included: Set<String>,
    private val hidden: Set<String>,
    private val favorites: Set<String>,
    private val recent: Map<String, Long>
) {
    enum class Filter { ALL, FAVORITES, RECENT }
    enum class Sort(val title: String) { NAME("Nome (A–Z)"), LAST_PLAYED("Último aberto"), FAVORITES_FIRST("Favoritos primeiro") }
    data class Entry(val id: String, val label: String, val game: Boolean)

    private val entries = deduplicate(catalog)
    private val collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"))
    private val alphabetic = Comparator<Entry> { a, b ->
        collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.id.compareTo(b.id)
    }

    private fun visible(row: Entry) = row.id !in hidden && (row.game || row.id in included)

    fun list(filter: Filter, search: String = "", sort: Sort = Sort.NAME, members: Set<String>? = null): List<Entry> {
        val query = normalize(search)
        val rows = entries.filter {
            visible(it) && (members == null || it.id in members) && normalize(it.label).contains(query) && when (filter) {
                Filter.ALL -> true
                Filter.FAVORITES -> it.id in favorites
                Filter.RECENT -> it.id in recent
            }
        }
        val order = when {
            filter == Filter.RECENT || sort == Sort.LAST_PLAYED ->
                compareByDescending<Entry> { recent[it.id] ?: 0L }.then(alphabetic)
            sort == Sort.FAVORITES_FIRST -> compareByDescending<Entry> { it.id in favorites }.then(alphabetic)
            else -> alphabetic
        }
        return rows.sortedWith(order)
    }

    fun addable(): List<Entry> = entries.filterNot(::visible).sortedWith(alphabetic)

    companion object {
        private val marks = Regex("\\p{M}+")
        fun normalize(text: String): String = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
            .replace(marks, "").lowercase(Locale.ROOT)

        fun deduplicate(input: List<Entry>): List<Entry> {
            val byId = linkedMapOf<String, Entry>()
            for (row in input) {
                val old = byId[row.id]
                if (old == null || (!old.game && row.game)) byId[row.id] = row
            }
            return byId.values.toList()
        }
    }
}
