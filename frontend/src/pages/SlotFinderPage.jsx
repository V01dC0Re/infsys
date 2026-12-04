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
  const [slots, setSlots] = useState([])
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const calendarRef = useRef(null)
  const requestId = useRef(0)

  useEffect(() => {
    if (!range || rangeTooWide(range.from, range.to)) {
      setSlots([])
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
        if (current === requestId.current) setSlots(result.slots)
      })
      .catch((requestError) => {
        if (current === requestId.current) {
          setError(requestError.message)
          setSlots([])
        }
      })
      .finally(() => {
        if (current === requestId.current) setLoading(false)
      })
  }, [range, duration])

  const events = slots.map((slot) => ({
    id: slot.startAt,
    start: slot.startAt,
    end: slot.endAt,
    title: `Свободно · ${slot.minutes} мин`,
    backgroundColor: '#e8f3ea',
    borderColor: '#4a7c59',
    textColor: '#1f1f1f',
    extendedProps: { free: true },
  }))

  return (
    <main className="page">
      <h1>Подбор свободных окон</h1>
      <p className="hint">
        Зелёным показаны свободные интервалы с учётом занятых уроков и буфера между ними. Рабочий день:
        08:00–23:00.
      </p>

      <div className="filters">
        <label>
          Длительность, мин
          <input
            type="number"
            min="15"
            step="15"
            value={duration}
            onChange={(event) => setDuration(Number(event.target.value))}
            required
          />
        </label>
        <span className="status">{loading ? 'Ищу окна…' : `Найдено интервалов: ${slots.length}`}</span>
      </div>

      {error && <p className="error">{error}</p>}

      <div className="calendar">
        <FullCalendar
          ref={calendarRef}
          plugins={[timeGridPlugin]}
          initialView="timeGridWeek"
          locale={ruLocale}
          headerToolbar={{ left: 'prev,next today', center: 'title', right: '' }}
          allDaySlot={false}
          slotMinTime="08:00:00"
          slotMaxTime="23:00:00"
          slotDuration="00:30:00"
          height="auto"
          nowIndicator
          events={events}
          datesSet={(info) => setRange({ from: info.start, to: info.end })}
          eventClick={(info) => {
            window.alert(`Свободно: ${info.event.start.toLocaleString('ru-RU')} — ${info.event.end.toLocaleTimeString('ru-RU')}`)
          }}
        />
      </div>
    </main>
  )
}
