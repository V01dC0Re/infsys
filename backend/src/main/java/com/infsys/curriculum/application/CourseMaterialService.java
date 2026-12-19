package com.infsys.curriculum.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.persistence.StudentCourse;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.materials.application.MaterialPreview;
import com.infsys.materials.domain.MaterialStatus;
import com.infsys.materials.persistence.Material;
import com.infsys.materials.persistence.MaterialRepository;
import com.infsys.materials.persistence.StudentCourseMaterial;
import com.infsys.materials.persistence.StudentCourseMaterialRepository;
import com.infsys.materials.persistence.StudentLessonHiddenMaterial;
import com.infsys.materials.persistence.StudentLessonHiddenMaterialRepository;
import com.infsys.materials.persistence.StudentLessonMaterial;
import com.infsys.materials.persistence.StudentLessonMaterialRepository;
import com.infsys.materials.persistence.StudentLessonMaterialSnapshot;
import com.infsys.materials.persistence.StudentLessonMaterialSnapshotRepository;
import com.infsys.materials.persistence.TemplateCourseMaterial;
import com.infsys.materials.persistence.TemplateCourseMaterialRepository;
import com.infsys.materials.persistence.TemplateLessonMaterial;
import com.infsys.materials.persistence.TemplateLessonMaterialRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Материалы курса и урока: привязка, наследование и снимок.
 *
 * <p>Модель повторяет наследование контента (`docs/course-inheritance.md`):
 * <ul>
 *   <li>материалы курса-шаблона наследуются курсом ученика как название и
 *       описание — свои материалы курса полностью переопределяют набор
 *       шаблона ({@code student_courses.override_materials});</li>
 *   <li>материалы урока шаблона видны в уроке ученика; ученик может скрыть
 *       отдельный файл шаблона и добавить свои — это дельта, шаблон не
 *       меняется;</li>
 *   <li>пройденный урок фиксирует итоговый список файлов снимком.</li>
 * </ul>
 */
@Service
public class CourseMaterialService {
    private final MaterialRepository materials;
    private final TemplateCourseMaterialRepository templateCourseMaterials;
    private final TemplateLessonMaterialRepository templateLessonMaterials;
    private final StudentCourseMaterialRepository courseMaterials;
    private final StudentLessonMaterialRepository lessonMaterials;
    private final StudentLessonHiddenMaterialRepository hiddenMaterials;
    private final StudentLessonMaterialSnapshotRepository snapshots;

    public CourseMaterialService(MaterialRepository materials,
                                 TemplateCourseMaterialRepository templateCourseMaterials,
                                 TemplateLessonMaterialRepository templateLessonMaterials,
                                 StudentCourseMaterialRepository courseMaterials,
                                 StudentLessonMaterialRepository lessonMaterials,
                                 StudentLessonHiddenMaterialRepository hiddenMaterials,
                                 StudentLessonMaterialSnapshotRepository snapshots) {
        this.materials = materials;
        this.templateCourseMaterials = templateCourseMaterials;
        this.templateLessonMaterials = templateLessonMaterials;
        this.courseMaterials = courseMaterials;
        this.lessonMaterials = lessonMaterials;
        this.hiddenMaterials = hiddenMaterials;
        this.snapshots = snapshots;
    }

    /** Итоговые материалы урока: видимые и скрытые учеником файлы шаблона. */
    public record LessonMaterials(List<MaterialBriefView> visible, List<MaterialBriefView> hidden) {
        static LessonMaterials empty() {
            return new LessonMaterials(List.of(), List.of());
        }
    }

    // ------------------------------------------------------------------
    // Чтение
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<MaterialBriefView> templateMaterials(long tutorId, long templateId) {
        var links = templateCourseMaterials.findByIdTemplateIdOrderByPosition(templateId);
        return briefs(tutorId, links.stream().map(link -> link.getId().getMaterialId()).toList(), false);
    }

    @Transactional(readOnly = true)
    public Map<Long, List<MaterialBriefView>> templateLessonsMaterials(long tutorId,
                                                                       Collection<Long> templateLessonIds) {
        if (templateLessonIds.isEmpty()) {
            return Map.of();
        }
        var grouped = templateLessonMaterials.findByIdTemplateLessonIdIn(templateLessonIds).stream()
                .collect(Collectors.groupingBy(
                        link -> link.getId().getTemplateLessonId(),
                        LinkedHashMap::new,
                        Collectors.toList()));
        var materialIds = grouped.values().stream()
                .flatMap(List::stream)
                .map(link -> link.getId().getMaterialId())
                .collect(Collectors.toSet());
        var byId = materialBriefs(tutorId, materialIds);

        var result = new LinkedHashMap<Long, List<MaterialBriefView>>();
        for (var entry : grouped.entrySet()) {
            var sorted = entry.getValue().stream()
                    .sorted(TemplateLessonMaterialOrder.INSTANCE)
                    .toList();
            result.put(entry.getKey(), sorted.stream()
                    .map(link -> inheritedBrief(byId.get(link.getId().getMaterialId())))
                    .filter(Objects::nonNull)
                    .toList());
        }
        return result;
    }

    /** Материалы курса ученика: свои (если переопределены) или из шаблона. */
    @Transactional(readOnly = true)
    public List<MaterialBriefView> courseMaterials(long tutorId, StudentCourse course) {
        if (course.isMaterialsOverridden()) {
            var links = courseMaterials.findByIdCourseIdOrderByPosition(course.getId());
            return briefs(tutorId, links.stream().map(link -> link.getId().getMaterialId()).toList(), false);
        }
        if (course.getTemplateId() == null) {
            return List.of();
        }
        var links = templateCourseMaterials.findByIdTemplateIdOrderByPosition(course.getTemplateId());
        return briefs(tutorId, links.stream().map(link -> link.getId().getMaterialId()).toList(), false);
    }

    @Transactional(readOnly = true)
    public Map<Long, LessonMaterials> lessonsMaterials(long tutorId, List<StudentLesson> lessons) {
        if (lessons.isEmpty()) {
            return Map.of();
        }
        var lessonIds = lessons.stream().map(StudentLesson::getId).toList();
        var doneIds = lessons.stream().filter(StudentLesson::isDone).map(StudentLesson::getId).toList();
        var templateLessonIds = lessons.stream()
                .map(StudentLesson::getTemplateLessonId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        var templateLinks = templateLessonIds.isEmpty()
                ? List.<TemplateLessonMaterial>of()
                : templateLessonMaterials.findByIdTemplateLessonIdIn(templateLessonIds);
        var ownLinks = lessonMaterials.findByIdStudentLessonIdIn(lessonIds);
        var hiddenLinks = hiddenMaterials.findByIdStudentLessonIdIn(lessonIds);
        var snapshotRows = doneIds.isEmpty()
                ? List.<StudentLessonMaterialSnapshot>of()
                : snapshots.findByIdStudentLessonIdIn(doneIds);

        var materialIds = new HashSet<Long>();
        templateLinks.forEach(link -> materialIds.add(link.getId().getMaterialId()));
        ownLinks.forEach(link -> materialIds.add(link.getId().getMaterialId()));
        hiddenLinks.forEach(link -> materialIds.add(link.getId().getMaterialId()));
        snapshotRows.forEach(row -> materialIds.add(row.getId().getMaterialId()));
        var byId = materialBriefs(tutorId, materialIds);

        var templateByLesson = templateLinks.stream()
                .collect(Collectors.groupingBy(link -> link.getId().getTemplateLessonId()));
        var ownByLesson = ownLinks.stream()
                .collect(Collectors.groupingBy(link -> link.getId().getStudentLessonId()));
        var hiddenByLesson = hiddenLinks.stream()
                .collect(Collectors.groupingBy(link -> link.getId().getStudentLessonId()));
        var snapshotByLesson = snapshotRows.stream()
                .collect(Collectors.groupingBy(row -> row.getId().getStudentLessonId()));

        var result = new LinkedHashMap<Long, LessonMaterials>();
        for (var lesson : lessons) {
            if (lesson.isDone()) {
                var rows = snapshotByLesson.getOrDefault(lesson.getId(), List.of()).stream()
                        .sorted(java.util.Comparator.comparingInt(StudentLessonMaterialSnapshot::getPosition))
                        .toList();
                var visible = rows.stream()
                        .map(row -> brief(byId.get(row.getId().getMaterialId()), row.isInherited()))
                        .filter(Objects::nonNull)
                        .toList();
                result.put(lesson.getId(), new LessonMaterials(visible, List.of()));
                continue;
            }
            var inheritedLinks = lesson.getTemplateLessonId() == null
                    ? List.<TemplateLessonMaterial>of()
                    : templateByLesson.getOrDefault(lesson.getTemplateLessonId(), List.of()).stream()
                            .sorted(TemplateLessonMaterialOrder.INSTANCE)
                            .toList();
            var hiddenIds = hiddenByLesson.getOrDefault(lesson.getId(), List.of()).stream()
                    .map(link -> link.getId().getMaterialId())
                    .collect(Collectors.toSet());
            var visible = new ArrayList<MaterialBriefView>();
            var hidden = new ArrayList<MaterialBriefView>();
            for (var link : inheritedLinks) {
                var brief = brief(byId.get(link.getId().getMaterialId()), true);
                if (brief == null) {
                    continue;
                }
                if (hiddenIds.contains(link.getId().getMaterialId())) {
                    hidden.add(brief);
                } else {
                    visible.add(brief);
                }
            }
            ownByLesson.getOrDefault(lesson.getId(), List.of()).stream()
                    .sorted(java.util.Comparator.comparingInt(StudentLessonMaterial::getPosition))
                    .forEach(link -> {
                        var brief = brief(byId.get(link.getId().getMaterialId()), false);
                        if (brief != null) {
                            visible.add(brief);
                        }
                    });
            result.put(lesson.getId(), new LessonMaterials(List.copyOf(visible), List.copyOf(hidden)));
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Запись: шаблон
    // ------------------------------------------------------------------

    @Transactional
    public void attachToTemplate(long tutorId, long templateId, long materialId) {
        requireReady(tutorId, materialId);
        var key = new TemplateCourseMaterial.Key(templateId, materialId);
        if (!templateCourseMaterials.existsById(key)) {
            templateCourseMaterials.save(new TemplateCourseMaterial(templateId, materialId, nextTemplatePosition(templateId)));
        }
    }

    @Transactional
    public void detachFromTemplate(long templateId, long materialId) {
        templateCourseMaterials.deleteById(new TemplateCourseMaterial.Key(templateId, materialId));
    }

    @Transactional
    public void attachToTemplateLesson(long tutorId, long templateLessonId, long materialId) {
        requireReady(tutorId, materialId);
        var key = new TemplateLessonMaterial.Key(templateLessonId, materialId);
        if (!templateLessonMaterials.existsById(key)) {
            templateLessonMaterials.save(new TemplateLessonMaterial(
                    templateLessonId, materialId, nextTemplateLessonPosition(templateLessonId)));
        }
    }

    @Transactional
    public void detachFromTemplateLesson(long templateLessonId, long materialId) {
        templateLessonMaterials.deleteById(new TemplateLessonMaterial.Key(templateLessonId, materialId));
    }

    // ------------------------------------------------------------------
    // Запись: курс ученика
    // ------------------------------------------------------------------

    @Transactional
    public void attachToCourse(long tutorId, StudentCourse course, long materialId) {
        requireReady(tutorId, materialId);
        ensureCourseOverride(tutorId, course);
        var key = new StudentCourseMaterial.Key(course.getId(), materialId);
        if (!courseMaterials.existsById(key)) {
            courseMaterials.save(new StudentCourseMaterial(
                    course.getId(), materialId, nextCoursePosition(course.getId())));
        }
    }

    @Transactional
    public void detachFromCourse(StudentCourse course, long materialId) {
        if (!course.isMaterialsOverridden()) {
            return;
        }
        courseMaterials.deleteById(new StudentCourseMaterial.Key(course.getId(), materialId));
    }

    // ------------------------------------------------------------------
    // Запись: урок ученика (дельта поверх шаблона)
    // ------------------------------------------------------------------

    @Transactional
    public void attachToLesson(long tutorId, StudentLesson lesson, long materialId) {
        requireReady(tutorId, materialId);
        requireNotDone(lesson);
        var hiddenKey = new StudentLessonHiddenMaterial.Key(lesson.getId(), materialId);
        if (hiddenMaterials.existsById(hiddenKey)) {
            // Файл шаблона был скрыт — прикрепление возвращает его.
            hiddenMaterials.deleteById(hiddenKey);
            return;
        }
        if (templateHasMaterial(lesson, materialId)) {
            return;
        }
        var key = new StudentLessonMaterial.Key(lesson.getId(), materialId);
        if (!lessonMaterials.existsById(key)) {
            lessonMaterials.save(new StudentLessonMaterial(
                    lesson.getId(), materialId, nextLessonPosition(lesson.getId())));
        }
    }

    @Transactional
    public void detachFromLesson(StudentLesson lesson, long materialId) {
        requireNotDone(lesson);
        var ownKey = new StudentLessonMaterial.Key(lesson.getId(), materialId);
        if (lessonMaterials.existsById(ownKey)) {
            lessonMaterials.deleteById(ownKey);
            return;
        }
        if (templateHasMaterial(lesson, materialId)) {
            var hiddenKey = new StudentLessonHiddenMaterial.Key(lesson.getId(), materialId);
            if (!hiddenMaterials.existsById(hiddenKey)) {
                hiddenMaterials.save(new StudentLessonHiddenMaterial(lesson.getId(), materialId));
            }
        }
    }

    // ------------------------------------------------------------------
    // Служебные операции модели наследования
    // ------------------------------------------------------------------

    /** Прохождение урока: итоговый список файлов фиксируется снимком. */
    @Transactional
    public void snapshotLesson(long tutorId, StudentLesson lesson) {
        var resolved = lessonsMaterials(tutorId, List.of(lesson))
                .getOrDefault(lesson.getId(), LessonMaterials.empty());
        snapshots.deleteByIdStudentLessonId(lesson.getId());
        snapshotLinks(lesson.getId(), resolved.visible());
    }

    /**
     * Шаблон удаляется: материалы курса и уроков становятся своими, иначе
     * после каскадного удаления связей файлы пропали бы у учеников.
     */
    @Transactional
    public void materializeFromTemplate(long tutorId, StudentCourse course, List<StudentLesson> lessons) {
        ensureCourseOverride(tutorId, course);
        for (var lesson : lessons) {
            if (lesson.isDone() || lesson.getTemplateLessonId() == null) {
                continue;
            }
            var resolved = lessonsMaterials(tutorId, List.of(lesson))
                    .getOrDefault(lesson.getId(), LessonMaterials.empty());
            var position = nextLessonPosition(lesson.getId());
            for (var brief : resolved.visible()) {
                if (brief.inherited()) {
                    var key = new StudentLessonMaterial.Key(lesson.getId(), brief.id());
                    if (!lessonMaterials.existsById(key)) {
                        lessonMaterials.save(new StudentLessonMaterial(lesson.getId(), brief.id(), position++));
                    }
                }
            }
            hiddenMaterials.findByIdStudentLessonId(lesson.getId())
                    .forEach(link -> hiddenMaterials.deleteById(link.getId()));
        }
    }

    /** Отвязка урока от шаблона: унаследованные файлы становятся своими. */
    @Transactional
    public void materializeLesson(long tutorId, StudentLesson lesson) {
        if (lesson.getTemplateLessonId() == null || lesson.isDone()) {
            return;
        }
        var resolved = lessonsMaterials(tutorId, List.of(lesson))
                .getOrDefault(lesson.getId(), LessonMaterials.empty());
        var position = nextLessonPosition(lesson.getId());
        for (var brief : resolved.visible()) {
            if (brief.inherited()) {
                var key = new StudentLessonMaterial.Key(lesson.getId(), brief.id());
                if (!lessonMaterials.existsById(key)) {
                    lessonMaterials.save(new StudentLessonMaterial(lesson.getId(), brief.id(), position++));
                }
            }
        }
        hiddenMaterials.findByIdStudentLessonId(lesson.getId())
                .forEach(link -> hiddenMaterials.deleteById(link.getId()));
    }

    /** Сброс курса к шаблону: материалы снова наследуются. */
    @Transactional
    public void resetCourseMaterials(StudentCourse course) {
        courseMaterials.deleteByIdCourseId(course.getId());
        course.resetMaterials();
    }

    // ------------------------------------------------------------------
    // Внутреннее
    // ------------------------------------------------------------------

    private void ensureCourseOverride(long tutorId, StudentCourse course) {
        if (course.isMaterialsOverridden()) {
            return;
        }
        course.overrideMaterials(true);
        if (course.getTemplateId() == null) {
            return;
        }
        var templateLinks = templateCourseMaterials.findByIdTemplateIdOrderByPosition(course.getTemplateId()).stream()
                .sorted(TemplateCourseMaterialOrder.INSTANCE)
                .toList();
        var position = 0;
        for (var link : templateLinks) {
            var materialId = link.getId().getMaterialId();
            var key = new StudentCourseMaterial.Key(course.getId(), materialId);
            if (!courseMaterials.existsById(key)) {
                courseMaterials.save(new StudentCourseMaterial(course.getId(), materialId, position++));
            }
        }
    }

    private boolean templateHasMaterial(StudentLesson lesson, long materialId) {
        if (lesson.getTemplateLessonId() == null) {
            return false;
        }
        return templateLessonMaterials.existsById(
                new TemplateLessonMaterial.Key(lesson.getTemplateLessonId(), materialId));
    }

    private void snapshotLinks(long studentLessonId, List<MaterialBriefView> visible) {
        var position = 0;
        for (var brief : visible) {
            snapshots.save(new StudentLessonMaterialSnapshot(
                    studentLessonId, brief.id(), position++, brief.inherited()));
        }
    }

    private int nextTemplatePosition(long templateId) {
        return templateCourseMaterials.findByIdTemplateIdOrderByPosition(templateId).stream()
                .mapToInt(TemplateCourseMaterial::getPosition)
                .max()
                .orElse(-1) + 1;
    }

    private int nextTemplateLessonPosition(long templateLessonId) {
        return templateLessonMaterials.findByIdTemplateLessonIdOrderByPosition(templateLessonId).stream()
                .mapToInt(TemplateLessonMaterial::getPosition)
                .max()
                .orElse(-1) + 1;
    }

    private int nextCoursePosition(long courseId) {
        return courseMaterials.findByIdCourseIdOrderByPosition(courseId).stream()
                .mapToInt(StudentCourseMaterial::getPosition)
                .max()
                .orElse(-1) + 1;
    }

    private int nextLessonPosition(long studentLessonId) {
        return lessonMaterials.findByIdStudentLessonIdOrderByPosition(studentLessonId).stream()
                .mapToInt(StudentLessonMaterial::getPosition)
                .max()
                .orElse(-1) + 1;
    }

    private void requireReady(long tutorId, long materialId) {
        materials.findByIdAndOwnerIdAndStatus(materialId, tutorId, MaterialStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
    }

    private static void requireNotDone(StudentLesson lesson) {
        if (lesson.isDone()) {
            throw new ConflictException("LESSON_LOCKED", "Пройденный урок нельзя изменить");
        }
    }

    private <T> List<MaterialBriefView> briefs(long tutorId, List<Long> materialIds, boolean inherited) {
        var byId = materialBriefs(tutorId, materialIds);
        var result = new ArrayList<MaterialBriefView>(materialIds.size());
        for (var id : materialIds) {
            var brief = brief(byId.get(id), inherited);
            if (brief != null) {
                result.add(brief);
            }
        }
        return result;
    }

    private Map<Long, Material> materialBriefs(long tutorId, Collection<Long> materialIds) {
        if (materialIds.isEmpty()) {
            return Map.of();
        }
        return materials.findByOwnerIdAndIdIn(tutorId, materialIds).stream()
                .filter(material -> material.getStatus() == MaterialStatus.READY)
                .collect(Collectors.toMap(Material::getId, Function.identity()));
    }

    private static MaterialBriefView brief(Material material, boolean inherited) {
        if (material == null) {
            return null;
        }
        return new MaterialBriefView(
                material.getId(),
                material.getOriginalName(),
                material.getMimeType(),
                material.getSizeBytes(),
                MaterialPreview.isPreviewable(material.getMimeType()),
                inherited);
    }

    private static MaterialBriefView inheritedBrief(Material material) {
        return brief(material, true);
    }

    /** Компараторы по position для разных типов связей. */
    private static final class TemplateCourseMaterialOrder
            implements java.util.Comparator<TemplateCourseMaterial> {
        static final TemplateCourseMaterialOrder INSTANCE = new TemplateCourseMaterialOrder();

        @Override
        public int compare(TemplateCourseMaterial left, TemplateCourseMaterial right) {
            return Integer.compare(left.getPosition(), right.getPosition());
        }
    }

    private static final class TemplateLessonMaterialOrder
            implements java.util.Comparator<TemplateLessonMaterial> {
        static final TemplateLessonMaterialOrder INSTANCE = new TemplateLessonMaterialOrder();

        @Override
        public int compare(TemplateLessonMaterial left, TemplateLessonMaterial right) {
            return Integer.compare(left.getPosition(), right.getPosition());
        }
    }
}