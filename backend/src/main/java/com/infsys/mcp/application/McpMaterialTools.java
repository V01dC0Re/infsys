package com.infsys.mcp.application;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static com.infsys.mcp.application.McpToolCatalog.*;

final class McpMaterialTools {
    // MCP передаёт файл внутри JSON; ограничиваем объём данных в памяти на запрос.
    static final int MAX_MCP_FILE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_BASE64_LENGTH = ((MAX_MCP_FILE_BYTES + 2) / 3) * 4;
    private static final String FILE_LIMIT = "Через MCP можно передавать файлы до 4 МиБ. Для больших файлов используйте веб-интерфейс";

    private McpMaterialTools() {
    }

    static List<McpToolDefinition> build(McpArguments arguments, MaterialService materials,
                                         CourseTemplateService templates, StudentCourseService courses) {
        return List.of(
                tool(arguments, "upload_material", "Загрузить материал",
                        "Загружает в библиотеку файл до 4 МиБ. Передай стандартный Base64 без префикса data: и переносов. "
                                + "Локальные пути и URL не принимаются.", McpToolGroup.WRITE,
                        schema(props("filename", string("Имя файла с расширением"),
                                "mimeType", string("Тип содержимого (необязательно)"),
                                "contentBase64", props("type", "string", "contentEncoding", "base64", "maxLength", MAX_BASE64_LENGTH)),
                                List.of("filename", "contentBase64")), Upload.class, (tutor, a) -> {
                            var bytes = decode(a.contentBase64());
                            return materials.upload(tutor, a.filename(), a.mimeType(), bytes.length,
                                    new ByteArrayInputStream(bytes));
                        }),
                tool(arguments, "download_material", "Скачать материал",
                        "Возвращает имя файла и его содержимое в Base64. Поддерживает файлы до 4 МиБ.", McpToolGroup.READ,
                        schema(props("materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("materialId")), MaterialId.class, (tutor, a) -> {
                            var file = materials.loadForDownload(tutor, a.materialId(), true);
                            if (file.sizeBytes() > MAX_MCP_FILE_BYTES) throw new IllegalArgumentException(FILE_LIMIT);
                            try (var input = file.resource().getInputStream()) {
                                var bytes = input.readNBytes(MAX_MCP_FILE_BYTES + 1);
                                if (bytes.length > MAX_MCP_FILE_BYTES) throw new IllegalArgumentException(FILE_LIMIT);
                                return new Download(file.originalName(), bytes.length, Base64.getEncoder().encodeToString(bytes));
                            } catch (IOException exception) {
                                throw new IllegalStateException("Не удалось прочитать файл материала", exception);
                            }
                        }),
                tool(arguments, "delete_material", "Удалить материал",
                        "Удаляет файл из библиотеки преподавателя, а не отдельное прикрепление.", McpToolGroup.DANGEROUS,
                        schema(props("materialId", boundedInteger("ID файла из list_materials", 1, null),
                                "confirm", props("type", "boolean", "const", true)), List.of("materialId", "confirm")),
                        Delete.class, (tutor, a) -> {
                            materials.deleteMaterial(tutor, a.materialId());
                            return Map.of("deleted", true);
                        }),
                tool(arguments, "attach_template_material", "Прикрепить файл к шаблону",
                        "Прикрепляет файл библиотеки.", McpToolGroup.WRITE,
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("templateId", "materialId")),
                        TemplateMaterial.class, (tutor, a) -> templates.attachMaterial(tutor, a.templateId(), a.materialId())),
                tool(arguments, "detach_template_material", "Открепить файл от шаблона",
                        "Открепляет файл, не удаляя его из библиотеки.", McpToolGroup.WRITE,
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("templateId", "materialId")),
                        TemplateMaterial.class, (tutor, a) -> templates.detachMaterial(tutor, a.templateId(), a.materialId())),
                tool(arguments, "attach_template_lesson_material", "Прикрепить файл к уроку шаблона",
                        "Прикрепляет файл библиотеки.", McpToolGroup.WRITE,
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("templateId", "lessonId", "materialId")),
                        TemplateLessonMaterial.class, (tutor, a) -> templates.attachLessonMaterial(tutor, a.templateId(), a.lessonId(), a.materialId())),
                tool(arguments, "detach_template_lesson_material", "Открепить файл от урока шаблона",
                        "Открепляет файл, не удаляя его из библиотеки.", McpToolGroup.WRITE,
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("templateId", "lessonId", "materialId")),
                        TemplateLessonMaterial.class, (tutor, a) -> templates.detachLessonMaterial(tutor, a.templateId(), a.lessonId(), a.materialId())),
                tool(arguments, "attach_course_material", "Прикрепить файл к курсу ученика",
                        "Прикрепляет файл библиотеки.", McpToolGroup.WRITE,
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("courseId", "materialId")),
                        CourseMaterial.class, (tutor, a) -> courses.attachMaterial(tutor, a.courseId(), a.materialId())),
                tool(arguments, "detach_course_material", "Открепить файл от курса ученика",
                        "Открепляет файл, не удаляя его из библиотеки.", McpToolGroup.WRITE,
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("courseId", "materialId")),
                        CourseMaterial.class, (tutor, a) -> courses.detachMaterial(tutor, a.courseId(), a.materialId())),
                tool(arguments, "attach_course_lesson_material", "Прикрепить файл к уроку курса",
                        "Прикрепляет файл библиотеки.", McpToolGroup.WRITE,
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("courseId", "lessonId", "materialId")),
                        CourseLessonMaterial.class, (tutor, a) -> courses.attachLessonMaterial(tutor, a.courseId(), a.lessonId(), a.materialId())),
                tool(arguments, "detach_course_lesson_material", "Открепить файл от урока курса",
                        "Открепляет собственный или скрывает унаследованный файл, не удаляя его из библиотеки.", McpToolGroup.WRITE,
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "materialId", boundedInteger("ID файла из list_materials", 1, null)),
                                List.of("courseId", "lessonId", "materialId")),
                        CourseLessonMaterial.class, (tutor, a) -> courses.detachLessonMaterial(tutor, a.courseId(), a.lessonId(), a.materialId()))
        );
    }

    private static byte[] decode(String content) {
        if (content.length() > MAX_BASE64_LENGTH) throw new IllegalArgumentException(FILE_LIMIT);
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(content);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Некорректный Base64 в contentBase64");
        }
        if (bytes.length > MAX_MCP_FILE_BYTES) throw new IllegalArgumentException(FILE_LIMIT);
        return bytes;
    }

    private static <T> McpToolDefinition tool(McpArguments arguments, String name, String title, String description,
                                              McpToolGroup group, Map<String, Object> schema, Class<T> type,
                                              BiFunction<Long, T, Object> call) {
        return new McpToolDefinition(name, title, description, group, schema,
                (context, raw) -> call.apply(context.tutorId(), arguments.parse(raw, type)));
    }

    private record Upload(@NotBlank @Size(max = 255) String filename, @Size(max = 255) String mimeType,
                          @NotBlank String contentBase64) {
    }

    private record MaterialId(@NotNull @Positive Long materialId) {
    }

    private record Delete(@NotNull @Positive Long materialId, @NotNull @AssertTrue Boolean confirm) {
    }

    private record TemplateMaterial(@NotNull @Positive Long templateId,
            @NotNull @Positive Long materialId) {
    }

    private record TemplateLessonMaterial(@NotNull @Positive Long templateId,
            @NotNull @Positive Long lessonId,
            @NotNull @Positive Long materialId) {
    }

    private record CourseMaterial(@NotNull @Positive Long courseId,
            @NotNull @Positive Long materialId) {
    }

    private record CourseLessonMaterial(@NotNull @Positive Long courseId,
            @NotNull @Positive Long lessonId,
            @NotNull @Positive Long materialId) {
    }

    record Download(String originalName, int sizeBytes, String contentBase64) {
    }
}
