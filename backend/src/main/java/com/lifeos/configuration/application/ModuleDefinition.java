package com.lifeos.configuration.application;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record ModuleDefinition(String name, List<Field> fields, List<String> form, List<String> columns,
                               List<Dependency> dependencies, List<Relationship> relationships,
                               Boolean ownerOnlyRecords, Navigation navigation) {
    public ModuleDefinition {
        if (dependencies == null) dependencies = List.of();
        if (relationships == null) relationships = List.of();
        ownerOnlyRecords = Boolean.TRUE.equals(ownerOnlyRecords);
        if (navigation == null) navigation = new Navigation(null, null, null);
    }

    public ModuleDefinition(String name, List<Field> fields, List<String> form, List<String> columns,
                            List<Dependency> dependencies, List<Relationship> relationships) {
        this(name, fields, form, columns, dependencies, relationships, false, null);
    }

    public enum Type { TEXT, DATE, INTEGER, SINGLE_SELECT }

    public record Field(String id, String label, Type type, boolean required, List<String> options, Boolean ownerOnly) {
        public Field {
            ownerOnly = Boolean.TRUE.equals(ownerOnly);
        }

        public Field(String id, String label, Type type, boolean required, List<String> options) {
            this(id, label, type, required, options, false);
        }
    }

    public record Navigation(String label, Integer order, Boolean hidden) {
        public Navigation {
            if (order == null) order = 100;
            hidden = Boolean.TRUE.equals(hidden);
        }
    }

    public record Dependency(String moduleKey, String fieldId, Type type) {}

    public enum Cardinality {
        ONE_TO_ONE(true, true), ONE_TO_MANY(false, true), MANY_TO_ONE(true, false), MANY_TO_MANY(false, false);

        private final boolean sourceSingle;
        private final boolean targetSingle;

        Cardinality(boolean sourceSingle, boolean targetSingle) {
            this.sourceSingle = sourceSingle;
            this.targetSingle = targetSingle;
        }

        boolean sourceSingle() { return sourceSingle; }

        boolean targetSingle() { return targetSingle; }
    }

    public record Relationship(String key, String label, String targetModule, Cardinality cardinality,
                               Boolean required, Boolean hierarchical) {
        public Relationship {
            required = Boolean.TRUE.equals(required);
            hierarchical = Boolean.TRUE.equals(hierarchical);
        }
    }

    public void validate() {
        if (!validText(name, 120) || fields == null || fields.isEmpty() || fields.size() > 40) {
            throw new InvalidDefinition("Module requires a name and between 1 and 40 fields");
        }
        if ((navigation.label() != null && !validText(navigation.label(), 120))
                || navigation.order() < 0 || navigation.order() > 999) {
            throw new InvalidDefinition("Navigation requires a valid label and an order between 0 and 999");
        }
        Set<String> ids = new HashSet<>();
        for (Field field : fields) {
            if (field == null || !validId(field.id())
                    || !ids.add(field.id()) || !validText(field.label(), 120) || field.type() == null) {
                throw new InvalidDefinition("Invalid or duplicate field definition");
            }
            List<String> options = field.options();
            if (field.type() == Type.SINGLE_SELECT) {
                if (options == null || options.isEmpty() || options.size() > 50
                        || options.stream().anyMatch(value -> !validText(value, 120))
                        || new HashSet<>(options).size() != options.size()) {
                    throw new InvalidDefinition("Select fields require distinct, non-empty options");
                }
            } else if (options != null && !options.isEmpty()) {
                throw new InvalidDefinition("Options are only supported for select fields");
            }
        }
        if (!validOrder(form, ids) || !validOrder(columns, ids)
                || fields.stream().anyMatch(field -> field.required() && !form.contains(field.id()))) {
            throw new InvalidDefinition("Form and table must reference valid fields and the form must include required fields");
        }
        validateDependencies();
        if (relationships.size() > 40) {
            throw new InvalidDefinition("A module can declare at most 40 relationships");
        }
        Set<String> relationshipKeys = new HashSet<>();
        for (Relationship relationship : relationships) {
            if (relationship == null || !validId(relationship.key()) || !relationshipKeys.add(relationship.key())
                    || !validText(relationship.label(), 120) || !validId(relationship.targetModule())
                    || relationship.cardinality() == null
                    || (relationship.hierarchical() && (relationship.required()
                        || relationship.cardinality() != Cardinality.ONE_TO_MANY))) {
                throw new InvalidDefinition("Invalid or duplicate relationship definition");
            }
        }
    }

    private void validateDependencies() {
        if (dependencies.size() > 40) {
            throw new InvalidDefinition("A module can declare at most 40 dependencies");
        }
        Set<String> targets = new HashSet<>();
        for (Dependency dependency : dependencies) {
            if (dependency == null || !validId(dependency.moduleKey()) || !validId(dependency.fieldId())
                    || dependency.type() == null
                    || !targets.add(dependency.moduleKey() + "." + dependency.fieldId())) {
                throw new InvalidDefinition("Invalid or duplicate module dependency");
            }
        }
    }

    private boolean validId(String id) {
        return id != null && id.matches("[a-z][a-z0-9_]{0,59}");
    }

    public boolean acceptsExistingRecordsFrom(ModuleDefinition previous) {
        Map<String, Field> incoming = indexedFields();
        for (Field old : previous.fields) {
            Field replacement = incoming.remove(old.id());
            if (replacement == null || replacement.type() != old.type() || (!old.required() && replacement.required())
                    || (old.type() == Type.SINGLE_SELECT && !replacement.options().containsAll(old.options()))) {
                return false;
            }
        }
        if (incoming.values().stream().anyMatch(Field::required)) return false;
        Map<String, Relationship> incomingRelationships = indexedRelationships();
        for (Relationship old : previous.relationships) {
            Relationship replacement = incomingRelationships.get(old.key());
            if (replacement == null || !replacement.targetModule().equals(old.targetModule())
                    || replacement.cardinality() != old.cardinality() || replacement.hierarchical() != old.hierarchical()) {
                return false;
            }
        }
        return true;
    }

    public void validateRecord(Map<String, Object> values) {
        Map<String, Field> schema = indexedFields();
        if (values == null || !schema.keySet().containsAll(values.keySet())) {
            throw new InvalidDefinition("Record contains unknown fields");
        }
        for (Field field : fields) {
            Object value = values.get(field.id());
            if (value == null ? field.required() : !matches(field, value)) {
                throw new InvalidDefinition("Invalid value for field " + field.id());
            }
        }
    }

    Map<String, Relationship> indexedRelationships() {
        Map<String, Relationship> index = new LinkedHashMap<>();
        for (Relationship relationship : relationships) index.put(relationship.key(), relationship);
        return index;
    }

    Map<String, Field> indexedFields() {
        Map<String, Field> index = new LinkedHashMap<>();
        for (Field field : fields) index.put(field.id(), field);
        return index;
    }

    private boolean matches(Field field, Object value) {
        return switch (field.type()) {
            case TEXT -> value instanceof String text && text.length() <= 4000
                    && (!field.required() || !text.isBlank());
            case INTEGER -> value instanceof Integer || value instanceof Long;
            case SINGLE_SELECT -> value instanceof String text && field.options().contains(text);
            case DATE -> value instanceof String text && isDate(text);
        };
    }

    Object filterValue(Field field, String value) {
        if (field == null || !columns.contains(field.id())) throw new InvalidDefinition("Choose a published table column");
        Object typed = value;
        if (field.type() == Type.INTEGER) {
            try {
                typed = Long.valueOf(value);
            } catch (NumberFormatException invalid) {
                throw new InvalidDefinition("Enter a whole number for the filter");
            }
        }
        if (!matches(field, typed)) throw new InvalidDefinition("Enter a valid filter value for " + field.label());
        return typed;
    }

    private boolean isDate(String value) {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) return false;
        try {
            LocalDate.parse(value);
            return true;
        } catch (DateTimeParseException invalidDate) {
            return false;
        }
    }

    private boolean validOrder(List<String> order, Set<String> ids) {
        return order != null && !order.isEmpty() && order.size() <= ids.size()
                && order.stream().allMatch(ids::contains) && new HashSet<>(order).size() == order.size();
    }

    private boolean validText(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }
}
