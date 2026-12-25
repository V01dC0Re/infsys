import Icon from './Icon'
import {
  LESSON_STATUS_META,
  formatBytes,
  formatFullDate,
  formatShortDateTime,
  formatTimeRange,
} from '../utils/dateTime'

function MaterialRow({ material, onPreview, getDownloadUrl }) {
  return (
    <li className="portal-material-card">
      <div className="portal-material-info">
        <Icon name="file" size={16} />
        <div className="portal-material-meta">
          <strong>{material.originalName}</strong>
          <span className="empty-note">
            {formatBytes(material.sizeBytes)}
            {material.inherited ? ' · из шаблона курса' : ''}
          </span>
        </div>
      </div>
      <div className="action-group">
        {material.previewable && (
          <button
            type="button"
            className="ghost-button portal-download-link"
            onClick={() => onPreview(material)}
          >
            Открыть
          </button>
        )}
        <a
          href={getDownloadUrl(material.id)}
          download={material.originalName}
          className="primary-button link-button portal-download-link"
        >
          Скачать
        </a>
      </div>
    </li>
  )
}

export default function StudentLessonModal({
  modalData,
  courses,
  tutorEmail,
  studentName,
  onClose,
  onPreviewMaterial,
  getDownloadUrl,
}) {
  if (!modalData) {
    return null
  }

  const courseById = new Map((courses || []).map((course) => [course.id, course]))
  const lessonLookup = new Map()
  for (const course of courses || []) {
    for (const item of course.lessons || []) {
      lessonLookup.set(item.id, { course, lesson: item })
    }
  }

  if (modalData.kind === 'course-lesson') {
    const { course, lesson } = modalData
    const assigned = lesson.assignedLesson
    const assignedMeta = assigned
      ? LESSON_STATUS_META[assigned.status] || LESSON_STATUS_META.SCHEDULED
      : null

    return (
      <div className="modal-backdrop" role="presentation" onClick={onClose}>
        <div
          className="modal modal-wide"
          role="dialog"
          aria-modal="true"
          aria-labelledby="student-lesson-modal-title"
          onClick={(event) => event.stopPropagation()}
        >
          <div className="modal-header">
            <div>
              <div className="modal-title-row">
                <h2 id="student-lesson-modal-title">
                  #{lesson.position + 1} {lesson.title}
                </h2>
                <span className={`badge ${lesson.completed ? 'badge-completed' : 'badge-scheduled'}`}>
                  {lesson.completed ? 'Пройден' : 'Запланирован'}
                </span>
              </div>
              <p className="modal-sub">
                Курс «{course.title}» · Репетитор: {tutorEmail}
              </p>
            </div>
            <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">
              ×
            </button>
          </div>

          <div className="modal-body">
            <div className="portal-detail-box">
              <strong>Расписание</strong>
              {assigned ? (
                <div className="portal-schedule-line">
                  <span>{formatShortDateTime(assigned.startAt, assigned.endAt)}</span>
                  <span className={`badge ${assignedMeta.badgeClass}`}>{assignedMeta.label}</span>
                </div>
              ) : (
                <span className="empty-note">Дата занятия пока не назначена репетитором.</span>
              )}
            </div>

            <div className="portal-detail-box">
              <strong>Описание и план урока</strong>
              {lesson.description ? (
                <p className="portal-description-text">{lesson.description}</p>
              ) : (
                <span className="empty-note">Описание урока пока не добавлено.</span>
              )}
            </div>

            <div className="stack-xs">
              <strong>Материалы урока ({lesson.materials?.length || 0})</strong>
              {lesson.materials?.length > 0 ? (
                <ul className="portal-materials-list">
                  {lesson.materials.map((material) => (
                    <MaterialRow
                      key={material.id}
                      material={material}
                      onPreview={onPreviewMaterial}
                      getDownloadUrl={getDownloadUrl}
                    />
                  ))}
                </ul>
              ) : (
                <p className="empty-note">К этому уроку отдельные файлы не прикреплены.</p>
              )}
            </div>

            {course.materials?.length > 0 && (
              <div className="stack-xs">
                <strong>Общие материалы курса «{course.title}» ({course.materials.length})</strong>
                <ul className="portal-materials-list">
                  {course.materials.map((material) => (
                    <MaterialRow
                      key={`course-${course.id}-${material.id}`}
                      material={material}
                      onPreview={onPreviewMaterial}
                      getDownloadUrl={getDownloadUrl}
                    />
                  ))}
                </ul>
              </div>
            )}

            <div className="modal-actions">
              <button type="button" className="primary-button" onClick={onClose}>
                Закрыть
              </button>
            </div>
          </div>
        </div>
      </div>
    )
  }

  // kind === 'calendar'
  const calLesson = modalData.lesson
  const calMeta = LESSON_STATUS_META[calLesson.status] || LESSON_STATUS_META.SCHEDULED
  const topicEntries = (calLesson.topics || []).map((topic) => {
    const matched = lessonLookup.get(topic.id)
    const fallbackCourse = topic.courseId != null ? courseById.get(topic.courseId) : null
    return {
      topic,
      course: matched?.course || fallbackCourse || null,
      courseLesson: matched?.lesson || null,
    }
  })

  const uniqueCourseIds = []
  const relatedCourses = []
  for (const entry of topicEntries) {
    if (entry.course && !uniqueCourseIds.includes(entry.course.id)) {
      uniqueCourseIds.push(entry.course.id)
      relatedCourses.push(entry.course)
    }
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal modal-wide"
        role="dialog"
        aria-modal="true"
        aria-labelledby="student-lesson-modal-title"
        onClick={(event) => event.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <div className="modal-title-row">
              <h2 id="student-lesson-modal-title">
                {formatFullDate(calLesson.startAt)} · {formatTimeRange(calLesson.startAt, calLesson.endAt)}
              </h2>
              <span className={`badge ${calMeta.badgeClass}`}>{calMeta.label}</span>
            </div>
            <p className="modal-sub">
              Репетитор: {tutorEmail} · Ученик: {studentName}
            </p>
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">
            ×
          </button>
        </div>

        <div className="modal-body">
          {topicEntries.length === 0 ? (
            <div className="portal-detail-box">
              <strong>Темы занятия</strong>
              <span className="empty-note">
                На это занятие темы и файлы курса пока не назначены.
              </span>
            </div>
          ) : (
            <div className="stack-sm">
              <strong>Темы и материалы на этом занятии ({topicEntries.length})</strong>
              {topicEntries.map(({ topic, course, courseLesson }) => (
                <div key={topic.id} className="portal-lesson-topic-card">
                  <div className="curriculum-title-row">
                    {(course?.title || topic.courseTitle) && (
                      <span className="meta-chip">{course?.title || topic.courseTitle}</span>
                    )}
                    <strong className={topic.completed ? 'topic-done' : ''}>
                      {courseLesson ? `#${courseLesson.position + 1} ` : ''}
                      {topic.title}
                    </strong>
                    {topic.completed && <span className="topic-flag">Пройдена</span>}
                  </div>
                  {courseLesson?.description && (
                    <p className="portal-description-text">{courseLesson.description}</p>
                  )}
                  {courseLesson?.materials?.length > 0 ? (
                    <ul className="portal-materials-list">
                      {courseLesson.materials.map((material) => (
                        <MaterialRow
                          key={`lesson-${topic.id}-${material.id}`}
                          material={material}
                          onPreview={onPreviewMaterial}
                          getDownloadUrl={getDownloadUrl}
                        />
                      ))}
                    </ul>
                  ) : (
                    <span className="empty-note">Файлы к этой теме не прикреплены.</span>
                  )}
                </div>
              ))}
            </div>
          )}

          {relatedCourses.some((c) => c.materials?.length > 0) && (
            <div className="stack-sm">
              <strong>Материалы курса</strong>
              {relatedCourses
                .filter((c) => c.materials?.length > 0)
                .map((course) => (
                  <div key={`rel-course-${course.id}`} className="stack-xs">
                    <span className="empty-note">Курс «{course.title}»</span>
                    <ul className="portal-materials-list">
                      {course.materials.map((material) => (
                        <MaterialRow
                          key={`cal-course-${course.id}-${material.id}`}
                          material={material}
                          onPreview={onPreviewMaterial}
                          getDownloadUrl={getDownloadUrl}
                        />
                      ))}
                    </ul>
                  </div>
                ))}
            </div>
          )}

          <div className="modal-actions">
            <button type="button" className="primary-button" onClick={onClose}>
              Закрыть
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
