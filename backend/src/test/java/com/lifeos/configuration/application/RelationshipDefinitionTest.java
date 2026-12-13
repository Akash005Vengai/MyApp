package com.lifeos.configuration.application;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static com.lifeos.configuration.application.ModuleDefinition.Cardinality.*;
import static com.lifeos.configuration.application.ModuleDefinition.Type.TEXT;
import static org.junit.jupiter.api.Assertions.*;

class RelationshipDefinitionTest {
    @Test
    void cardinalityConstrainsTheCorrectEnd() {
        assertTrue(ONE_TO_ONE.sourceSingle());
        assertTrue(ONE_TO_ONE.targetSingle());
        assertFalse(ONE_TO_MANY.sourceSingle());
        assertTrue(ONE_TO_MANY.targetSingle());
        assertTrue(MANY_TO_ONE.sourceSingle());
        assertFalse(MANY_TO_ONE.targetSingle());
        assertFalse(MANY_TO_MANY.sourceSingle());
        assertFalse(MANY_TO_MANY.targetSingle());
    }

    @Test
    void publishedRelationshipsCanBeAddedOrRelabeledWithStableKeys() {
        var original = definition(new ModuleDefinition.Relationship("related", "Related", "books", MANY_TO_MANY, false, false));
        var relabeled = definition(new ModuleDefinition.Relationship("related", "Books", "books", MANY_TO_MANY, false, false));
        var changed = definition(new ModuleDefinition.Relationship("related", "Books", "books", ONE_TO_ONE, false, false));
        assertTrue(original.acceptsExistingRecordsFrom(definition()));
        assertTrue(relabeled.acceptsExistingRecordsFrom(original));
        assertFalse(changed.acceptsExistingRecordsFrom(original));
        assertFalse(definition().acceptsExistingRecordsFrom(original));
    }

    @Test
    void relationshipTargetsMustExistAndCanUseTheSameModule() {
        var linked = definition(new ModuleDefinition.Relationship("related", "Related", "books", MANY_TO_MANY, false, false));
        linked.validate();
        assertThrows(InvalidDefinition.class, () -> ModuleDependencies.validate(Map.of("notes", linked)));
        assertDoesNotThrow(() -> ModuleDependencies.validate(Map.of("books", linked)));
    }

    @Test
    void aHierarchyUsesOptionalChildrenInTheSameModule() {
        var wrongDirection = definition(new ModuleDefinition.Relationship("children", "Children", "books",
                MANY_TO_ONE, false, true));
        var required = definition(new ModuleDefinition.Relationship("children", "Children", "books",
                ONE_TO_MANY, true, true));
        var hierarchy = definition(new ModuleDefinition.Relationship("children", "Children", "books",
                ONE_TO_MANY, false, true));
        assertThrows(InvalidDefinition.class, wrongDirection::validate);
        assertThrows(InvalidDefinition.class, required::validate);
        assertDoesNotThrow(hierarchy::validate);
        assertThrows(InvalidDefinition.class, () -> ModuleDependencies.validate(Map.of("notes", hierarchy, "books", definition())));
        assertDoesNotThrow(() -> ModuleDependencies.validate(Map.of("books", hierarchy)));
    }

    private ModuleDefinition definition(ModuleDefinition.Relationship... relationships) {
        return new ModuleDefinition("Books", List.of(new ModuleDefinition.Field("title", "Title", TEXT, true, null)),
                List.of("title"), List.of("title"), null, List.of(relationships));
    }
}
