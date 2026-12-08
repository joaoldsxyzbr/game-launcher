package br.com.limalabs.jogoteca

object LibraryModelTest {
    @JvmStatic fun main(args: Array<String>) {
        val catalog = listOf(
            LibraryModel.Entry("a", "Águas", true), LibraryModel.Entry("b", "Blocos", true),
            LibraryModel.Entry("c", "Café", false), LibraryModel.Entry("d", "Damas", true)
        )
        val model = LibraryModel(catalog, setOf("c"), setOf("d"), setOf("b", "gone"),
            mapOf("c" to 10L, "a" to 20L, "gone" to 30L))
        fun ids(filter: LibraryModel.Filter, query: String = "") = model.list(filter, query).map { it.id }
        check(ids(LibraryModel.Filter.ALL) == listOf("a", "b", "c"))
        check(ids(LibraryModel.Filter.FAVORITES) == listOf("b"))
        check(ids(LibraryModel.Filter.RECENT) == listOf("a", "c"))
        check(ids(LibraryModel.Filter.ALL, " CAFE ") == listOf("c"))
        check(ids(LibraryModel.Filter.ALL, "Damas").isEmpty())
        check(model.addable().map { it.id } == listOf("d"))
        check(LibraryModel(catalog, emptySet(), emptySet(), emptySet(), emptyMap()).addable().map { it.id } == listOf("c"))
        val duplicate = LibraryModel.deduplicate(listOf(
            LibraryModel.Entry("same", "Sem categoria", false), LibraryModel.Entry("same", "Jogo", true)))
        check(duplicate.map { it.id } == listOf("same"))
        check(duplicate.single().game)
        check(LibraryModel(emptyList(), setOf("gone"), emptySet(), setOf("gone"), mapOf("gone" to 1L))
            .list(LibraryModel.Filter.ALL, "").isEmpty())
        check(LibraryModel(catalog, setOf("c"), setOf("c"), setOf("c"), mapOf("c" to 10L))
            .list(LibraryModel.Filter.RECENT, "").isEmpty())
        println("11 verificações da biblioteca Kotlin passaram.")
    }
}
