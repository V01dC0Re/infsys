export const LESSON_STATUS_META = {
  SCHEDULED: { label: 'Запланирован', badgeClass: 'badge-scheduled', eventClass: 'lesson-scheduled' },
  RESCHEDULED: { label: 'Перенесён', badgeClass: 'badge-rescheduled', eventClass: 'lesson-rescheduled' },
  COMPLETED: { label: 'Проведён', badgeClass: 'badge-completed', eventClass: 'lesson-completed' },
  CANCELLED: { label: 'Отменён', badgeClass: 'badge-cancelled', eventClass: 'lesson-cancelled' },
}

function pad2(value) {
  return String(value).padStart(2, '0')
}

/**
 * Часовой пояс браузера в виде IANA-идентификатора. Все поля ввода и
 * календарь работают с настенным временем браузера, поэтому повторяющиеся
 * правила должны считаться в том же поясе, а не в серверном по умолчанию.
 * Фоллбэк — пояс backend по умолчанию (app.time-zone).
 */
export function browserTimeZone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'Europe/Moscow'
  } catch {
    return 'Europe/Moscow'
  }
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

export const WEEKDAYS = [
  { value: 1, short: 'Пн', label: 'Понедельник' },
  { value: 2, short: 'Вт', label: 'Вторник' },
  { value: 3, short: 'Ср', label: 'Среда' },
  { value: 4, short: 'Чт', label: 'Четверг' },
  { value: 5, short: 'Пт', label: 'Пятница' },
  { value: 6, short: 'Сб', label: 'Суббота' },
  { value: 7, short: 'Вс', label: 'Воскресенье' },
]

export function isoDayOfWeekFromDateInput(dateStr) {
  if (!dateStr) return 1
  const [year, month, day] = dateStr.split('-').map(Number)
  const date = new Date(year, month - 1, day)
  if (Number.isNaN(date.getTime())) return 1
  return ((date.getDay() + 6) % 7) + 1
}

export function getWeekdayLabel(dayOfWeek) {
  return WEEKDAYS.find((item) => item.value === Number(dayOfWeek))?.label || ''
}

export function getWeekdayShort(dayOfWeek) {
  return WEEKDAYS.find((item) => item.value === Number(dayOfWeek))?.short || ''
}

export function addDaysToDateInput(dateStr, days) {
  const [year, month, day] = dateStr.split('-').map(Number)
  const date = new Date(year, month - 1, day + days)
  return toLocalDateInput(date)
}

export function formatShortDate(dateStr) {
  if (!dateStr) return ''
  const [year, month, day] = String(dateStr).split('-')
  if (!year || !month || !day) return String(dateStr)
  return `${day}.${month}.${year}`
}

export function formatBytes(bytes) {
  const value = Number(bytes) || 0
  if (value < 1024) return `${value} Б`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} КБ`
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} МБ`
  return `${(value / (1024 * 1024 * 1024)).toFixed(2)} ГБ`
}

export function formatRecurrenceSummary(rule) {
  const type = rule?.recurrenceType || 'WEEKLY'
  const interval = Math.max(1, Number(rule?.intervalValue) || 1)
  if (type === 'INTERVAL_DAYS') {
    return interval === 1 ? 'Каждый день' : `Каждые ${interval} дн.`
  }
  if (type === 'MONTHLY') {
    return interval === 1 ? 'Раз в месяц' : `Раз в ${interval} мес.`
  }
  const days = Array.isArray(rule?.daysOfWeek) && rule.daysOfWeek.length > 0
    ? rule.daysOfWeek
    : [rule?.dayOfWeek || 1]
  const daysText = days.map((d) => getWeekdayShort(d)).filter(Boolean).join(', ')
  return interval === 1 ? daysText : `${daysText} · раз в ${interval} нед.`
}
