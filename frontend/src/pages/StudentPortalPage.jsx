import { useCallback, useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import FullCalendar from '@fullcalendar/react'
import timeGridPlugin from '@fullcalendar/timegrid'
import ruLocale from '@fullcalendar/core/locales/ru'
import {
  fetchPortalMaterialBlob,
  fetchStudentPortal,
  getPortalMaterialFileUrl,
} from '../api/client'
import Icon from '../components/Icon'
import MaterialPreviewModal from '../components/MaterialPreviewModal'
import StudentLessonModal from '../components/StudentLessonModal'
import {
  LESSON_STATUS_META,
  formatBytes,
  formatShortDateTime,
  formatTimeRange,
} from '../utils/dateTime'

function renderPortalEventContent(arg) {
  const { topics, status } = arg.event.extendedProps
  const statusMeta = LESSON_STATUS_META[status] || LESSON_STATUS_META.SCHEDULED
  const topicText = (topics || [])
    .map((t) => (t.courseTitle ? `${t.courseTitle}: ${t.title}` : t.title))
    .join('; ')
  const title = [formatTimeRange(arg.event.start, arg.event.end), statusMeta.label, topicText]
    .filter(Boolean).join(' — ')

  return (
    <div className="fc-custom-lesson" title={title}>
      <div className="fc-lesson-head">
        <span className="fc-lesson-name">{topicText || 'Занятие'}</span>
      </div>
    </div>
  )
}

export default function StudentPortalPage() {
  const { token } = useParams()
  return <StudentPortal key={token} token={token} />
}

function StudentPortal({ token }) {
  const [portal, setPortal] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [selectedCourseId, setSelectedCourseId] = useState('all')
  const [lessonModalData, setLessonModalData] = useState(null)
  const [previewMaterial, setPreviewMaterial] = useState(null)
  const [range, setRange] = useState(null)

  useEffect(() => {
    let active = true
    fetchStudentPortal(token, range || {})
      .then((data) => {
        if (active) {
          setPortal(data)
          setError('')
        }
      })
      .catch((requestError) => {
        if (!active) return
        if (requestError.status === 404) setPortal(null)
        setError(requestError.message || 'Не удалось загрузить кабинет ученика')
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => { active = false }
  }, [token, range])

  const handleDatesSet = useCallback(({ start, end }) => {
    const from = start.toISOString()
    const to = end.toISOString()
    setRange((current) => current?.from === from && current?.to === to ? current : { from, to })
  }, [])

  const fetchBlob = useCallback((id) => fetchPortalMaterialBlob(id, token), [token])
  const getDownloadUrl = useCallback((id) => getPortalMaterialFileUrl(id, token, true), [token])

  const courses = portal?.courses || []
  const lessons = portal?.lessons || []
  const studentDisplayName = portal?.studentName

  const visibleCourses =
    selectedCourseId === 'all'
      ? courses
      : courses.filter((c) => String(c.id) === String(selectedCourseId))

  const events = lessons.map((lesson) => {
    const meta = LESSON_STATUS_META[lesson.status] || LESSON_STATUS_META.SCHEDULED
    return {
      id: String(lesson.id),
      start: lesson.startAt,
      end: lesson.endAt,
      classNames: ['fc-lesson-event', meta.eventClass],
      extendedProps: lesson,
    }
  })

  return (
    <div className="app">
      <header className="topbar">
        <div className="topbar-left">
          <div className="brand">
            <span className="brand-mark" aria-hidden="true" />
            <div>
              <strong>
                {studentDisplayName ? `Кабинет ученика · ${studentDisplayName}` : 'Кабинет ученика'}
              </strong>
              <span className="brand-sub">Расписание, уроки и учебные материалы</span>
            </div>
          </div>
        </div>
        {portal && <div className="topbar-meta"><span className="pill">{portal.tutorEmail}</span></div>}
      </header>

      <main className="page-container">
        {error && <p className="alert">{error}</p>}

        {loading && <p className="empty-note">Загружаю кабинет…</p>}

        {portal && (
          <>
            <section className="card calendar-shell portal-calendar-shell">
              <div className="section-head">
                <h2>Моё расписание</h2>
                <span className="empty-note">Нажмите на занятие, чтобы открыть темы и материалы</span>
              </div>

              <FullCalendar
                plugins={[timeGridPlugin]}
                initialView="timeGridWeek"
                locale={ruLocale}
                firstDay={1}
                allDaySlot={false}
                slotMinTime="08:00:00"
                slotMaxTime="23:00:00"
                slotDuration="00:30:00"
                height="auto"
                expandRows
                nowIndicator
                selectable={false}
                editable={false}
                headerToolbar={{
                  left: 'prev,next today',
                  center: 'title',
                  right: '',
                }}
                events={events}
                eventContent={renderPortalEventContent}
                datesSet={handleDatesSet}
                eventClick={(info) =>
                  setLessonModalData({ kind: 'calendar', lesson: info.event.extendedProps })
                }
              />
            </section>

            <section className="card stack-sm">
              <div className="section-head">
                <h2>Курсы и учебные материалы ({courses.length})</h2>
                {courses.length > 1 && (
                  <select
                    value={selectedCourseId}
                    onChange={(event) => setSelectedCourseId(event.target.value)}
                    aria-label="Фильтр по курсу"
                    className="portal-course-filter"
                  >
                    <option value="all">Все курсы ({courses.length})</option>
                    {courses.map((course) => (
                      <option key={course.id} value={course.id}>
                        {course.title}
                      </option>
                    ))}
                  </select>
                )}
              </div>

              {visibleCourses.length === 0 ? (
                <p className="empty-note">Курсов пока нет.</p>
              ) : (
                <div className="stack-lg">
                  {visibleCourses.map((course) => (
                    <article key={course.id} className="portal-course-card">
                      <div className="section-head">
                        <div>
                          <h3>{course.title}</h3>
                          {course.description && <p className="card-hint">{course.description}</p>}
                        </div>
                      </div>

                      {course.materials?.length > 0 && (
                        <div className="lesson-materials">
                          <div className="lesson-materials-head">
                            <strong>Общие файлы курса ({course.materials.length})</strong>
                          </div>
                          <ul className="lesson-materials-list">
                            {course.materials.map((material) => (
                              <li key={material.id} className="lesson-material-row">
                                <button
                                  type="button"
                                  className="material-link-btn"
                                  onClick={() => setPreviewMaterial(material)}
                                  title={material.previewable ? 'Открыть просмотр' : 'Информация о файле'}
                                >
                                  <Icon name="file" size={14} />
                                  <span>{material.originalName}</span>
                                  <span className="empty-note">{formatBytes(material.sizeBytes)}</span>
                                </button>
                                <a
                                  href={getDownloadUrl(material.id)}
                                  download={material.originalName}
                                  className="ghost-button link-button portal-download-link"
                                >
                                  Скачать
                                </a>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}

                      {course.lessons?.length > 0 ? (
                        <ul className="curriculum-list">
                          {course.lessons.map((lesson, index) => (
                            <li
                              key={lesson.id}
                              className="curriculum-row portal-lesson-clickable"
                              role="button"
                              tabIndex={0}
                              onClick={() =>
                                setLessonModalData({ kind: 'course-lesson', course, lesson })
                              }
                              onKeyDown={(event) => {
                                if (event.key === 'Enter' || event.key === ' ') {
                                  event.preventDefault()
                                  setLessonModalData({ kind: 'course-lesson', course, lesson })
                                }
                              }}
                            >
                              <div className="curriculum-main">
                                <span className="topic-pos">#{index + 1}</span>
                                <div className="curriculum-body">
                                  <div className="curriculum-title-row">
                                    <strong className={lesson.completed ? 'topic-done' : ''}>
                                      {lesson.title}
                                    </strong>
                                    {lesson.completed && <span className="topic-flag">Пройден</span>}
                                    {lesson.materials?.length > 0 && (
                                      <span className="meta-chip">
                                        Файлов: {lesson.materials.length}
                                      </span>
                                    )}
                                  </div>
                                  {lesson.description && (
                                    <p className="curriculum-desc">{lesson.description}</p>
                                  )}
                                </div>
                                <span className="portal-open-hint">Подробнее →</span>
                              </div>

                              {lesson.assignedLesson && (
                                <div className="curriculum-assign">
                                  <span
                                    className={
                                      lesson.completed || lesson.assignedLesson.status === 'COMPLETED'
                                        ? 'assigned-badge'
                                        : lesson.assignedLesson.status === 'CANCELLED'
                                          ? 'assigned-badge assigned-badge-muted'
                                          : 'assigned-badge assigned-badge-planned'
                                    }
                                  >
                                    Занятие: {formatShortDateTime(lesson.assignedLesson.startAt, lesson.assignedLesson.endAt)}
                                  </span>
                                </div>
                              )}

                              {lesson.materials?.length > 0 && (
                                <ul
                                  className="lesson-materials-list"
                                  onClick={(event) => event.stopPropagation()}
                                >
                                  {lesson.materials.map((material) => (
                                    <li key={material.id} className="lesson-material-row">
                                      <button
                                        type="button"
                                        className="material-link-btn"
                                        onClick={() => setPreviewMaterial(material)}
                                      >
                                        <Icon name="file" size={14} />
                                        <span>{material.originalName}</span>
                                        <span className="empty-note">{formatBytes(material.sizeBytes)}</span>
                                      </button>
                                      <a
                                        href={getDownloadUrl(material.id)}
                                        download={material.originalName}
                                        className="ghost-button link-button portal-download-link"
                                      >
                                        Скачать
                                      </a>
                                    </li>
                                  ))}
                                </ul>
                              )}
                            </li>
                          ))}
                        </ul>
                      ) : (
                        <p className="empty-note">Уроков в этом курсе пока нет.</p>
                      )}
                    </article>
                  ))}
                </div>
              )}
            </section>
          </>
        )}
      </main>

      <StudentLessonModal
        modalData={portal ? lessonModalData : null}
        courses={courses}
        tutorEmail={portal?.tutorEmail}
        studentName={studentDisplayName}
        onClose={() => setLessonModalData(null)}
        onPreviewMaterial={(material) => setPreviewMaterial(material)}
        getDownloadUrl={getDownloadUrl}
      />

      <MaterialPreviewModal
        material={portal ? previewMaterial : null}
        onClose={() => setPreviewMaterial(null)}
        fetchBlob={fetchBlob}
        getDownloadUrl={getDownloadUrl}
      />
    </div>
  )
}
