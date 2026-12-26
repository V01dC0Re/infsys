import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import AppHeader from '../components/AppHeader'
import { fetchPreparation, updateLessonPreparation } from '../api/client'
import {
  LESSON_STATUS_META,
  addDaysToDateInput,
  formatFullDate,
  formatTimeRange,
  toLocalDateInput,
} from '../utils/dateTime'

const CHECKLIST_ITEMS = [
  { key: 'homeworkChecked', label: 'Домашнее задание проверено' },
  { key: 'materialsReady', label: 'Материалы подготовлены' },
  { key: 'linksAttached', label: 'Ссылки прикреплены' },
  { key: 'homeworkFormulated', label: 'Новое ДЗ сформулировано' },
]

export default function PreparationPage() {
  const todayStr = toLocalDateInput(new Date())
  const tomorrowStr = addDaysToDateInput(todayStr, 1)

  const [date, setDate] = useState(todayStr)
  const [data, setData] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busyLessonId, setBusyLessonId] = useState(null)
  const [error, setError] = useState('')

  const loadPreparation = useCallback(async (targetDate) => {
    setLoading(true)
    setError('')
    try {
      const response = await fetchPreparation(targetDate)
      setData(response)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadPreparation(date)
  }, [date, loadPreparation])

  useEffect(() => {
    const onDataChanged = () => loadPreparation(date)
    window.addEventListener('infsys:data-changed', onDataChanged)
    return () => window.removeEventListener('infsys:data-changed', onDataChanged)
  }, [date, loadPreparation])

  const handleToggle = async (lesson, fieldKey) => {
    const nextFlags = {
      homeworkChecked: lesson.homeworkChecked,
      materialsReady: lesson.materialsReady,
      linksAttached: lesson.linksAttached,
      homeworkFormulated: lesson.homeworkFormulated,
      [fieldKey]: !lesson[fieldKey],
    }

    setBusyLessonId(lesson.id)
    setError('')
    try {
      await updateLessonPreparation(lesson.id, {
        version: lesson.version,
        ...nextFlags,
      })
      const refreshed = await fetchPreparation(date)
      setData(refreshed)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setBusyLessonId(null)
    }
  }

  const totalLessons = data?.totalLessons ?? 0
  const completedChecks = data?.completedChecks ?? 0
  const totalChecks = data?.totalChecks ?? 0
  const readinessPercent = data?.readinessPercent ?? 0
  const lessons = data?.lessons ?? []

  return (
    <div className="app">
      <AppHeader />

      <main className="page-container">
        <div className="page-header-row">
          <div>
            <h1>Подготовка к занятиям</h1>
            <p className="page-lead">
              Чек-лист готовности по каждому занятию на {formatFullDate(`${date}T12:00:00`)}.
            </p>
          </div>
          <div className="prep-controls">
            <div className="segmented" role="group" aria-label="Быстрый выбор дня">
              <button
                type="button"
                className={date === todayStr ? 'seg-btn seg-active' : 'seg-btn'}
                onClick={() => setDate(todayStr)}
              >
                Сегодня
              </button>
              <button
                type="button"
                className={date === tomorrowStr ? 'seg-btn seg-active' : 'seg-btn'}
                onClick={() => setDate(tomorrowStr)}
              >
                Завтра
              </button>
            </div>
            <div className="nav">
              <button
                type="button"
                className="icon-button"
                onClick={() => setDate((prev) => addDaysToDateInput(prev, -1))}
                aria-label="Предыдущий день"
              >
                ‹
              </button>
              <input
                type="date"
                className="date-picker-input"
                value={date}
                onChange={(event) => event.target.value && setDate(event.target.value)}
                aria-label="Дата подготовки"
              />
              <button
                type="button"
                className="icon-button"
                onClick={() => setDate((prev) => addDaysToDateInput(prev, 1))}
                aria-label="Следующий день"
              >
                ›
              </button>
            </div>
          </div>
        </div>

        {error && (
          <div className="alert modal-alert">
            <span>{error}</span>
            <button type="button" className="ghost-button alert-action" onClick={() => loadPreparation(date)}>
              Обновить
            </button>
          </div>
        )}

        <section className="card prep-summary-card">
          <div className="prep-summary-head">
            <div>
              <h2>Сводка готовности</h2>
              <p className="card-hint">
                Активных занятий: <strong>{totalLessons}</strong> · Выполнено пунктов:{' '}
                <strong>
                  {completedChecks} из {totalChecks}
                </strong>
              </p>
            </div>
            <span className="pill pill-accent">Готовность {readinessPercent}%</span>
          </div>
          <div className="progress-track" aria-label={`Готовность ${readinessPercent}%`}>
            <div className="progress-fill" style={{ width: `${readinessPercent}%` }} />
          </div>
        </section>

        {loading && !data ? (
          <section className="card">
            <p className="empty-note">Загружаю расписание на день…</p>
          </section>
        ) : lessons.length === 0 ? (
          <section className="card">
            <p className="empty-note">
              На выбранный день нет запланированных занятий. Перейдите в{' '}
              <Link to="/" className="inline-link">
                Календарь
              </Link>{' '}
              для записи.
            </p>
          </section>
        ) : (
          <div className="prep-list">
            {lessons.map((lesson) => {
              const meta = LESSON_STATUS_META[lesson.status] || LESSON_STATUS_META.SCHEDULED
              const busy = busyLessonId === lesson.id
              return (
                <article key={lesson.id} className="card prep-card">
                  <div className="prep-card-head">
                    <div className="prep-card-meta">
                      <span className="prep-time">{formatTimeRange(lesson.startAt, lesson.endAt)}</span>
                      <h3>
                        <Link to={`/students/${lesson.studentId}`} className="inline-link">
                          {lesson.studentName}
                        </Link>
                      </h3>
                      <span className={`status-badge ${meta.badgeClass}`}>{meta.label}</span>
                      <span className="pill">
                        {lesson.completedCount} / 4
                      </span>
                    </div>
                  </div>

                  {lesson.topics && lesson.topics.length > 0 ? (
                    <ul className="topic-list prep-topics">
                      {lesson.topics.map((topic, index) => (
                        <li key={topic.id} className="topic-item">
                          <span className="topic-pos">#{index + 1}</span>
                          <span className={topic.completed ? 'topic-title topic-done' : 'topic-title'}>
                            {topic.title}
                          </span>
                          {topic.completed && <span className="topic-flag">Пройден</span>}
                        </li>
                      ))}
                    </ul>
                  ) : (
                    <p className="empty-note">Темы курса к занятию не привязаны.</p>
                  )}

                  <div className="checklist-grid">
                    {CHECKLIST_ITEMS.map((item) => (
                      <label key={item.key} className="checklist-item">
                        <input
                          type="checkbox"
                          className="item-check"
                          checked={Boolean(lesson[item.key])}
                          onChange={() => handleToggle(lesson, item.key)}
                          disabled={busy}
                        />
                        <span>{item.label}</span>
                      </label>
                    ))}
                  </div>
                </article>
              )
            })}
          </div>
        )}
      </main>
    </div>
  )
}
