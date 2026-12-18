import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import {
  assignLessonTopics,
  cancelLesson,
  completeLesson,
  fetchStudentCurriculum,
  findSlots,
  rescheduleLesson,
  swapLessons,
} from '../api/client'
import {
  buildIsoInterval,
  diffMinutes,
  formatFullDate,
  formatShortDateTime,
  formatTimeRange,
  getLocalDayRangeIso,
  LESSON_STATUS_META,
  toLocalDateInput,
  toLocalTimeInput,
} from '../utils/dateTime'

export default function LessonDetailsModal({
  lesson,
  onClose,
  onUpdated,
  onRefreshRequested,
}) {
  const [mode, setMode] = useState('view') // 'view' | 'reschedule' | 'confirm-cancel' | 'topics' | 'swap'
  const [date, setDate] = useState('')
  const [time, setTime] = useState('')
  const [duration, setDuration] = useState(60)
  const [daySlots, setDaySlots] = useState([])
  const [loadingSlots, setLoadingSlots] = useState(false)

  const [plans, setPlans] = useState([])
  const [loadingPlans, setLoadingPlans] = useState(false)
  const [selectedPlanId, setSelectedPlanId] = useState('all')
  const [selectedItemIds, setSelectedItemIds] = useState([])

  const [swapCandidates, setSwapCandidates] = useState([])
  const [loadingSwap, setLoadingSwap] = useState(false)
  const [swapTargetId, setSwapTargetId] = useState('')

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
    setSelectedPlanId('all')
    setSelectedItemIds((lesson.topics || []).map((t) => t.id))
    setSwapCandidates([])
    setSwapTargetId('')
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
        setSelectedPlanId('all')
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

  useEffect(() => {
    if (!lesson || mode !== 'swap') {
      return
    }
    let cancelled = false
    setLoadingSwap(true)
    fetchStudentCurriculum(lesson.studentId)
      .then((res) => {
        if (cancelled) return
        const others = (res.upcomingLessons || []).filter((item) => item.id !== lesson.id)
        setSwapCandidates(others)
        setSwapTargetId(others[0] ? String(others[0].id) : '')
      })
      .catch((requestError) => {
        if (!cancelled) setError(requestError)
      })
      .finally(() => {
        if (!cancelled) setLoadingSwap(false)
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
  const visiblePlans = selectedPlanId === 'all'
    ? plans
    : plans.filter((plan) => String(plan.id) === String(selectedPlanId))
  const lessonById = new Map()
  for (const plan of plans) {
    for (const item of plan.lessons || []) {
      lessonById.set(item.id, { ...item, courseTitle: plan.title })
    }
  }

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
      if (prev.length >= 10) {
        return prev
      }
      return [...prev, itemId]
    })
  }

  const moveSelectedTopic = (index, delta) => {
    setSelectedItemIds((prev) => {
      const nextIndex = index + delta
      if (nextIndex < 0 || nextIndex >= prev.length) return prev
      const copy = [...prev]
      const [moved] = copy.splice(index, 1)
      copy.splice(nextIndex, 0, moved)
      return copy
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

  const handleSwap = async (event) => {
    event.preventDefault()
    if (!swapTargetId) return
    const targetObj = swapCandidates.find((c) => String(c.id) === String(swapTargetId))
    setSubmitting(true)
    setError(null)
    try {
      await swapLessons(lesson.id, {
        targetLessonId: Number(swapTargetId),
        version: lesson.version,
        targetVersion: targetObj?.version ?? null,
      })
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
              {lesson.recurringRuleId != null && (
                <span className="version-tag">Повтор</span>
              )}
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
            <Link to={`/students/${lesson.studentId}`} className="inline-link" onClick={onClose}>
              Профиль и курс ученика →
            </Link>
            <Link to={`/lessons/${lesson.id}`} className="inline-link" onClick={onClose}>
              Рабочее место и доска →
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
                        {topic.courseTitle && (
                          <span className="meta-chip">{topic.courseTitle}</span>
                        )}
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
                    {selectedItemIds.length > 0 && (
                      <div className="selected-topics-box">
                        <span className="quick-slots-label">
                          Выбрано на это занятие ({selectedItemIds.length}) — порядок можно менять:
                        </span>
                        <ul className="topic-list">
                          {selectedItemIds.map((itemId, index) => {
                            const info = lessonById.get(itemId)
                            const locked = info?.completed && info?.lessonId === lesson.id
                            return (
                              <li key={itemId} className="topic-item">
                                <span className="topic-pos">#{index + 1}</span>
                                {info?.courseTitle && (
                                  <span className="meta-chip">{info.courseTitle}</span>
                                )}
                                <span className="topic-title">{info?.title || `Урок #${itemId}`}</span>
                                <div className="action-group">
                                  <button
                                    type="button"
                                    className="ghost-button rule-extend-btn"
                                    onClick={() => moveSelectedTopic(index, -1)}
                                    disabled={submitting || index === 0}
                                    title="Поднять выше"
                                  >
                                    ↑
                                  </button>
                                  <button
                                    type="button"
                                    className="ghost-button rule-extend-btn"
                                    onClick={() => moveSelectedTopic(index, 1)}
                                    disabled={submitting || index === selectedItemIds.length - 1}
                                    title="Опустить ниже"
                                  >
                                    ↓
                                  </button>
                                  {!locked && (
                                    <button
                                      type="button"
                                      className="ghost-button rule-extend-btn"
                                      onClick={() => toggleTopicSelection(itemId)}
                                      disabled={submitting}
                                      title="Убрать с занятия"
                                    >
                                      ×
                                    </button>
                                  )}
                                </div>
                              </li>
                            )
                          })}
                        </ul>
                      </div>
                    )}

                    <label className="field">
                      <span>Фильтр по курсу (можно объединять темы разных курсов)</span>
                      <select
                        value={selectedPlanId}
                        onChange={(event) => setSelectedPlanId(event.target.value)}
                        disabled={submitting}
                      >
                        <option value="all">Все курсы ученика ({plans.length})</option>
                        {plans.map((plan) => (
                          <option key={plan.id} value={plan.id}>
                            {plan.title}
                          </option>
                        ))}
                      </select>
                    </label>

                    <div className="picker-list">
                      {visiblePlans.flatMap((plan) =>
                        (plan.lessons || []).map((item) => {
                          const checked = selectedItemIds.includes(item.id)
                          const assignedElsewhere = item.lessonId && item.lessonId !== lesson.id
                          const locked = item.completed && item.lessonId === lesson.id
                          const isFutureUncompleted =
                            lesson.status !== 'COMPLETED' && new Date(lesson.endAt) > new Date()
                          const blockedDoneElsewhere =
                            item.completed && item.lessonId !== lesson.id && isFutureUncompleted
                          return (
                            <label key={item.id} className={checked ? 'picker-item picker-active' : 'picker-item'}>
                              <input
                                type="checkbox"
                                checked={checked}
                                onChange={() => toggleTopicSelection(item.id)}
                                disabled={submitting || locked || blockedDoneElsewhere}
                                title={
                                  locked
                                    ? 'Пройденный урок нельзя снять с занятия'
                                    : blockedDoneElsewhere
                                      ? 'Уже пройденную тему нельзя назначить на будущее занятие'
                                      : undefined
                                }
                              />
                              <span className="picker-body">
                                <span className={item.completed ? 'topic-done' : ''}>
                                  <span className="meta-chip">{plan.title}</span> {item.title}
                                </span>
                                {locked && <span className="empty-note">пройден — снять нельзя</span>}
                                {blockedDoneElsewhere && (
                                  <span className="empty-note">
                                    уже пройден — нельзя перенести на будущее занятие
                                  </span>
                                )}
                                {!blockedDoneElsewhere && assignedElsewhere && (
                                  <span className="empty-note">занята в другом уроке</span>
                                )}
                              </span>
                            </label>
                          )
                        }),
                      )}
                    </div>

                    <div className="modal-actions">
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => setMode('view')}
                        disabled={submitting}
                      >
                        Отмена
                      </button>
                      {selectedItemIds.length > 0 &&
                        !plans.some((plan) =>
                          (plan.lessons || []).some(
                            (item) => item.completed && item.lessonId === lesson.id && selectedItemIds.includes(item.id),
                          ),
                        ) && (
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
                    setMode('swap')
                  }}
                  disabled={submitting}
                  title="Поменять темы, материалы, чек-лист и доску местами с другим занятием ученика"
                >
                  ⇄ Поменять местами
                </button>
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
                  onClick={() => {
                    if (new Date(lesson.endAt) > new Date()) {
                      setError(null)
                      setMode('confirm-complete')
                    } else {
                      handleComplete()
                    }
                  }}
                  disabled={submitting}
                >
                  {submitting ? 'Сохраняю…' : 'Проведено'}
                </button>
              </div>
            </div>
          )}

          {mode === 'swap' && isMutable && (
            <form className="reschedule-panel" onSubmit={handleSwap}>
              <h3>Поменять местами с другим занятием</h3>
              <p className="empty-note">
                Время обоих занятий останется прежним, а темы, материалы (включая материалы уроков курса),
                чек-лист подготовки и доска поменяются местами.
              </p>
              {loadingSwap ? (
                <p className="empty-note">Ищу занятия ученика…</p>
              ) : swapCandidates.length === 0 ? (
                <p className="empty-note">У ученика нет других предстоящих занятий для обмена.</p>
              ) : (
                <label className="field">
                  <span>С каким занятием обменять</span>
                  <select
                    value={swapTargetId}
                    onChange={(event) => setSwapTargetId(event.target.value)}
                    disabled={submitting}
                  >
                    {swapCandidates.map((candidate) => {
                      const topicsLabel = (candidate.topics || [])
                        .map((t) => (t.courseTitle ? `${t.courseTitle}: ${t.title}` : t.title))
                        .join(', ')
                      return (
                        <option key={candidate.id} value={candidate.id}>
                          {formatShortDateTime(candidate.startAt, candidate.endAt)} ·{' '}
                          {topicsLabel || 'без тем'}
                        </option>
                      )
                    })}
                  </select>
                </label>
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
                <button
                  type="submit"
                  className="primary-button"
                  disabled={submitting || loadingSwap || !swapTargetId}
                >
                  {submitting ? 'Меняю…' : 'Поменять местами'}
                </button>
              </div>
            </form>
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

          {mode === 'confirm-complete' && isMutable && (
            <div className="confirm-panel">
              <p>
                Это занятие ещё не закончилось (запланировано на будущее). Отметить его проведённым
                прямо сейчас? Все назначенные темы курса также станут пройденными.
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
                  className="primary-button"
                  onClick={handleComplete}
                  disabled={submitting}
                >
                  {submitting ? 'Сохраняю…' : 'Подтвердить проведение'}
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
