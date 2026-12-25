package com.infsys.portal.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.MaterialBriefView;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.application.StudentCourseView;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.materials.application.MaterialService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class StudentPortalService {
    private static final long DEFAULT_PAST_DAYS = 30;
    private static final long DEFAULT_FUTURE_DAYS = 90;

    private final StudentProfileRepository students;
    private final UserAccountRepository accounts;
    private final LessonRepository lessons;
    private final StudentCourseService courseService;
    private final MaterialService materialService;

    public StudentPortalService(StudentProfileRepository students,
                                UserAccountRepository accounts,
                                LessonRepository lessons,
                                StudentCourseService courseService,
                                MaterialService materialService) {
        this.students = students;
        this.accounts = accounts;
        this.lessons = lessons;
        this.courseService = courseService;
        this.materialService = materialService;
    }

    @Transactional(readOnly = true)
    public PortalView getPortal(String shareToken, Instant from, Instant to) {
        var profile = requireProfile(shareToken);
        var tutorEmail = accounts.findById(profile.getTutorId()).map(UserAccount::getEmail).orElseThrow();
        var now = Instant.now();
        var effectiveFrom = from != null ? from : now.minus(DEFAULT_PAST_DAYS, ChronoUnit.DAYS);
        var effectiveTo = to != null ? to : now.plus(DEFAULT_FUTURE_DAYS, ChronoUnit.DAYS);
        if (!effectiveTo.isAfter(effectiveFrom)) {
            effectiveTo = effectiveFrom.plus(DEFAULT_FUTURE_DAYS, ChronoUnit.DAYS);
        }

        var calendarLessons = lessons.findStudentCalendarLessons(
                profile.getTutorId(), profile.getId(), effectiveFrom, effectiveTo);
        var topics = courseService.findTopicsByClassIds(calendarLessons.stream().map(Lesson::getId).toList());
        var lessonViews = calendarLessons.stream().map(lesson -> new PortalLessonView(
                lesson.getId(), lesson.getStartAt(), lesson.getEndAt(), lesson.getStatus(),
                topics.getOrDefault(lesson.getId(), List.of()))).toList();
        var courses = courseService.getStudentCurriculum(profile.getTutorId(), profile.getId()).courses().stream()
                .map(StudentPortalService::toPortalCourseView).toList();

        var lastName = profile.getLastName();
        var studentName = lastName == null || lastName.isBlank()
                ? profile.getFirstName() : profile.getFirstName() + " " + lastName.trim();
        return new PortalView(studentName, tutorEmail, lessonViews, courses);
    }

    @Transactional(readOnly = true)
    public MaterialService.DownloadPayload loadMaterialForPortal(String shareToken, long materialId, boolean download) {
        var profile = requireProfile(shareToken);
        var curriculum = courseService.getStudentCurriculum(profile.getTutorId(), profile.getId());
        for (var course : curriculum.courses()) {
            if (hasMaterial(course.materials(), materialId)
                    || course.lessons().stream().anyMatch(lesson -> hasMaterial(lesson.materials(), materialId))) {
                return materialService.loadForDownload(profile.getTutorId(), materialId, download);
            }
        }
        throw new ResourceNotFoundException("Материал не найден или недоступен ученику: " + materialId);
    }

    private StudentProfile requireProfile(String shareToken) {
        return students.findByShareToken(shareToken).orElseThrow(() ->
                new ResourceNotFoundException("Ссылка ученика недействительна или отключена репетитором"));
    }

    private static boolean hasMaterial(List<MaterialBriefView> materials, long id) {
        return materials.stream().anyMatch(material -> material.id() == id);
    }

    private static PortalCourseView toPortalCourseView(StudentCourseView course) {
        var courseLessons = course.lessons().stream().map(lesson -> new PortalCourseLessonView(
                lesson.id(), lesson.position(), lesson.title(), lesson.description(),
                lesson.completed(), lesson.materials(), lesson.assignedLesson())).toList();
        return new PortalCourseView(course.id(), course.title(), course.description(), course.materials(), courseLessons);
    }

    public record PortalView(String studentName, String tutorEmail,
                             List<PortalLessonView> lessons, List<PortalCourseView> courses) {
    }

    public record PortalLessonView(long id, Instant startAt, Instant endAt, LessonStatus status,
                                   List<LessonTopicSummary> topics) {
    }

    public record PortalCourseView(long id, String title, String description, List<MaterialBriefView> materials,
                                   List<PortalCourseLessonView> lessons) {
    }

    public record PortalCourseLessonView(long id, int position, String title, String description, boolean completed,
                                         List<MaterialBriefView> materials,
                                         LessonSummaryQueryService.LessonBrief assignedLesson) {
    }
}
