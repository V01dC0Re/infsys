import { useEffect, useState } from 'react'
import { createLesson } from '../api/client'
import {
  buildIsoInterval,
  diffMinutes,
  formatTimeRange,
  toLocalDateInput,
  toLocalTimeInput,
} from '../utils/dateTime'

const PRESET_DURATIONS = [30, 45, 60, 90]

export default function LessonCreateModal({
  isOpen,
  initialStart,
  initialSlotEnd,
  defaultDuration,
  students,
  onClose,
  onCreated,
  onRefreshRequested,
}) {
  const [studentId, setStudentId] = useState('')
  const [date, setDate] = useState('')
  const [time, setTime] = useState('')
  const [duration, setDuration] = useState(60)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!isOpen) return
    const start = initialStart ? new Date(initialStart) : new Date()
    setDate(toLocalDateInput(start))
    setTime(toLocalTimeInput(start))

    const slotLength = initialSlotEnd ? diffMinutes(start, initialSlotEnd) : defaultDuration
    const nextDuration = initialSlotEnd
      ? Math.max(15, Math.min(defaultDuration || 60, slotLength))
      : (defaultDuration || 60)
    setDuration(nextDuration)

    if (students.length > 0) {
      setStudentId(String(students[0].id))
    } else {
      setStudentId('')
    }
    setError(null)
    setSubmitting(false)
  }, [isOpen, initialStart, initialSlotEnd, defaultDuration, students])

  if (!isOpen) {
    return null
  }

  const interval = buildIsoInterval(date, time, duration)
  const slotHint = initialStart && initialSlotEnd
    ? `Свободное окно: ${formatTimeRange(initialStart, initialSlotEnd)} (${diffMinutes(initialStart, initialSlotEnd)} мин)`
    : null

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (!studentId) {
      setError({ message: 'Выберите ученика' })
      return
    }
    if (!interval || duration <= 0) {
      setError({ message: 'Укажите корректные дату, время и длительность' })
      return
    }

    setSubmitting(true)
    setError(null)
    try {
      await createLesson({
        studentId: Number(studentId),
        startAt: interval.startAt,
        endAt: interval.endAt,
      })
      onCreated()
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
        aria-labelledby="create-lesson-title"
        onClick={(event) => event.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <h2 id="create-lesson-title">Новое занятие</h2>
            {slotHint && <p className="modal-sub">{slotHint}</p>}
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">
            ×
          </button>
        </div>

        <form className="modal-body" onSubmit={handleSubmit}>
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
                  Обновить окна
                </button>
              )}
            </div>
          )}

          <label className="field">
            <span>Ученик</span>
            <select
              value={studentId}
              onChange={(event) => setStudentId(event.target.value)}
              disabled={students.length === 0 || submitting}
              required
            >
              {students.length === 0 ? (
                <option value="">Нет доступных учеников</option>
              ) : (
                students.map((student) => (
                  <option key={student.id} value={student.id}>
                    {student.displayName}
                  </option>
                ))
              )}
            </select>
          </label>

          <div className="field-row">
            <label className="field">
              <span>Дата</span>
              <input
                type="date"
                value={date}
                onChange={(event) => setDate(event.target.value)}
                disabled={submitting}
                required
              />
            </label>
            <label className="field">
              <span>Начало</span>
              <input
                type="time"
                value={time}
                onChange={(event) => setTime(event.target.value)}
                disabled={submitting}
                required
              />
            </label>
          </div>

          <div className="field">
            <span>Длительность, мин</span>
            <div className="chips">
              {PRESET_DURATIONS.map((minutes) => (
                <button
                  key={minutes}
                  type="button"
                  className={minutes === duration ? 'chip chip-active' : 'chip'}
                  onClick={() => setDuration(minutes)}
                  disabled={submitting}
                >
                  {minutes} мин
                </button>
              ))}
              <input
                type="number"
                className="duration-inline"
                min="15"
                max="360"
                step="5"
                value={duration}
                onChange={(event) => setDuration(Math.max(5, Number(event.target.value) || 5))}
                disabled={submitting}
                aria-label="Своя длительность в минутах"
              />
            </div>
          </div>

          {interval && (
            <p className="interval-preview">
              Итоговый интервал: <strong>{formatTimeRange(interval.startDate, interval.endDate)}</strong>
            </p>
          )}

          <div className="modal-actions">
            <button type="button" className="ghost-button" onClick={onClose} disabled={submitting}>
              Отмена
            </button>
            <button
              type="submit"
              className="primary-button"
              disabled={submitting || students.length === 0}
            >
              {submitting ? 'Создаю…' : 'Назначить урок'}
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
