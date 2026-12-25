package com.infsys.portal.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.MaterialBriefView;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.application.StudentCourseView;
import com.infsys.identity.application.TokenHashing;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.materials.application.MaterialService;
import com.infsys.portal.persistence.StudentPortal;
import com.infsys.portal.persistence.StudentPortalMember;
import com.infsys.portal.persistence.StudentPortalMemberRepository;
import com.infsys.portal.persistence.StudentPortalRepository;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StudentPortalService {
    private static final int PORTAL_TOKEN_BYTES = 18;
    private static final long DEFAULT_PAST_DAYS = 30;
    private static final long DEFAULT_FUTURE_DAYS = 90;

    private final StudentPortalRepository portals;
    private final StudentPortalMemberRepository members;
    private final StudentProfileRepository students;
    private final UserAccountRepository accounts;
    private final LessonRepository lessons;
    private final StudentCourseService courseService;
    private final MaterialService materialService;

    public StudentPortalService(StudentPortalRepository portals,
                                StudentPortalMemberRepository members,
                                StudentProfileRepository students,
                                UserAccountRepository accounts,
                                LessonRepository lessons,
                                StudentCourseService courseService,
                                MaterialService materialService) {
        this.portals = portals;
        this.members = members;
        this.students = students;
        this.accounts = accounts;
        this.lessons = lessons;
        this.courseService = courseService;
        this.materialService = materialService;
    }

    @Transactional
    public PortalView attachByTokenOrUrl(String existingPortalToken, String rawTokenOrUrl, Instant from, Instant to) {
        return attachByTokenOrUrl(existingPortalToken, rawTokenOrUrl, false, from, to);
    }

    @Transactional
    public PortalView attachByTokenOrUrl(String existingPortalToken,
                                         String rawTokenOrUrl,
                                         boolean strictMerge,
                                         Instant from,
                                         Instant to) {
        String shareToken = extractShareToken(rawTokenOrUrl);
        var profile = students.findByShareToken(shareToken)
                .orElseThrow(() -> new ResourceNotFoundException("Ссылка ученика недействительна или отключена репетитором"));

        var existingPortal = findExistingPortal(existingPortalToken);
        StudentPortal portal;
        if (existingPortal == null) {
            portal = portals.saveAndFlush(new StudentPortal(TokenHashing.generateToken(PORTAL_TOKEN_BYTES)));
        } else {
            var currentProfiles = loadActiveProfiles(existingPortal.getId());
            String mismatchReason = checkMergeCompatibility(currentProfiles, profile);
            if (mismatchReason != null) {
                if (strictMerge) {
                    throw new ConflictException("PORTAL_STUDENT_MISMATCH", mismatchReason);
                }
                // При прямом переходе по ссылке другого ученика открываем отдельный кабинет, не смешивая профили
                portal = portals.saveAndFlush(new StudentPortal(TokenHashing.generateToken(PORTAL_TOKEN_BYTES)));
            } else {
                portal = existingPortal;
            }
        }

        var key = new StudentPortalMember.Key(portal.getId(), profile.getId());
        var member = members.findById(key)
                .orElseGet(() -> new StudentPortalMember(portal.getId(), profile.getId(), shareToken));
        member.setJoinedShareToken(shareToken);
        members.saveAndFlush(member);

        return buildPortalView(portal, from, to);
    }

    @Transactional(readOnly = true)
    public PortalView getPortal(String portalToken, Instant from, Instant to) {
        var portal = requirePortal(portalToken);
        return buildPortalView(portal, from, to);
    }

    @Transactional
    public PortalView detachProfile(String portalToken, long studentProfileId, Instant from, Instant to) {
        var portal = requirePortal(portalToken);
        members.deleteByIdPortalIdAndIdStudentProfileId(portal.getId(), studentProfileId);
        members.flush();
        return buildPortalView(portal, from, to);
    }

    @Transactional(readOnly = true)
    public MaterialService.DownloadPayload loadMaterialForPortal(String portalToken, long materialId, boolean download) {
        var portal = requirePortal(portalToken);
        var activeProfiles = loadActiveProfiles(portal.getId());
        for (var profile : activeProfiles) {
            var curriculum = courseService.getStudentCurriculum(profile.getTutorId(), profile.getId());
            if (containsVisibleMaterial(curriculum, materialId)) {
                return materialService.loadForDownload(profile.getTutorId(), materialId, download);
            }
        }
        throw new ResourceNotFoundException("Материал не найден или недоступен ученику: " + materialId);
    }

    private PortalView buildPortalView(StudentPortal portal, Instant from, Instant to) {
        var activeProfiles = loadActiveProfiles(portal.getId());
        if (activeProfiles.isEmpty()) {
            return new PortalView(portal.getToken(), List.of(), List.of(), List.of());
        }

        var tutorIds = activeProfiles.stream().map(StudentProfile::getTutorId).distinct().toList();
        var tutorEmails = accounts.findAllById(tutorIds).stream()
                .collect(Collectors.toMap(UserAccount::getId, UserAccount::getEmail));
        var profilesById = activeProfiles.stream()
                .collect(Collectors.toMap(StudentProfile::getId, Function.identity()));

        var profileViews = activeProfiles.stream()
                .map(profile -> new PortalProfileView(
                        profile.getId(),
                        displayName(profile),
                        profile.getTutorId(),
                        tutorEmails.getOrDefault(profile.getTutorId(), "Репетитор #" + profile.getTutorId())))
                .toList();

        Instant effectiveFrom = from != null ? from : Instant.now().minus(DEFAULT_PAST_DAYS, ChronoUnit.DAYS);
        Instant effectiveTo = to != null ? to : Instant.now().plus(DEFAULT_FUTURE_DAYS, ChronoUnit.DAYS);
        if (!effectiveTo.isAfter(effectiveFrom)) {
            effectiveTo = effectiveFrom.plus(DEFAULT_FUTURE_DAYS, ChronoUnit.DAYS);
        }

        var studentIds = activeProfiles.stream().map(StudentProfile::getId).toList();
        var calendarLessons = lessons.findStudentCalendarLessons(studentIds, effectiveFrom, effectiveTo);
        var lessonIds = calendarLessons.stream().map(Lesson::getId).toList();
        var topicsByLessonId = courseService.findTopicsByClassIds(lessonIds);

        var lessonViews = calendarLessons.stream()
                .map(lesson -> {
                    var profile = profilesById.get(lesson.getStudentId());
                    return new PortalLessonView(
                            lesson.getId(),
                            lesson.getStudentId(),
                            profile != null ? displayName(profile) : "Ученик",
                            lesson.getTutorId(),
                            tutorEmails.getOrDefault(lesson.getTutorId(), "Репетитор #" + lesson.getTutorId()),
                            lesson.getStartAt(),
                            lesson.getEndAt(),
                            lesson.getStatus(),
                            topicsByLessonId.getOrDefault(lesson.getId(), List.of()));
                })
                .toList();

        var courseViews = new ArrayList<PortalCourseView>();
        for (var profile : activeProfiles) {
            var curriculum = courseService.getStudentCurriculum(profile.getTutorId(), profile.getId());
            String tutorEmail = tutorEmails.getOrDefault(profile.getTutorId(), "Репетитор #" + profile.getTutorId());
            String studentName = displayName(profile);
            for (var course : curriculum.courses()) {
                courseViews.add(toPortalCourseView(profile.getTutorId(), tutorEmail, studentName, course));
            }
        }

        return new PortalView(portal.getToken(), profileViews, lessonViews, courseViews);
    }

    private PortalCourseView toPortalCourseView(long tutorId,
                                                String tutorEmail,
                                                String studentName,
                                                StudentCourseView course) {
        var courseLessons = course.lessons().stream()
                .map(lesson -> new PortalCourseLessonView(
                        lesson.id(),
                        lesson.position(),
                        lesson.title(),
                        lesson.description(),
                        lesson.completed(),
                        lesson.materials(),
                        lesson.assignedLesson()))
                .toList();
        return new PortalCourseView(
                course.id(),
                course.studentId(),
                studentName,
                tutorId,
                tutorEmail,
                course.title(),
                course.description(),
                course.materials(),
                courseLessons);
    }

    private List<StudentProfile> loadActiveProfiles(long portalId) {
        var portalMembers = members.findByIdPortalIdOrderByAddedAtAsc(portalId);
        if (portalMembers.isEmpty()) {
            return List.of();
        }
        var profileIds = portalMembers.stream().map(m -> m.getId().getStudentProfileId()).toList();
        var loaded = students.findAllById(profileIds).stream()
                .collect(Collectors.toMap(StudentProfile::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        var active = new ArrayList<StudentProfile>();
        for (var member : portalMembers) {
            var profile = loaded.get(member.getId().getStudentProfileId());
            if (profile != null && profile.getShareToken() != null
                    && Objects.equals(profile.getShareToken(), member.getJoinedShareToken())) {
                active.add(profile);
            }
        }
        return active;
    }

    private StudentPortal findExistingPortal(String existingPortalToken) {
        if (existingPortalToken == null || existingPortalToken.isBlank()) {
            return null;
        }
        return portals.findByToken(existingPortalToken.trim()).orElse(null);
    }

    private static String checkMergeCompatibility(List<StudentProfile> currentProfiles, StudentProfile candidate) {
        for (var existing : currentProfiles) {
            if (Objects.equals(existing.getId(), candidate.getId())) {
                continue;
            }
            if (existing.getTutorId() == candidate.getTutorId()) {
                return "Нельзя добавить другого ученика того же репетитора в одно окно";
            }
            if (!isSameStudentName(existing, candidate)) {
                return "В одном окне можно объединять только курсы одного ученика (открыт «"
                        + displayName(existing) + "», а ссылка выдана для «" + displayName(candidate) + "»)";
            }
        }
        return null;
    }

    private static boolean isSameStudentName(StudentProfile a, StudentProfile b) {
        String firstA = a.getFirstName() == null ? "" : a.getFirstName().trim();
        String firstB = b.getFirstName() == null ? "" : b.getFirstName().trim();
        if (!firstA.equalsIgnoreCase(firstB)) {
            return false;
        }
        String lastA = a.getLastName() == null ? "" : a.getLastName().trim();
        String lastB = b.getLastName() == null ? "" : b.getLastName().trim();
        if (!lastA.isEmpty() && !lastB.isEmpty()) {
            return lastA.equalsIgnoreCase(lastB);
        }
        return true;
    }

    private StudentPortal requirePortal(String portalToken) {
        if (portalToken == null || portalToken.isBlank()) {
            throw new ResourceNotFoundException("Кабинет ученика не найден");
        }
        return portals.findByToken(portalToken.trim())
                .orElseThrow(() -> new ResourceNotFoundException("Кабинет ученика не найден"));
    }

    private static boolean containsVisibleMaterial(StudentCourseView.StudentCurriculumView curriculum, long materialId) {
        for (var course : curriculum.courses()) {
            for (var mat : course.materials()) {
                if (mat.id() == materialId) {
                    return true;
                }
            }
            for (var lesson : course.lessons()) {
                for (var mat : lesson.materials()) {
                    if (mat.id() == materialId) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static String extractShareToken(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new IllegalArgumentException("Укажите ссылку или код приглашения");
        }
        String clean = rawInput.trim();
        int hashIdx = clean.indexOf('#');
        if (hashIdx >= 0) {
            clean = clean.substring(0, hashIdx);
        }
        int queryIdx = clean.indexOf('?');
        if (queryIdx >= 0) {
            clean = clean.substring(0, queryIdx);
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        int slashIdx = clean.lastIndexOf('/');
        String token = slashIdx >= 0 ? clean.substring(slashIdx + 1).trim() : clean.trim();
        if (token.isEmpty()) {
            throw new IllegalArgumentException("Некорректная ссылка или код приглашения");
        }
        return token;
    }

    private static String displayName(StudentProfile profile) {
        if (profile.getLastName() == null || profile.getLastName().isBlank()) {
            return profile.getFirstName();
        }
        return profile.getFirstName() + " " + profile.getLastName().trim();
    }

    public record PortalView(
            String portalToken,
            List<PortalProfileView> profiles,
            List<PortalLessonView> lessons,
            List<PortalCourseView> courses) {
    }

    public record PortalProfileView(
            long studentId,
            String studentName,
            long tutorId,
            String tutorEmail) {
    }

    public record PortalLessonView(
            long id,
            long studentId,
            String studentName,
            long tutorId,
            String tutorEmail,
            Instant startAt,
            Instant endAt,
            LessonStatus status,
            List<LessonTopicSummary> topics) {
    }

    public record PortalCourseView(
            long id,
            long studentId,
            String studentName,
            long tutorId,
            String tutorEmail,
            String title,
            String description,
            List<MaterialBriefView> materials,
            List<PortalCourseLessonView> lessons) {
    }

    public record PortalCourseLessonView(
            long id,
            int position,
            String title,
            String description,
            boolean completed,
            List<MaterialBriefView> materials,
            LessonSummaryQueryService.LessonBrief assignedLesson) {
    }
}
