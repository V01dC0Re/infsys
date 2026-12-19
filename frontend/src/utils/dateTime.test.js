import { describe, expect, it } from 'vitest'
import {
  browserTimeZone,
  buildIsoInterval,
  diffMinutes,
  formatTimeRange,
  getLocalDayRangeIso,
  toLocalDateInput,
  toLocalTimeInput,
} from './dateTime'

describe('toLocalDateInput / toLocalTimeInput', () => {
  it('форматирует локальные дату и время с ведущими нулями', () => {
    const date = new Date(2026, 0, 5, 7, 3, 0, 0)
    expect(toLocalDateInput(date)).toBe('2026-01-05')
    expect(toLocalTimeInput(date)).toBe('07:03')
  })
})

describe('buildIsoInterval', () => {
  it('строит интервал из локальных даты, времени и длительности', () => {
    const result = buildIsoInterval('2026-03-10', '14:30', 90)
    expect(result).not.toBeNull()
    const start = new Date(result.startAt)
    const end = new Date(result.endAt)
    expect(diffMinutes(start, end)).toBe(90)
    expect(start.getHours()).toBe(14)
    expect(start.getMinutes()).toBe(30)
  })

  it('возвращает null при неполных данных', () => {
    expect(buildIsoInterval('', '14:30', 60)).toBeNull()
    expect(buildIsoInterval('2026-03-10', '', 60)).toBeNull()
  })
})

describe('diffMinutes', () => {
  it('не отдаёт отрицательное значение', () => {
    const start = new Date(2026, 4, 1, 12, 0)
    const end = new Date(2026, 4, 1, 11, 0)
    expect(diffMinutes(start, end)).toBe(0)
  })
})

describe('formatTimeRange', () => {
  it('форматирует интервал через тире', () => {
    const start = new Date(2026, 4, 1, 9, 5)
    const end = new Date(2026, 4, 1, 10, 35)
    expect(formatTimeRange(start, end)).toBe('09:05–10:35')
  })
})

describe('getLocalDayRangeIso', () => {
  it('возвращает ровно сутки от начала локального дня', () => {
    const { from, to } = getLocalDayRangeIso('2026-07-01')
    expect(diffMinutes(from, to)).toBe(24 * 60)
    expect(new Date(from).getHours()).toBe(0)
  })
})

describe('browserTimeZone', () => {
  it('возвращает IANA-идентификатор пояса браузера', () => {
    const zone = browserTimeZone()
    expect(typeof zone).toBe('string')
    expect(zone.length).toBeGreaterThan(0)
    expect(Intl.DateTimeFormat().resolvedOptions().timeZone).toBe(zone)
  })
})
