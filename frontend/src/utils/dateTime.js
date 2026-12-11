export const LESSON_STATUS_META = {
  SCHEDULED: { label: 'Запланирован', badgeClass: 'badge-scheduled', eventClass: 'lesson-scheduled' },
  RESCHEDULED: { label: 'Перенесён', badgeClass: 'badge-rescheduled', eventClass: 'lesson-rescheduled' },
  COMPLETED: { label: 'Проведён', badgeClass: 'badge-completed', eventClass: 'lesson-completed' },
  CANCELLED: { label: 'Отменён', badgeClass: 'badge-cancelled', eventClass: 'lesson-cancelled' },
}

export const TOPIC_PRIORITY_META = {
  HIGH: { label: 'Высокий', badgeClass: 'priority-high' },
  STANDARD: { label: 'Базовый', badgeClass: 'priority-standard' },
  OPTIONAL: { label: 'Факультативный', badgeClass: 'priority-optional' },
}

function pad2(value) {
  return String(value).padStart(2, '0')
}

export function toLocalDateInput(value) {
  const date = value instanceof Date ? value : new Date(value)
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

export function toLocalTimeInput(value) {
  const date = value instanceof Date ? value : new Date(value)
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}

export function buildIsoInterval(dateStr, timeStr, durationMinutes) {
  if (!dateStr || !timeStr) {
    return null
  }
  const [year, month, day] = dateStr.split('-').map(Number)
  const [hours, minutes] = timeStr.split(':').map(Number)
  const start = new Date(year, month - 1, day, hours, minutes, 0, 0)
  if (Number.isNaN(start.getTime())) {
    return null
  }
  const end = new Date(start.getTime() + durationMinutes * 60 * 1000)
  return {
    startAt: start.toISOString(),
    endAt: end.toISOString(),
    startDate: start,
    endDate: end,
  }
}

export function diffMinutes(start, end) {
  const startDate = start instanceof Date ? start : new Date(start)
  const endDate = end instanceof Date ? end : new Date(end)
  return Math.max(0, Math.round((endDate - startDate) / 60000))
}

export function formatTimeRange(start, end) {
  const s = start instanceof Date ? start : new Date(start)
  const e = end instanceof Date ? end : new Date(end)
  return `${pad2(s.getHours())}:${pad2(s.getMinutes())}–${pad2(e.getHours())}:${pad2(e.getMinutes())}`
}

export function formatFullDate(value) {
  const date = value instanceof Date ? value : new Date(value)
  return date.toLocaleDateString('ru-RU', {
    weekday: 'short',
    day: 'numeric',
    month: 'long',
  })
}

export function formatShortDateTime(start, end) {
  const s = start instanceof Date ? start : new Date(start)
  const day = `${pad2(s.getDate())}.${pad2(s.getMonth() + 1)}`
  return end ? `${day} ${formatTimeRange(s, end)}` : `${day} ${toLocalTimeInput(s)}`
}

export function getLocalDayRangeIso(dateStr) {
  const [year, month, day] = dateStr.split('-').map(Number)
  const start = new Date(year, month - 1, day, 0, 0, 0, 0)
  const end = new Date(year, month - 1, day + 1, 0, 0, 0, 0)
  return { from: start.toISOString(), to: end.toISOString() }
}
