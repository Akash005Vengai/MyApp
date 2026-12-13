package com.lifeos.configuration.application;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ModuleDependencies {
    private ModuleDependencies() {
    }

    static void validate(Map<String, ModuleDefinition> catalog) {
        Map<String, Map<String, ModuleDefinition.Field>> fields = new HashMap<>();
        catalog.forEach((key, definition) -> fields.put(key, definition.indexedFields()));

        Map<String, Integer> pending = new HashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        catalog.forEach((key, definition) -> {
            for (var relationship : definition.relationships()) {
                if (relationship.hierarchical() && !key.equals(relationship.targetModule())) {
                    throw new InvalidDefinition(key + " hierarchy " + relationship.key() + " must target its own module");
                }
                if (!catalog.containsKey(relationship.targetModule())) {
                    throw new InvalidDefinition(key + " relationship " + relationship.key()
                            + " targets unpublished module " + relationship.targetModule());
                }
            }
            Set<String> targets = new HashSet<>();
            for (var dependency : definition.dependencies()) {
                var target = fields.get(dependency.moduleKey());
                if (target == null) {
                    throw new InvalidDefinition(key + " depends on unpublished module " + dependency.moduleKey());
                }
                var field = target.get(dependency.fieldId());
                String descriptor = dependency.moduleKey() + "." + dependency.fieldId();
                if (field == null) {
                    throw new InvalidDefinition(key + " depends on missing field " + descriptor);
                }
                if (field.type() != dependency.type()) {
                    throw new InvalidDefinition(key + " requires " + descriptor + " to have type " + dependency.type());
                }
                if (targets.add(dependency.moduleKey())) {
                    dependents.computeIfAbsent(dependency.moduleKey(), ignored -> new ArrayList<>()).add(key);
                }
            }
            pending.put(key, targets.size());
        });

        var ready = new ArrayDeque<String>();
        pending.forEach((key, count) -> {
            if (count == 0) ready.addLast(key);
        });
        int visited = 0;
        while (!ready.isEmpty()) {
            visited++;
            for (String dependent : dependents.getOrDefault(ready.removeFirst(), List.of())) {
                if (pending.merge(dependent, -1, Integer::sum) == 0) ready.addLast(dependent);
            }
        }
        if (visited != catalog.size()) {
            throw new InvalidDefinition("The proposed catalog contains circular module dependencies");
        }
    }
}
