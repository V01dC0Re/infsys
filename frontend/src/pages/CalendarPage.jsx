import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import FullCalendar from '@fullcalendar/react'
import timeGridPlugin from '@fullcalendar/timegrid'
import interactionPlugin from '@fullcalendar/interaction'
import ruLocale from '@fullcalendar/core/locales/ru'
import { fetchLessons, fetchStudents, findSlots } from '../api/client'
import AppHeader from '../components/AppHeader'
import LessonCreateModal from '../components/LessonCreateModal'
import LessonDetailsModal from '../components/LessonDetailsModal'
import { LESSON_STATUS_META } from '../utils/dateTime'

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
  const [students, setStudents] = useState([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const [reloadNonce, setReloadNonce] = useState(0)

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
      return {
        id: `lesson-${lesson.id}`,
        start: lesson.startAt,
        end: lesson.endAt,
        title: lesson.studentName,
        classNames: ['lesson-event', meta.eventClass],
        extendedProps: { kind: 'lesson', lesson },
      }
    })

    const slotEvents = showFreeSlots
      ? slots.map((slot) => ({
          id: `slot-${slot.startAt}`,
          start: slot.startAt,
          end: slot.endAt,
          title: `${slot.minutes} мин свободно`,
          classNames: ['free-slot'],
          extendedProps: { kind: 'free-slot', minutes: slot.minutes, slot },
        }))
      : []

    return [...lessonEvents, ...slotEvents]
  }, [lessons, slots, showFreeSlots])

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

  const activeLessonsCount = lessons.filter((item) => item.status !== 'CANCELLED').length
  const totalFreeHours = Math.round(slots.reduce((sum, slot) => sum + slot.minutes, 0) / 60)

  const openDefaultCreate = () => {
    const base = new Date()
    base.setMinutes(0, 0, 0)
    base.setHours(base.getHours() + 1)
    setCreateDraft({ start: base, slotEnd: null })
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

          <section className="card card-stats">
            <div className="stat">
              <span className="stat-value">{activeLessonsCount}</span>
              <span className="stat-label">уроков в сетке</span>
            </div>
            <div className="stat">
              <span className="stat-value">{showFreeSlots ? totalFreeHours : '—'}</span>
              <span className="stat-label">часов свободно</span>
            </div>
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
              <button type="button" className="primary-button" onClick={openDefaultCreate}>
                + Занятие
              </button>
              <span className={loading ? 'status status-live' : 'status'}>
                {loading ? 'Обновляю…' : 'Актуально'}
              </span>
            </div>
          </div>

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
                setCreateDraft({ start: info.date, slotEnd: null })
              }}
              eventClick={(info) => {
                const { kind, lesson, slot } = info.event.extendedProps
                if (kind === 'lesson') {
                  setSelectedLesson(lesson)
                } else if (kind === 'free-slot') {
                  setCreateDraft({ start: slot.startAt, slotEnd: slot.endAt })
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
                      <strong className="fc-lesson-name">{lesson?.studentName}</strong>
                      <span className="fc-lesson-state">{meta.label}</span>
                    </div>
                    {topics.length > 0 && (
                      <div className="fc-lesson-text">
                        {topics.map((t) => t.title).join(' · ')}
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
