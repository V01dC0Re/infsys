import { useEffect, useRef, useState } from 'react'
import FullCalendar from '@fullcalendar/react'
import timeGridPlugin from '@fullcalendar/timegrid'
import ruLocale from '@fullcalendar/core/locales/ru'
import { findSlots } from '../api/client'

const MAX_RANGE_DAYS = 31

function rangeTooWide(from, to) {
  return (to - from) / (24 * 60 * 60 * 1000) > MAX_RANGE_DAYS
}

export default function SlotFinderPage() {
  const [duration, setDuration] = useState(60)
  const [range, setRange] = useState(null)
  const [title, setTitle] = useState('')
  const [slots, setSlots] = useState([])
  const [busy, setBusy] = useState([])
  const [bufferMinutes, setBufferMinutes] = useState(null)
  const [workDay, setWorkDay] = useState(null)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const calendarRef = useRef(null)
  const requestId = useRef(0)

  useEffect(() => {
    if (!range || rangeTooWide(range.from, range.to)) {
      setSlots([])
      setBusy([])
      if (range) setError('Показывать можно не больше 31 дня за раз')
      return
    }
    const current = ++requestId.current
    setLoading(true)
    setError('')
    findSlots({
      from: range.from.toISOString(),
      to: range.to.toISOString(),
      durationMinutes: duration,
    })
      .then((result) => {
        if (current === requestId.current) {
          setSlots(result.slots)
          setBusy(result.busy ?? [])
          setBufferMinutes(result.bufferMinutes ?? null)
          setWorkDay(result.workStart ? { start: result.workStart, end: result.workEnd } : null)
        }
      })
      .catch((requestError) => {
        if (current === requestId.current) {
          setError(requestError.message)
          setSlots([])
          setBusy([])
        }
      })
      .finally(() => {
        if (current === requestId.current) setLoading(false)
      })
  }, [range, duration])

  const events = [
    ...busy.map((lesson, index) => ({
      id: `busy-${index}-${lesson.startAt}`,
      start: lesson.startAt,
      end: lesson.endAt,
      title: lesson.studentName,
      classNames: ['busy-slot'],
      extendedProps: { kind: 'busy' },
    })),
    ...slots.map((slot) => ({
      id: slot.startAt,
      start: slot.startAt,
      end: slot.endAt,
      title: `${slot.minutes} мин свободно`,
      classNames: ['free-slot'],
      extendedProps: { kind: 'free', minutes: slot.minutes },
    })),
  ]

  const go = (direction) => {
    const api = calendarRef.current?.getApi()
    if (!api) return
    if (direction === 'prev') api.prev()
    else if (direction === 'next') api.next()
    else if (direction === 'today') api.today()
    else api.gotoDate(direction)
  }

  const totalFree = slots.reduce((sum, slot) => sum + slot.minutes, 0)

  return (
    <div className="app">
      <header className="topbar">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true" />
          <div>
            <strong>Органайзер репетитора</strong>
            <span className="brand-sub">Подбор свободных окон</span>
          </div>
        </div>
        <div className="topbar-meta">
          <span className="pill">
            Рабочий день {workDay ? `${workDay.start.slice(0, 5)}–${workDay.end.slice(0, 5)}` : '—'}
          </span>
          <span className="pill pill-accent">
            Буфер {bufferMinutes === null ? '—' : `${bufferMinutes} мин`}
          </span>
        </div>
      </header>

      <main className="layout">
        <aside className="panel">
          <section className="card">
            <h2>Параметры</h2>
            <p className="card-hint">Длительность занятия влияет на минимальный размер окна.</p>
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
                <span className="swatch swatch-free" aria-hidden="true" />
                Свободное окно
              </li>
              <li>
                <span className="swatch swatch-busy" aria-hidden="true" />
                Занято уроком
              </li>
              <li>
                <span className="swatch swatch-buffer" aria-hidden="true" />
                Буфер вокруг урока{bufferMinutes === null ? '' : ` (${bufferMinutes} мин)`}
              </li>
            </ul>
          </section>

          <section className="card card-stats">
            <div className="stat">
              <span className="stat-value">{slots.length}</span>
              <span className="stat-label">окон на неделе</span>
            </div>
            <div className="stat">
              <span className="stat-value">{Math.round(totalFree / 60)}</span>
              <span className="stat-label">часов свободно</span>
            </div>
          </section>
        </aside>

        <section className="workspace">
          <div className="toolbar">
            <div className="nav">
              <button type="button" className="icon-button" onClick={() => go('prev')} aria-label="Предыдущая неделя">
                ‹
              </button>
              <button type="button" className="ghost-button" onClick={() => go('today')}>
                Сегодня
              </button>
              <button type="button" className="icon-button" onClick={() => go('next')} aria-label="Следующая неделя">
                ›
              </button>
            </div>
            <h2 className="toolbar-title">{title}</h2>
            <span className={loading ? 'status status-live' : 'status'}>
              {loading ? 'Обновляю…' : 'Актуально'}
            </span>
          </div>

          {error && <p className="alert">{error}</p>}

          <div className="calendar-shell">
            <FullCalendar
              ref={calendarRef}
              plugins={[timeGridPlugin]}
              initialView="timeGridWeek"
              locale={ruLocale}
              headerToolbar={false}
              allDaySlot={false}
              slotMinTime="08:00:00"
              slotMaxTime="23:00:00"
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
              eventDidMount={(info) => {
                info.el.title = `Свободно ${info.event.extendedProps.minutes} мин`
              }}
            />
          </div>
        </section>
      </main>
    </div>
  )
}
