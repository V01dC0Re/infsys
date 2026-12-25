package com.infsys.mcp.application;

import com.infsys.common.application.ApiError;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.infsys.mcp.application.McpToolCatalog.props;
import static com.infsys.mcp.application.McpToolCatalog.schema;

/** Публичные инструменты группируются, но сохранённые права по-прежнему относятся к отдельным действиям. */
final class McpGroupedTools {
    private static final List<Group> GROUPS = List.of(
            group("edit_templates", "Управлять шаблоном", "create", "create_template", "update", "update_template",
                    "delete", "delete_template"),
            group("edit_template_lessons", "Редактировать уроки шаблона", "add", "add_template_lesson",
                    "update", "update_template_lesson", "archive", "archive_template_lesson",
                    "restore", "restore_template_lesson", "reorder", "reorder_template_lessons"),
            group("edit_student_courses", "Управлять курсом ученика", "create", "create_student_course",
                    "update", "update_student_course", "reset", "reset_student_course", "delete", "delete_student_course"),
            group("edit_course_lessons", "Редактировать уроки курса", "add", "add_course_lesson",
                    "update", "update_course_lesson", "reset", "reset_course_lesson", "reorder", "reorder_course_lessons",
                    "detach", "detach_course_lesson", "add_from_template", "add_template_lessons_to_course"),
            group("plan_course_topics", "Согласовать темы курса с расписанием", "sync_order", "sync_course_order",
                    "distribute", "distribute_course"),
            group("attach_material", "Прикрепить материал", "template", "attach_template_material",
                    "template_lesson", "attach_template_lesson_material", "course", "attach_course_material",
                    "course_lesson", "attach_course_lesson_material"),
            group("detach_material", "Открепить материал", "template", "detach_template_material",
                    "template_lesson", "detach_template_lesson_material", "course", "detach_course_material",
                    "course_lesson", "detach_course_lesson_material"),
            group("save_student", "Сохранить ученика", "create", "create_student", "update", "update_student"),
            group("change_lesson", "Изменить занятие", "reschedule", "reschedule_lesson",
                    "cancel", "cancel_lesson", "complete", "complete_lesson"),
            group("create_recurring_rules", "Создать повторяющиеся занятия", "single", "create_recurring_rule",
                    "batch", "create_recurring_rules_batch"),
            group("edit_recurring_rule", "Управлять повторяющимся правилом", "extend", "extend_recurring_rule",
                    "delete", "delete_recurring_rule"),
            group("change_student_share_link", "Изменить ссылку ученика", "generate", "generate_student_share_link",
                    "revoke", "revoke_student_share_link")
    );

    private McpGroupedTools() {
    }

    static Result build(List<McpToolDefinition> permissions) {
        var byName = permissions.stream().collect(Collectors.toMap(McpToolDefinition::name, Function.identity()));
        var grouped = new ArrayList<McpToolDefinition>();
        var infoByPermission = new LinkedHashMap<String, McpToolDefinition.McpToolInfo>();
        var claimed = new HashSet<String>();
        for (var group : GROUPS) {
            var actions = new LinkedHashMap<String, McpToolDefinition>();
            for (var binding : group.bindings()) {
                var permission = byName.get(binding.permission());
                if (permission == null || !claimed.add(binding.permission())) {
                    throw new IllegalStateException("Некорректное право MCP: " + binding.permission());
                }
                actions.put(binding.action(), permission);
                infoByPermission.put(permission.name(), new McpToolDefinition.McpToolInfo(
                        permission.name(), permission.title(), permission.description(), permission.group(),
                        group.name(), binding.action()));
            }
            grouped.add(group.definition(actions));
        }
        var tools = new ArrayList<>(permissions.stream().filter(item -> !claimed.contains(item.name())).toList());
        tools.addAll(grouped);
        var info = permissions.stream().map(item -> infoByPermission.getOrDefault(item.name(), item.info())).toList();
        return new Result(List.copyOf(tools), info);
    }

    private static Group group(String name, String title, String... pairs) {
        var bindings = new ArrayList<Binding>();
        for (int i = 0; i < pairs.length; i += 2) {
            bindings.add(new Binding(pairs[i], pairs[i + 1]));
        }
        return new Group(name, title, List.copyOf(bindings));
    }

    private static Map<String, Object> actionSchema(String action, McpToolDefinition permission) {
        var input = new LinkedHashMap<>(permission.inputSchema());
        var properties = new LinkedHashMap<String, Object>();
        properties.put("action", props("type", "string", "enum", List.of(action)));
        if (input.get("properties") instanceof Map<?, ?> source) {
            source.forEach((key, value) -> properties.put(key.toString(), value));
        }
        var required = new ArrayList<>(List.of("action"));
        if (input.get("required") instanceof List<?> source) {
            source.forEach(key -> required.add(key.toString()));
        }
        input.put("properties", properties);
        input.put("required", required);
        input.put("description", permission.description());
        return input;
    }

    private record Binding(String action, String permission) {
    }

    private record Group(String name, String title, List<Binding> bindings) {
        McpToolDefinition definition(Map<String, McpToolDefinition> actions) {
            var branches = actions.entrySet().stream().map(e -> actionSchema(e.getKey(), e.getValue())).toList();
            var scope = actions.values().stream().map(McpToolDefinition::name).collect(Collectors.toUnmodifiableSet());
            var access = actions.values().iterator().next().group();
            if (actions.values().stream().anyMatch(action -> action.group() != access)) {
                throw new IllegalStateException("Нельзя смешивать чтение и запись: " + name);
            }
            return new McpToolDefinition(name, title,
                    title + ". Действия в operation.action: " + String.join(", ", actions.keySet()) + ".",
                    access, schema(props("operation", props("type", "object", "oneOf", branches)), List.of("operation")),
                    (context, raw) -> {
                        if (raw == null || !(raw.get("operation") instanceof Map<?, ?> operation)
                                || !(operation.get("action") instanceof String action) || !actions.containsKey(action)) {
                            throw new McpArguments.McpArgumentException(ApiError.of("BAD_REQUEST", "Укажите допустимое operation.action"));
                        }
                        var target = actions.get(action);
                        if (!target.isAllowed(context)) {
                            throw new McpArguments.McpArgumentException(ApiError.of("TOOL_NOT_ENABLED",
                                    "Действие отключено для этого токена: " + target.name()));
                        }
                        var arguments = new LinkedHashMap<String, Object>();
                        operation.forEach((key, value) -> {
                            if (!"action".equals(key)) arguments.put(key.toString(), value);
                        });
                        return target.handler().handle(context, arguments);
                    }, scope);
        }
    }

    record Result(List<McpToolDefinition> tools, List<McpToolDefinition.McpToolInfo> permissions) {
    }
}
