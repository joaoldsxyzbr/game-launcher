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
        check(UpdateRules.isNewer("app-v1.10.0", "1.9.9"))
        check(!UpdateRules.isNewer("app-v1.9.9", "1.10.0"))
        check(!UpdateRules.isNewer("app-v1.10.0", "1.10.0"))
        check(!UpdateRules.isNewer("app-v1.10.1-beta", "1.10.0"))
        check(!UpdateRules.isNewer("app-v1.10.1", "1.10.0-preview"))
        check(UpdateRules.allows(java.net.URI(UpdateRules.API_URL), false, 0))
        check(!UpdateRules.allows(java.net.URI("http://api.github.com/"), false, 0))
        check(UpdateRules.allows(java.net.URI("https://release-assets.githubusercontent.com/fixture"), true, 1))
        check(!UpdateRules.allows(java.net.URI("https://release-assets.githubusercontent.com.invalid/fixture"), true, 1))
        check(!UpdateRules.allows(java.net.URI("https://spoof@release-assets.githubusercontent.com/fixture"), true, 1))
        val mixed = LibraryModel(catalog, setOf("c"), setOf("d"), setOf("b"), mapOf("c" to 20L, "a" to 10L))
        check(mixed.list(LibraryModel.Filter.ALL, sort = LibraryModel.Sort.FAVORITES_FIRST).map { it.id } == listOf("b", "a", "c"))
        check(mixed.list(LibraryModel.Filter.ALL, sort = LibraryModel.Sort.LAST_PLAYED).map { it.id } == listOf("c", "a", "b"))
        check(mixed.list(LibraryModel.Filter.ALL, members = setOf("a", "gone", "b")).map { it.id } == listOf("a", "b"))
        check(mixed.list(LibraryModel.Filter.ALL, "cafe", members = setOf("a", "b")).isEmpty())
        check(mixed.list(LibraryModel.Filter.FAVORITES, members = setOf("a", "c")).isEmpty())
        check(!UpdateRules.isNewer("v1.10.0", "0.3.0"))
        println("27 verificações Kotlin passaram.")
    }
}
