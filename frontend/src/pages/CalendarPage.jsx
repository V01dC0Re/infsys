import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import FullCalendar from '@fullcalendar/react'
import timeGridPlugin from '@fullcalendar/timegrid'
import interactionPlugin from '@fullcalendar/interaction'
import ruLocale from '@fullcalendar/core/locales/ru'
import {
  deleteRecurringRule,
  extendRecurringRule,
  fetchLessons,
  fetchRecurringRules,
  fetchStudents,
  findSlots,
  swapLessons,
} from '../api/client'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import LessonCreateModal from '../components/LessonCreateModal'
import LessonDetailsModal from '../components/LessonDetailsModal'
import {
  LESSON_STATUS_META,
  formatRecurrenceSummary,
  formatShortDate,
} from '../utils/dateTime'

const MAX_RANGE_DAYS = 31

function rangeTooWide(from, to) {
  return (to - from) / (24 * 60 * 60 * 1000) > MAX_RANGE_DAYS
}

export default function CalendarPage() {
  const [duration, setDuration] = useState(60)
  const [showFreeSlots, setShowFreeSlots] = useState(true)
  const [includeCancelled, setIncludeCancelled] = useState(false)
  const [range, setRange] = useState(null)
  const [title, setTitle] = useState('')
  const [viewType, setViewType] = useState('timeGridWeek')
  const [bufferMinutes, setBufferMinutes] = useState(5)
  const [workDay, setWorkDay] = useState({ start: '08:00', end: '23:00' })
  const [lessons, setLessons] = useState([])
  const [slots, setSlots] = useState([])
  const [rules, setRules] = useState([])
  const [students, setStudents] = useState([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const [reloadNonce, setReloadNonce] = useState(0)
  const [ruleBusyId, setRuleBusyId] = useState(null)
  const [confirmDeleteRuleId, setConfirmDeleteRuleId] = useState(null)
  const [ruleNotice, setRuleNotice] = useState('')
  const [swapMode, setSwapMode] = useState(false)
  const [swapSource, setSwapSource] = useState(null)
  const [swapBusy, setSwapBusy] = useState(false)
  const [swapMessage, setSwapMessage] = useState('')

  const [createDraft, setCreateDraft] = useState(null)
  const [selectedLesson, setSelectedLesson] = useState(null)

  const calendarRef = useRef(null)
  const requestId = useRef(0)

  const refreshCalendar = useCallback(() => {
    setReloadNonce((prev) => prev + 1)
  }, [])

  useEffect(() => {
    fetchStudents()
      .then((res) => setStudents(res.students || []))
      .catch(() => setStudents([]))
  }, [])

  useEffect(() => {
    let active = true
    fetchRecurringRules()
      .then((res) => {
        if (active) setRules(res.rules || [])
      })
      .catch(() => {
        if (active) setRules([])
      })
    return () => {
      active = false
    }
  }, [reloadNonce])

  useEffect(() => {
    if (!range) {
      return
    }
    if (rangeTooWide(range.from, range.to)) {
      setLessons([])
      setSlots([])
      setError('Показывать можно не больше 31 дня за раз')
      return
    }

    const current = ++requestId.current
    setLoading(true)
    setError('')

    const fromIso = range.from.toISOString()
    const toIso = range.to.toISOString()

    const lessonsPromise = fetchLessons({ from: fromIso, to: toIso, includeCancelled })
    const slotsPromise = showFreeSlots
      ? findSlots({ from: fromIso, to: toIso, durationMinutes: duration })
      : Promise.resolve(null)

    Promise.all([lessonsPromise, slotsPromise])
      .then(([lessonsRes, slotsRes]) => {
        if (current !== requestId.current) return
        setLessons(lessonsRes.lessons || [])
        if (typeof lessonsRes.bufferMinutes === 'number') {
          setBufferMinutes(lessonsRes.bufferMinutes)
        }
        if (slotsRes?.workStart && slotsRes?.workEnd) {
          setWorkDay({ start: slotsRes.workStart, end: slotsRes.workEnd })
        }
        setSlots(slotsRes ? (slotsRes.slots || []) : [])
      })
      .catch((requestError) => {
        if (current !== requestId.current) return
        setError(requestError.message)
      })
      .finally(() => {
        if (current === requestId.current) setLoading(false)
      })
  }, [range, duration, showFreeSlots, includeCancelled, reloadNonce])

  const events = useMemo(() => {
    const lessonEvents = lessons.map((lesson) => {
      const meta = LESSON_STATUS_META[lesson.status] || LESSON_STATUS_META.SCHEDULED
      const classes = ['lesson-event', meta.eventClass]
      if (swapSource && swapSource.id === lesson.id) {
        classes.push('lesson-swap-selected')
      }
      return {
        id: `lesson-${lesson.id}`,
        start: lesson.startAt,
        end: lesson.endAt,
        title: lesson.studentName,
        classNames: classes,
        extendedProps: { kind: 'lesson', lesson },
      }
    })

    const slotEvents = showFreeSlots
      ? slots.map((slot) => ({
          id: `slot-${slot.startAt}`,
          start: slot.startAt,
          end: slot.endAt,
          display: 'background',
          title: `${slot.minutes} мин свободно`,
          classNames: ['free-slot'],
          extendedProps: { kind: 'free-slot', minutes: slot.minutes, slot },
        }))
      : []

    return [...lessonEvents, ...slotEvents]
  }, [lessons, slots, showFreeSlots, swapSource])

  const go = (direction) => {
    const api = calendarRef.current?.getApi()
    if (!api) return
    if (direction === 'prev') api.prev()
    else if (direction === 'next') api.next()
    else if (direction === 'today') api.today()
    else if (direction === 'week' || direction === 'day') {
      const targetView = direction === 'week' ? 'timeGridWeek' : 'timeGridDay'
      api.changeView(targetView)
      setViewType(targetView)
    }
  }

  const openDefaultCreate = () => {
    const base = new Date()
    base.setMinutes(0, 0, 0)
    base.setHours(base.getHours() + 1)
    setCreateDraft({ start: base, slotEnd: null, source: 'click' })
  }

  const handleLessonClickInSwapMode = async (clickedLesson) => {
    const isMutable = clickedLesson.status === 'SCHEDULED' || clickedLesson.status === 'RESCHEDULED'
    if (!isMutable) {
      setError('Менять местами можно только запланированные или перенесённые занятия')
      return
    }
    if (!swapSource) {
      setError('')
      setSwapMessage('')
      setSwapSource(clickedLesson)
      return
    }
    if (swapSource.id === clickedLesson.id) {
      setSwapSource(null)
      return
    }
    if (swapSource.studentId !== clickedLesson.studentId) {
      setError('Выберите второе занятие того же ученика')
      return
    }

    setSwapBusy(true)
    setError('')
    try {
      await swapLessons(swapSource.id, {
        targetLessonId: clickedLesson.id,
        version: swapSource.version,
        targetVersion: clickedLesson.version,
      })
      setSwapSource(null)
      setSwapMode(false)
      setSwapMessage('Занятия поменялись местами: перенесены темы, материалы, чек-лист и доска.')
      refreshCalendar()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSwapBusy(false)
    }
  }

  const handleExtendRule = async (ruleId) => {
    setRuleBusyId(ruleId)
    setRuleNotice('')
    try {
      const res = await extendRecurringRule(ruleId)
      setRuleNotice(
        res.generatedCount > 0
          ? `Добавлено занятий: ${res.generatedCount}`
          : 'Все занятия на 90 дней уже созданы',
      )
      refreshCalendar()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setRuleBusyId(null)
    }
  }

  const handleDeleteRule = async (ruleId, cancelFuture) => {
    setRuleBusyId(ruleId)
    setRuleNotice('')
    try {
      await deleteRecurringRule(ruleId, { cancelFuture })
      setConfirmDeleteRuleId(null)
      setRuleNotice(cancelFuture ? 'Правило удалено, будущие занятия отменены' : 'Правило удалено')
      refreshCalendar()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setRuleBusyId(null)
    }
  }

  return (
    <div className="app">
      <AppHeader
        subtitle="Расписание занятий и свободные окна"
        bufferMinutes={bufferMinutes}
        workDay={workDay}
      />

      <main className="layout">
        <aside className="panel">
          <section className="card">
            <h2>Слои сетки</h2>
            <label className="toggle-row">
              <input
                type="checkbox"
                checked={showFreeSlots}
                onChange={(event) => setShowFreeSlots(event.target.checked)}
              />
              <span>Показывать свободные окна</span>
            </label>
            <label className="toggle-row">
              <input
                type="checkbox"
                checked={includeCancelled}
                onChange={(event) => setIncludeCancelled(event.target.checked)}
              />
              <span>Показывать отменённые</span>
            </label>
          </section>

          <section className={showFreeSlots ? 'card' : 'card card-muted'}>
            <h2>Подбор окон</h2>
            <p className="card-hint">
              Минимальная длительность окна; клик по зелёному окну сразу открывает запись.
            </p>
            <div className="chips" role="group" aria-label="Длительность занятия">
              {[30, 45, 60, 90].map((minutes) => (
                <button
                  key={minutes}
                  type="button"
                  className={minutes === duration ? 'chip chip-active' : 'chip'}
                  onClick={() => setDuration(minutes)}
                >
                  {minutes} мин
                </button>
              ))}
            </div>
            <label className="field">
              <span>Своё значение, мин</span>
              <input
                type="number"
                min="15"
                step="5"
                value={duration}
                onChange={(event) => setDuration(Math.max(5, Number(event.target.value) || 5))}
              />
            </label>
          </section>

          <section className="card">
            <div className="section-head">
              <h2>Регулярные занятия</h2>
              <span className="pill">{rules.length}</span>
            </div>
            {ruleNotice && <p className="card-hint rule-notice">{ruleNotice}</p>}
            {rules.length === 0 ? (
              <p className="empty-note">Активных правил пока нет. Создайте через «+ Занятие».</p>
            ) : (
              <ul className="rule-list">
                {rules.map((rule) => (
                  <li key={rule.id} className="rule-item">
                    <div className="rule-head">
                      <div className="rule-info">
                        <div className="curriculum-title-row">
                          <strong>{rule.studentName}</strong>
                          {rule.courseTitle && (
                            <span className="meta-chip">{rule.courseTitle}</span>
                          )}
                        </div>
                        <span className="rule-meta">
                          {formatRecurrenceSummary(rule)} · {String(rule.localTime).slice(0, 5)} ·{' '}
                          {rule.durationMinutes} мин
                        </span>
                        <span className="rule-meta">
                          с {formatShortDate(rule.startsOn)}
                          {rule.endsOn ? ` по ${formatShortDate(rule.endsOn)}` : ''}
                        </span>
                      </div>
                      <div className="action-group">
                        <button
                          type="button"
                          className="ghost-button rule-extend-btn"
                          onClick={() => handleExtendRule(rule.id)}
                          disabled={ruleBusyId === rule.id}
                          title="Сгенерировать занятия на 90 дней вперёд"
                        >
                          +90 дн
                        </button>
                        <button
                          type="button"
                          className="icon-button icon-button-compact icon-button-danger"
                          onClick={() =>
                            setConfirmDeleteRuleId((prev) => (prev === rule.id ? null : rule.id))
                          }
                          disabled={ruleBusyId === rule.id}
                          aria-label="Удалить регулярное правило"
                          title="Удалить регулярное правило"
                        >
                          <Icon name="trash" size={14} />
                        </button>
                      </div>
                    </div>
                    {confirmDeleteRuleId === rule.id && (
                      <div className="rule-confirm">
                        <span>Отменить будущие занятия?</span>
                        <div className="action-group">
                          <button
                            type="button"
                            className="ghost-button"
                            onClick={() => handleDeleteRule(rule.id, false)}
                            disabled={ruleBusyId === rule.id}
                          >
                            Нет, оставить
                          </button>
                          <button
                            type="button"
                            className="danger-button"
                            onClick={() => handleDeleteRule(rule.id, true)}
                            disabled={ruleBusyId === rule.id}
                          >
                            Да, отменить
                          </button>
                        </div>
                      </div>
                    )}
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="card">
            <h2>Легенда</h2>
            <ul className="legend">
              <li>
                <span className="swatch swatch-scheduled" aria-hidden="true" />
                Запланирован
              </li>
              <li>
                <span className="swatch swatch-rescheduled" aria-hidden="true" />
                Перенесён
              </li>
              <li>
                <span className="swatch swatch-completed" aria-hidden="true" />
                Проведён
              </li>
              <li>
                <span className="swatch swatch-cancelled" aria-hidden="true" />
                Отменён
              </li>
              <li>
                <span className="swatch swatch-free" aria-hidden="true" />
                Свободное окно
              </li>
              <li>
                <span className="swatch swatch-buffer" aria-hidden="true" />
                Буфер вокруг урока
              </li>
              <li className="legend-note">
                Рабочий день {workDay.start}–{workDay.end}
              </li>
            </ul>
          </section>
        </aside>

        <section className="workspace">
          <div className="toolbar">
            <div className="nav">
              <button type="button" className="icon-button" onClick={() => go('prev')} aria-label="Предыдущий период">
                ‹
              </button>
              <button type="button" className="ghost-button" onClick={() => go('today')}>
                Сегодня
              </button>
              <button type="button" className="icon-button" onClick={() => go('next')} aria-label="Следующий период">
                ›
              </button>
            </div>
            <h2 className="toolbar-title">{title}</h2>
            <div className="toolbar-right">
              <div className="segmented" role="group" aria-label="Вид календаря">
                <button
                  type="button"
                  className={viewType === 'timeGridWeek' ? 'seg-btn seg-active' : 'seg-btn'}
                  onClick={() => go('week')}
                >
                  Неделя
                </button>
                <button
                  type="button"
                  className={viewType === 'timeGridDay' ? 'seg-btn seg-active' : 'seg-btn'}
                  onClick={() => go('day')}
                >
                  День
                </button>
              </div>
              <button
                type="button"
                className={swapMode ? 'chip chip-active' : 'ghost-button'}
                onClick={() => {
                  setError('')
                  setSwapMessage('')
                  setSwapSource(null)
                  setSwapMode((prev) => !prev)
                }}
                disabled={swapBusy}
                title="Поменять местами темы, материалы и доску двух занятий одного ученика"
              >
                <Icon name="swap" size={14} /> {swapMode ? 'Выйти из обмена' : 'Поменять местами'}
              </button>
              <button type="button" className="primary-button" onClick={openDefaultCreate}>
                + Занятие
              </button>
              <span className={loading ? 'status status-live' : 'status'}>
                {loading ? 'Обновляю…' : 'Актуально'}
              </span>
            </div>
          </div>

          {swapMode && (
            <div className="swap-banner">
              <span>
                {swapSource
                  ? `Выбрано: ${swapSource.studentName}. Нажмите на второе занятие этого ученика для обмена.`
                  : 'Режим обмена: нажмите на первое занятие, затем на второе занятие того же ученика.'}
              </span>
              <button
                type="button"
                className="ghost-button"
                onClick={() => {
                  setSwapMode(false)
                  setSwapSource(null)
                }}
              >
                Отмена
              </button>
            </div>
          )}

          {swapMessage && <p className="interval-preview">{swapMessage}</p>}
          {error && <p className="alert">{error}</p>}

          <div className="calendar-shell">
            <FullCalendar
              ref={calendarRef}
              plugins={[timeGridPlugin, interactionPlugin]}
              initialView="timeGridWeek"
              locale={ruLocale}
              headerToolbar={false}
              allDaySlot={false}
              slotMinTime={`${workDay.start}:00`}
              slotMaxTime={`${workDay.end}:00`}
              slotDuration="00:30:00"
              snapDuration="00:15:00"
              selectable
              selectMirror
              selectMinDistance={6}
              slotLabelFormat={{ hour: '2-digit', minute: '2-digit', hour12: false }}
              dayHeaderFormat={{ weekday: 'short', day: '2-digit', month: '2-digit' }}
              height="auto"
              nowIndicator
              eventDisplay="block"
              events={events}
              datesSet={(info) => {
                setRange({ from: info.start, to: info.end })
                setTitle(info.view.title)
              }}
              dateClick={(info) => {
                if (swapMode) return
                setCreateDraft({ start: info.date, slotEnd: null, source: 'click' })
              }}
              select={(info) => {
                if (swapMode) return
                calendarRef.current?.getApi().unselect()
                setCreateDraft({ start: info.start, slotEnd: info.end, source: 'drag-select' })
              }}
              eventClick={(info) => {
                const { kind, lesson, slot } = info.event.extendedProps
                if (kind === 'lesson') {
                  if (swapMode) {
                    handleLessonClickInSwapMode(lesson)
                  } else {
                    setSelectedLesson(lesson)
                  }
                } else if (kind === 'free-slot' && !swapMode) {
                  setCreateDraft({ start: slot.startAt, slotEnd: slot.endAt, source: 'free-slot' })
                }
              }}
              eventContent={(arg) => {
                const { kind, lesson } = arg.event.extendedProps
                if (kind === 'free-slot') {
                  return (
                    <div className="fc-custom-slot">
                      <span className="fc-event-time">{arg.timeText}</span>
                      <span className="fc-event-title">+ {arg.event.title}</span>
                    </div>
                  )
                }
                const topics = lesson?.topics || []
                const meta = LESSON_STATUS_META[lesson?.status] || LESSON_STATUS_META.SCHEDULED
                return (
                  <div className="fc-custom-lesson">
                    <div className="fc-lesson-head">
                      <span className="fc-event-time">{arg.timeText}</span>
                      {lesson?.recurringRuleId != null && (
                        <span className="fc-lesson-repeat" title="Повторяющееся занятие">
                          <Icon name="repeat" size={11} />
                        </span>
                      )}
                      <strong className="fc-lesson-name">{lesson?.studentName}</strong>
                      <span className="fc-lesson-state">{meta.label}</span>
                    </div>
                    {topics.length > 0 && (
                      <div className="fc-lesson-text">
                        {topics.map((t) => (t.courseTitle ? `${t.courseTitle}: ${t.title}` : t.title)).join(' · ')}
                      </div>
                    )}
                  </div>
                )
              }}
              eventDidMount={(info) => {
                const { kind, lesson, minutes } = info.event.extendedProps
                if (kind === 'free-slot') {
                  info.el.title = `Свободно ${minutes} мин — нажмите, чтобы создать занятие`
                } else if (lesson) {
                  const topicsText = (lesson.topics || []).map((t) => t.title).join(', ')
                  info.el.title = topicsText
                    ? `${lesson.studentName} (${topicsText})`
                    : lesson.studentName
                }
              }}
            />
          </div>
        </section>
      </main>

      <LessonCreateModal
        isOpen={Boolean(createDraft)}
        initialStart={createDraft?.start}
        initialSlotEnd={createDraft?.slotEnd}
        selectionSource={createDraft?.source || 'click'}
        defaultDuration={duration}
        students={students}
        onClose={() => setCreateDraft(null)}
        onCreated={() => {
          // Пока запрос летел, пользователь мог открыть другой диалог.
          // Закрываем только тот, который действительно сохраняли.
          setCreateDraft((current) => (current === createDraft ? null : current))
          refreshCalendar()
        }}
        onRefreshRequested={refreshCalendar}
      />

      <LessonDetailsModal
        lesson={selectedLesson}
        onClose={() => setSelectedLesson(null)}
        onUpdated={() => {
          setSelectedLesson((current) => (current === selectedLesson ? null : current))
          refreshCalendar()
        }}
        onRefreshRequested={refreshCalendar}
      />
    </div>
  )
}
