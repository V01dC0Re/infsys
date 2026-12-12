import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  assignLessonTopics,
  cancelLesson,
  completeLesson,
  fetchStudentCurriculum,
  findSlots,
  rescheduleLesson,
} from '../api/client'
import {
  buildIsoInterval,
  diffMinutes,
  formatFullDate,
  formatTimeRange,
  getLocalDayRangeIso,
  LESSON_STATUS_META,
  TOPIC_PRIORITY_META,
  toLocalDateInput,
  toLocalTimeInput,
} from '../utils/dateTime'

export default function LessonDetailsModal({
  lesson,
  onClose,
  onUpdated,
  onRefreshRequested,
}) {
  const [mode, setMode] = useState('view') // 'view' | 'reschedule' | 'confirm-cancel' | 'topics'
  const [date, setDate] = useState('')
  const [time, setTime] = useState('')
  const [duration, setDuration] = useState(60)
  const [daySlots, setDaySlots] = useState([])
  const [loadingSlots, setLoadingSlots] = useState(false)

  const [plans, setPlans] = useState([])
  const [loadingPlans, setLoadingPlans] = useState(false)
  const [selectedPlanId, setSelectedPlanId] = useState('')
  const [selectedItemIds, setSelectedItemIds] = useState([])

  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!lesson) return
    setMode('view')
    setDate(toLocalDateInput(lesson.startAt))
    setTime(toLocalTimeInput(lesson.startAt))
    setDuration(Math.max(15, diffMinutes(lesson.startAt, lesson.endAt)))
    setDaySlots([])
    setPlans([])
    setSelectedPlanId('')
    setSelectedItemIds((lesson.topics || []).map((t) => t.id))
    setError(null)
    setSubmitting(false)
  }, [lesson])

  useEffect(() => {
    if (!lesson || mode !== 'reschedule' || !date || duration <= 0) {
      return
    }
    let cancelled = false
    setLoadingSlots(true)
    const { from, to } = getLocalDayRangeIso(date)
    findSlots({
      from,
      to,
      durationMinutes: duration,
      excludeLessonId: lesson.id,
    })
      .then((res) => {
        if (!cancelled) setDaySlots(res.slots || [])
      })
      .catch(() => {
        if (!cancelled) setDaySlots([])
      })
      .finally(() => {
        if (!cancelled) setLoadingSlots(false)
      })
    return () => {
      cancelled = true
    }
  }, [lesson, mode, date, duration])

  useEffect(() => {
    if (!lesson || mode !== 'topics') {
      return
    }
    let cancelled = false
    setLoadingPlans(true)
    fetchStudentCurriculum(lesson.studentId)
      .then((res) => {
        if (cancelled) return
        const loadedPlans = res.courses || []
        setPlans(loadedPlans)
        const currentTopicIds = (lesson.topics || []).map((t) => t.id)
        setSelectedItemIds(currentTopicIds)
        const matchingPlan = loadedPlans.find((plan) =>
           (plan.lessons || []).some((lesson) => currentTopicIds.includes(lesson.id)),
        )
        const initialPlan = matchingPlan || loadedPlans[0]
        setSelectedPlanId(initialPlan ? String(initialPlan.id) : '')
      })
      .catch((requestError) => {
        if (!cancelled) setError(requestError)
      })
      .finally(() => {
        if (!cancelled) setLoadingPlans(false)
      })
    return () => {
      cancelled = true
    }
  }, [lesson, mode])

  if (!lesson) {
    return null
  }

  const meta = LESSON_STATUS_META[lesson.status] || LESSON_STATUS_META.SCHEDULED
  const isMutable = lesson.status === 'SCHEDULED' || lesson.status === 'RESCHEDULED'
  const topics = lesson.topics || []
  const newInterval = buildIsoInterval(date, time, duration)
  const activePlan = plans.find((plan) => String(plan.id) === String(selectedPlanId)) || null

  const handleComplete = async () => {
    setSubmitting(true)
    setError(null)
    try {
      await completeLesson(lesson.id, { version: lesson.version })
      onUpdated()
    } catch (requestError) {
      setError(requestError)
    } finally {
      setSubmitting(false)
    }
  }

  const handleCancel = async () => {
    setSubmitting(true)
    setError(null)
    try {
      await cancelLesson(lesson.id, { version: lesson.version })
      onUpdated()
    } catch (requestError) {
      setError(requestError)
    } finally {
      setSubmitting(false)
    }
  }

  const handleReschedule = async (event) => {
    event.preventDefault()
    if (!newInterval || duration <= 0) {
      setError({ message: 'Укажите корректные дату, время и длительность' })
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      await rescheduleLesson(lesson.id, {
        version: lesson.version,
        startAt: newInterval.startAt,
        endAt: newInterval.endAt,
      })
      onUpdated()
    } catch (requestError) {
      setError(requestError)
    } finally {
      setSubmitting(false)
    }
  }

  const toggleTopicSelection = (itemId) => {
    setSelectedItemIds((prev) => {
      if (prev.includes(itemId)) {
        return prev.filter((id) => id !== itemId)
      }
      if (prev.length >= 2) {
        return [prev[1], itemId]
      }
      return [...prev, itemId]
    })
  }

  const handleSaveTopics = async () => {
    setSubmitting(true)
    setError(null)
    try {
      await assignLessonTopics(lesson.id, selectedItemIds)
      onUpdated()
    } catch (requestError) {
      setError(requestError)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="lesson-details-title"
        onClick={(event) => event.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <div className="badge-row">
              <span className={`status-badge ${meta.badgeClass}`}>{meta.label}</span>
              <span className="version-tag">v{lesson.version}</span>
            </div>
            <h2 id="lesson-details-title">{lesson.studentName}</h2>
            <p className="modal-sub">
              {formatFullDate(lesson.startAt)} · {formatTimeRange(lesson.startAt, lesson.endAt)}
            </p>
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">
            ×
          </button>
        </div>

        <div className="modal-body">
          {error && (
            <div className="alert modal-alert">
              <span>{error.message}</span>
              {error.status === 409 && (
                <button
                  type="button"
                  className="ghost-button alert-action"
                  onClick={() => {
                    onRefreshRequested()
                    onClose()
                  }}
                >
                  Обновить календарь
                </button>
              )}
            </div>
          )}

          <div className="lesson-links-row">
            {lesson.studentBoardUrl ? (
              <a
                href={lesson.studentBoardUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="ghost-button link-button"
              >
                Открыть доску ученика ↗
              </a>
            ) : (
              <span className="empty-note">Внешняя доска не привязана</span>
            )}
            <Link to={`/students/${lesson.studentId}`} className="inline-link" onClick={onClose}>
              Профиль и курс ученика →
            </Link>
          </div>

          <div className="topics-section">
            <div className="section-head">
              <h3>Уроки занятия</h3>
              {isMutable && mode !== 'topics' && (
                <button
                  type="button"
                  className="text-button"
                  onClick={() => {
                    setError(null)
                    setMode('topics')
                  }}
                >
                  {topics.length > 0 ? 'Изменить уроки' : '+ Назначить уроки'}
                </button>
              )}
            </div>

            {mode !== 'topics' && (
              <>
                {topics.length === 0 ? (
                  <p className="empty-note">Уроки курса не привязаны к занятию.</p>
                ) : (
                  <ul className="topic-list">
                    {topics.map((topic, index) => (
                      <li key={topic.id} className="topic-item">
                        <span className="topic-pos">#{index + 1}</span>
                        <span className={topic.completed ? 'topic-title topic-done' : 'topic-title'}>
                          {topic.title}
                        </span>
                        {topic.completed && <span className="topic-flag">Завершена</span>}
                      </li>
                    ))}
                  </ul>
                )}
              </>
            )}

            {mode === 'topics' && (
              <div className="reschedule-panel">
                {loadingPlans ? (
                  <p className="empty-note">Загружаю курсы…</p>
                ) : plans.length === 0 ? (
                  <div className="stack-sm">
                    <p className="empty-note">
                      У ученика пока нет учебного плана. Создайте его в разделе «Ученики и планы».
                    </p>
                    <Link to={`/students/${lesson.studentId}`} className="ghost-button link-button" onClick={onClose}>
                      Перейти к созданию курса
                    </Link>
                  </div>
                ) : (
                  <>
                    <label className="field">
                      <span>Курс (выберите до 2 уроков для спаренного занятия)</span>
                      <select
                        value={selectedPlanId}
                        onChange={(event) => {
                          setSelectedPlanId(event.target.value)
                          setSelectedItemIds([])
                        }}
                        disabled={submitting}
                      >
                        {plans.map((plan) => (
                          <option key={plan.id} value={plan.id}>
                            {plan.title}
                          </option>
                        ))}
                      </select>
                    </label>

                    {activePlan && activePlan.lessons.length === 0 && (
                      <p className="empty-note">В этом курсе пока нет уроков.</p>
                    )}

                    {activePlan && activePlan.lessons.length > 0 && (
                      <div className="picker-list">
                        {activePlan.lessons.map((item) => {
                          const checked = selectedItemIds.includes(item.id)
                          const priorityMeta = TOPIC_PRIORITY_META[item.priority] || TOPIC_PRIORITY_META.STANDARD
                          const assignedElsewhere = item.lessonId && item.lessonId !== lesson.id
                          return (
                            <label key={item.id} className={checked ? 'picker-item picker-active' : 'picker-item'}>
                              <input
                                type="checkbox"
                                checked={checked}
                                onChange={() => toggleTopicSelection(item.id)}
                                disabled={submitting}
                              />
                              <span className="picker-body">
                                <span className={item.completed ? 'topic-done' : ''}>{item.title}</span>
                                <span className="picker-meta">
                                  <span className={`priority-pill ${priorityMeta.badgeClass}`}>
                                    {priorityMeta.label}
                                  </span>
                                  {assignedElsewhere && <span className="empty-note">занята в другом уроке</span>}
                                </span>
                              </span>
                            </label>
                          )
                        })}
                      </div>
                    )}

                    <div className="modal-actions">
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => setMode('view')}
                        disabled={submitting}
                      >
                        Отмена
                      </button>
                      {selectedItemIds.length > 0 && (
                        <button
                          type="button"
                          className="ghost-button"
                          onClick={() => setSelectedItemIds([])}
                          disabled={submitting}
                        >
                          Снять все
                        </button>
                      )}
                      <button
                        type="button"
                        className="primary-button"
                        onClick={handleSaveTopics}
                        disabled={submitting}
                      >
                        {submitting ? 'Сохраняю…' : 'Сохранить уроки'}
                      </button>
                    </div>
                  </>
                )}
              </div>
            )}
          </div>

          {mode === 'view' && isMutable && (
            <div className="modal-actions modal-actions-spread">
              <button
                type="button"
                className="danger-ghost-button"
                onClick={() => {
                  setError(null)
                  setMode('confirm-cancel')
                }}
                disabled={submitting}
              >
                Отменить урок
              </button>
              <div className="action-group">
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => {
                    setError(null)
                    setMode('reschedule')
                  }}
                  disabled={submitting}
                >
                  Перенести
                </button>
                <button
                  type="button"
                  className="primary-button"
                  onClick={handleComplete}
                  disabled={submitting}
                >
                  {submitting ? 'Сохраняю…' : 'Проведено'}
                </button>
              </div>
            </div>
          )}

          {mode === 'confirm-cancel' && isMutable && (
            <div className="confirm-panel">
              <p>
                Отменить занятие? Незавершённые темы этого урока автоматически сдвинутся
                на следующее запланированное занятие ученика.
              </p>
              <div className="modal-actions">
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => setMode('view')}
                  disabled={submitting}
                >
                  Назад
                </button>
                <button
                  type="button"
                  className="danger-button"
                  onClick={handleCancel}
                  disabled={submitting}
                >
                  {submitting ? 'Отменяю…' : 'Подтвердить отмену'}
                </button>
              </div>
            </div>
          )}

          {mode === 'reschedule' && isMutable && (
            <form className="reschedule-panel" onSubmit={handleReschedule}>
              <h3>Перенос занятия</h3>
              <div className="field-row">
                <label className="field">
                  <span>Новая дата</span>
                  <input
                    type="date"
                    value={date}
                    onChange={(event) => setDate(event.target.value)}
                    disabled={submitting}
                    required
                  />
                </label>
                <label className="field">
                  <span>Время начала</span>
                  <input
                    type="time"
                    value={time}
                    onChange={(event) => setTime(event.target.value)}
                    disabled={submitting}
                    required
                  />
                </label>
                <label className="field">
                  <span>Длит., мин</span>
                  <input
                    type="number"
                    min="15"
                    max="360"
                    step="5"
                    value={duration}
                    onChange={(event) => setDuration(Math.max(5, Number(event.target.value) || 5))}
                    disabled={submitting}
                    required
                  />
                </label>
              </div>

              <div className="quick-slots">
                <span className="quick-slots-label">
                  {loadingSlots ? 'Подбираю свободные окна…' : 'Свободные окна на выбранный день:'}
                </span>
                {!loadingSlots && daySlots.length === 0 && (
                  <span className="empty-note">Нет подходящих окон на этот день.</span>
                )}
                {!loadingSlots && daySlots.length > 0 && (
                  <div className="chips">
                    {daySlots.map((slot) => (
                      <button
                        key={slot.startAt}
                        type="button"
                        className="chip"
                        onClick={() => setTime(toLocalTimeInput(slot.startAt))}
                        disabled={submitting}
                      >
                        {formatTimeRange(slot.startAt, slot.endAt)}
                      </button>
                    ))}
                  </div>
                )}
              </div>

              {newInterval && (
                <p className="interval-preview">
                  Новый слот: <strong>{formatTimeRange(newInterval.startDate, newInterval.endDate)}</strong>
                </p>
              )}

              <div className="modal-actions">
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => setMode('view')}
                  disabled={submitting}
                >
                  Назад
                </button>
                <button type="submit" className="primary-button" disabled={submitting}>
                  {submitting ? 'Переношу…' : 'Сохранить перенос'}
                </button>
              </div>
            </form>
          )}
        </div>
      </div>
    </div>
  )
}
