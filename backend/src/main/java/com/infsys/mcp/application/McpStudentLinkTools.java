package com.infsys.mcp.application;

import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;
import java.util.Map;

import static com.infsys.mcp.application.McpToolCatalog.*;

final class McpStudentLinkTools {
    private McpStudentLinkTools() {
    }

    static List<McpToolDefinition> build(McpArguments arguments, StudentService students) {
        return List.of(
                new McpToolDefinition("get_student_share_link", "Посмотреть ссылку ученика",
                        "Возвращает путь к кабинету без выпуска новой ссылки. Ссылка даёт доступ без входа; "
                                + "передавай её только ученику. Для полного адреса добавь адрес веб-приложения.",
                        McpToolGroup.DANGEROUS, schema(props("studentId", boundedInteger("ID ученика", 1, null)), List.of("studentId")),
                        (context, raw) -> {
                            var a = arguments.parse(raw, StudentId.class);
                            return link(students.requireOwned(context.tutorId(), a.studentId()));
                        }),
                new McpToolDefinition("generate_student_share_link", "Выдать новую ссылку ученика",
                        "Выдаёт ссылку на кабинет одного ученика; предыдущая ссылка сразу перестаёт работать.",
                        McpToolGroup.DANGEROUS, confirmingSchema(), (context, raw) -> {
                            var a = arguments.parse(raw, ConfirmedStudentId.class);
                            return link(students.generateShareToken(context.tutorId(), a.studentId()));
                        }),
                new McpToolDefinition("revoke_student_share_link", "Отозвать ссылку ученика",
                        "Закрывает доступ по действующей ссылке, включая скачивание файлов. Карточка ученика сохраняется.",
                        McpToolGroup.DANGEROUS, confirmingSchema(), (context, raw) -> {
                            var a = arguments.parse(raw, ConfirmedStudentId.class);
                            return link(students.revokeShareToken(context.tutorId(), a.studentId()));
                        })
        );
    }

    private static Map<String, Object> confirmingSchema() {
        return schema(props("studentId", boundedInteger("ID ученика", 1, null),
                "confirm", props("type", "boolean", "const", true, "description", "Подтвердить изменение доступа")),
                List.of("studentId", "confirm"));
    }

    private static ShareLink link(StudentSummary student) {
        var token = student.shareToken();
        return new ShareLink(student.id(), token != null, token == null ? null : "/s/" + token);
    }

    private record StudentId(@NotNull @Positive Long studentId) {
    }

    private record ConfirmedStudentId(@NotNull @Positive Long studentId, @NotNull @AssertTrue Boolean confirm) {
    }

    record ShareLink(long studentId, boolean active, String sharePath) {
    }
}
