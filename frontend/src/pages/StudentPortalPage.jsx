import { useCallback, useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import FullCalendar from '@fullcalendar/react'
import timeGridPlugin from '@fullcalendar/timegrid'
import ruLocale from '@fullcalendar/core/locales/ru'
import {
  attachToStudentPortal,
  detachPortalProfile,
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
  const { tutorEmail, topics, status } = arg.event.extendedProps
  const statusMeta = LESSON_STATUS_META[status] || LESSON_STATUS_META.SCHEDULED
  const topicText = (topics || [])
    .map((t) => (t.courseTitle ? `${t.courseTitle}: ${t.title}` : t.title))
    .join('; ')
  const titleParts = [
    formatTimeRange(arg.event.start, arg.event.end),
    statusMeta.label,
    tutorEmail,
    topicText,
  ].filter(Boolean)

  return (
    <div className="fc-custom-lesson" title={titleParts.join(' — ')}>
      <div className="fc-lesson-head">
        <span className="fc-lesson-name">{topicText || tutorEmail}</span>
      </div>
      <div className="fc-lesson-text">
        <span>{tutorEmail}</span>
      </div>
    </div>
  )
}

export default function StudentPortalPage() {
  const { token, portalToken: routePortalToken } = useParams()

  const [portal, setPortal] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [linkInput, setLinkInput] = useState('')
  const [selectedCourseId, setSelectedCourseId] = useState('all')
  const [lessonModalData, setLessonModalData] = useState(null)
  const [previewMaterial, setPreviewMaterial] = useState(null)
  const [copiedMerged, setCopiedMerged] = useState(false)
  const [range, setRange] = useState(null)

  const loadInitialPortal = useCallback(async (activeRange) => {
    setLoading(true)
    setError('')
    try {
      const params = activeRange
        ? { from: activeRange.from, to: activeRange.to }
        : {}
      const data = token
        ? await attachToStudentPortal({ tokenOrUrl: token, strictMerge: false, ...params })
        : await fetchStudentPortal({
            portalToken: routePortalToken || undefined,
            ...params,
          })
      setPortal(data)
    } catch (requestError) {
      setError(requestError.message || 'Не удалось загрузить кабинет ученика')
    } finally {
      setLoading(false)
    }
  }, [token, routePortalToken])

  useEffect(() => {
    loadInitialPortal(null)
  }, [loadInitialPortal])

  const reloadPortalRange = useCallback(
    async (nextRange) => {
      if (!portal?.portalToken) return
      try {
        const data = await fetchStudentPortal({
          portalToken: routePortalToken || portal.portalToken,
          from: nextRange.from,
          to: nextRange.to,
        })
        setPortal(data)
      } catch (requestError) {
        setError(requestError.message || 'Не удалось обновить расписание')
      }
    },
    [portal?.portalToken, routePortalToken],
  )

  const handleDatesSet = useCallback(
    (dateInfo) => {
      const next = {
        from: dateInfo.start.toISOString(),
        to: dateInfo.end.toISOString(),
      }
      setRange(next)
      if (portal?.portalToken) {
        reloadPortalRange(next)
      }
    },
    [portal?.portalToken, reloadPortalRange],
  )

  const handleAttachExtra = async (event) => {
    event.preventDefault()
    if (!linkInput.trim()) return
    setBusy(true)
    setError('')
    try {
      const updated = await attachToStudentPortal({
        tokenOrUrl: linkInput.trim(),
        portalToken: routePortalToken || portal?.portalToken,
        strictMerge: true,
        ...(range || {}),
      })
      setPortal(updated)
      setLinkInput('')
    } catch (requestError) {
      setError(requestError.message || 'Ссылка недействительна')
    } finally {
      setBusy(false)
    }
  }

  const handleDetachProfile = async (studentId) => {
    if (!portal?.portalToken) return
    setBusy(true)
    setError('')
    try {
      const updated = await detachPortalProfile(studentId, {
        portalToken: routePortalToken || portal.portalToken,
      })
      setPortal(updated)
      setLessonModalData(null)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setBusy(false)
    }
  }

  const handleCopyMergedLink = async () => {
    if (!portal?.portalToken) return
    const mergedUrl = `${window.location.origin}/portal/${portal.portalToken}`
    try {
      await navigator.clipboard?.writeText(mergedUrl)
      setCopiedMerged(true)
      window.setTimeout(() => setCopiedMerged(false), 2000)
    } catch {
      setCopiedMerged(false)
    }
  }

  const fetchBlob = useCallback(
    (materialId) => fetchPortalMaterialBlob(materialId, routePortalToken || portal?.portalToken),
    [routePortalToken, portal?.portalToken],
  )

  const getDownloadUrl = useCallback(
    (materialId) =>
      getPortalMaterialFileUrl(materialId, routePortalToken || portal?.portalToken, true),
    [routePortalToken, portal?.portalToken],
  )

  const profiles = portal?.profiles || []
  const courses = portal?.courses || []
  const lessons = portal?.lessons || []
  const studentDisplayName = profiles[0]?.studentName || ''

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
        {portal?.portalToken && (
          <div className="topbar-meta">
            <button
              type="button"
              className="ghost-button"
              onClick={handleCopyMergedLink}
            >
              {copiedMerged ? 'Ссылка кабинета скопирована' : 'Скопировать общую ссылку'}
            </button>
          </div>
        )}
      </header>

      <main className="page-container">
        {error && <p className="alert">{error}</p>}

        <section className="card stack-sm">
          <div className="portal-connect-row">
            <div className="stack-xs">
              <h2>Подключённые репетиторы ({profiles.length})</h2>
              {profiles.length === 0 ? (
                <p className="empty-note">
                  {loading
                    ? 'Загружаю доступ…'
                    : 'Нет активных ссылок. Вставьте ссылку от репетитора ниже.'}
                </p>
              ) : (
                <div className="chips">
                  {profiles.map((profile) => (
                    <span key={profile.studentId} className="portal-profile-chip">
                      <span>{profile.tutorEmail}</span>
                      <button
                        type="button"
                        className="portal-chip-remove"
                        onClick={() => handleDetachProfile(profile.studentId)}
                        disabled={busy}
                        aria-label={`Отвязать репетитора ${profile.tutorEmail}`}
                        title={`Убрать курсы репетитора ${profile.tutorEmail} из этого окна`}
                      >
                        ×
                      </button>
                    </span>
                  ))}
                </div>
              )}
            </div>

            <form className="portal-attach-form" onSubmit={handleAttachExtra}>
              <input
                type="text"
                placeholder="Ссылка другого репетитора для этого ученика…"
                value={linkInput}
                onChange={(event) => setLinkInput(event.target.value)}
                disabled={busy}
                aria-label="Ссылка или код от репетитора"
              />
              <button type="submit" className="primary-button" disabled={busy || !linkInput.trim()}>
                Добавить
              </button>
            </form>
          </div>
        </section>

        {profiles.length > 0 && (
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
                        {course.title} ({course.tutorEmail})
                      </option>
                    ))}
                  </select>
                )}
              </div>

              {visibleCourses.length === 0 ? (
                <p className="empty-note">По подключённым профилям пока нет курсов.</p>
              ) : (
                <div className="stack-lg">
                  {visibleCourses.map((course) => (
                    <article key={course.id} className="portal-course-card">
                      <div className="section-head">
                        <div>
                          <div className="curriculum-title-row">
                            <h3>{course.title}</h3>
                            <span className="meta-chip">{course.tutorEmail}</span>
                          </div>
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
        modalData={lessonModalData}
        courses={courses}
        onClose={() => setLessonModalData(null)}
        onPreviewMaterial={(material) => setPreviewMaterial(material)}
        getDownloadUrl={getDownloadUrl}
      />

      <MaterialPreviewModal
        material={previewMaterial}
        onClose={() => setPreviewMaterial(null)}
        fetchBlob={fetchBlob}
        getDownloadUrl={getDownloadUrl}
      />
    </div>
  )
}
