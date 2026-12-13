package com.lifeos.configuration.application;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static com.lifeos.configuration.application.ModuleDefinition.Type.INTEGER;
import static com.lifeos.configuration.application.ModuleDefinition.Type.TEXT;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleDependenciesTest {
    @Test
    void validatesDependenciesAgainstTheCompleteProposedCatalog() {
        var notes = definition(TEXT, List.of(new ModuleDefinition.Dependency("books", "title", TEXT)));
        assertThrows(InvalidDefinition.class, () -> ModuleDependencies.validate(Map.of("notes", notes)));
        assertDoesNotThrow(() -> ModuleDependencies.validate(Map.of("notes", notes, "books", definition(TEXT, null))));
    }

    @Test
    void rejectsAFieldTypeChangeAndMissingField() {
        var notes = definition(TEXT, List.of(new ModuleDefinition.Dependency("books", "title", TEXT)));
        var wrongType = assertThrows(InvalidDefinition.class, () ->
                ModuleDependencies.validate(Map.of("notes", notes, "books", definition(INTEGER, null))));
        assertTrue(wrongType.getMessage().contains("books.title"));

        var missingField = definition(TEXT, List.of(new ModuleDefinition.Dependency("books", "author", TEXT)));
        var missing = assertThrows(InvalidDefinition.class, () ->
                ModuleDependencies.validate(Map.of("notes", missingField, "books", definition(TEXT, null))));
        assertTrue(missing.getMessage().contains("books.author"));
    }

    @Test
    void rejectsDependencyCyclesAndRepeatedTargets() {
        var books = definition(TEXT, List.of(new ModuleDefinition.Dependency("notes", "title", TEXT)));
        var notes = definition(TEXT, List.of(new ModuleDefinition.Dependency("books", "title", TEXT)));
        assertThrows(InvalidDefinition.class, () -> ModuleDependencies.validate(Map.of("books", books, "notes", notes)));
        assertThrows(InvalidDefinition.class, () -> definition(TEXT, List.of(
                new ModuleDefinition.Dependency("books", "title", TEXT),
                new ModuleDefinition.Dependency("books", "title", INTEGER))).validate());
    }

    private ModuleDefinition definition(ModuleDefinition.Type type, List<ModuleDefinition.Dependency> dependencies) {
        return new ModuleDefinition("Module", List.of(new ModuleDefinition.Field("title", "Title", type, true, null)),
                List.of("title"), List.of("title"), dependencies, null);
    }
}
