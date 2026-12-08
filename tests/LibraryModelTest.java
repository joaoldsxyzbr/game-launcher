package br.com.limalabs.jogoteca;

import java.util.*;

public final class LibraryModelTest {
    private static void equal(Object want, Object got) {
        if (!Objects.equals(want, got)) throw new AssertionError("expected " + want + " but got " + got);
    }

    public static void main(String[] args) {
        var catalog = List.of(new LibraryModel.Entry("a", "Águas", true),
                              new LibraryModel.Entry("b", "Blocos", true),
                              new LibraryModel.Entry("c", "Café", false),
                              new LibraryModel.Entry("d", "Damas", true));
        var model = new LibraryModel(catalog, Set.of("c"), Set.of("d"), Set.of("b", "gone"),
                 Map.of("c", 10L, "a", 20L, "gone", 30L));
        equal(List.of("a", "b", "c"), model.list(LibraryModel.Filter.ALL, "").stream().map(LibraryModel.Entry::id).toList());
        equal(List.of("b"), model.list(LibraryModel.Filter.FAVORITES, "").stream().map(LibraryModel.Entry::id).toList());
        equal(List.of("a", "c"), model.list(LibraryModel.Filter.RECENT, "").stream().map(LibraryModel.Entry::id).toList());
        equal(List.of("c"), model.list(LibraryModel.Filter.ALL, "  CAFE  ").stream().map(LibraryModel.Entry::id).toList());
        equal(List.of(), model.list(LibraryModel.Filter.ALL, "Damas"));
        equal(List.of("d"), model.addable().stream().map(LibraryModel.Entry::id).toList());
        var manual = new LibraryModel(catalog, Set.of(), Set.of(), Set.of(), Map.of());
        equal(List.of("c"), manual.addable().stream().map(LibraryModel.Entry::id).toList());
        equal(List.of("ok"), LibraryModel.deduplicate(List.of(new LibraryModel.Entry("ok", "A", false), new LibraryModel.Entry("ok", "B", true))).stream().map(LibraryModel.Entry::id).toList());
        equal(true, LibraryModel.deduplicate(List.of(new LibraryModel.Entry("ok", "A", false), new LibraryModel.Entry("ok", "B", true))).get(0).game());
        equal(List.of(), new LibraryModel(List.of(), Set.of("gone"), Set.of(), Set.of("gone"), Map.of("gone", 1L)).list(LibraryModel.Filter.ALL, ""));
        equal(List.of(), new LibraryModel(catalog, Set.of("c"), Set.of("c"), Set.of("c"), Map.of("c", 10L))
                .list(LibraryModel.Filter.RECENT, ""));
        System.out.println("11 verificações da biblioteca passaram.");
    }
}
