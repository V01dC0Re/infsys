import { useEffect, useState } from 'react'
import {
  createLesson,
  createRecurringRule,
  createRecurringRulesBatch,
  fetchStudentCurriculum,
} from '../api/client'
import {
  WEEKDAYS,
  browserTimeZone,
  buildIsoInterval,
  diffMinutes,
  formatRecurrenceSummary,
  formatShortDate,
  formatTimeRange,
  getWeekdayShort,
  isoDayOfWeekFromDateInput,
  toLocalDateInput,
  toLocalTimeInput,
} from '../utils/dateTime'

const PRESET_DURATIONS = [30, 45, 60, 90]

const RECURRENCE_PRESETS = [
  { key: 'WEEKLY_1', label: 'Каждую неделю', type: 'WEEKLY', interval: 1 },
  { key: 'WEEKLY_2', label: 'Раз в 2 недели', type: 'WEEKLY', interval: 2 },
  { key: 'WEEKLY_N', label: 'Каждые N недель', type: 'WEEKLY', interval: 3 },
  { key: 'INTERVAL_DAYS', label: 'Каждые N дней', type: 'INTERVAL_DAYS', interval: 3 },
  { key: 'MONTHLY', label: 'Раз в месяц', type: 'MONTHLY', interval: 1 },
]

function createBlock({ id, date, time, duration, day }) {
  return {
    id,
    presetKey: 'WEEKLY_1',
    recurrenceType: 'WEEKLY',
    intervalValue: 1,
    daysOfWeek: [day],
    time,
    duration,
    date,
    endsOn: '',
    courseId: '',
    customDayTimes: false,
    perDaySchedule: {
      [day]: { time, duration, courseId: '' },
    },
  }
}

function summarizeBlock(block, courseTitleById) {
  const courseSuffix = (cid) => (cid && courseTitleById.get(String(cid)) ? ` · ${courseTitleById.get(String(cid))}` : '')

  if (block.recurrenceType === 'WEEKLY' && block.customDayTimes) {
    const intervalNote =
      block.intervalValue > 1 ? ` · раз в ${block.intervalValue} нед.` : ''
    return (
      block.daysOfWeek
        .map((dayValue) => {
          const slot = block.perDaySchedule[dayValue] || {
            time: block.time,
            duration: block.duration,
            courseId: block.courseId,
          }
          const effectiveCourse =
            slot.courseId !== undefined && slot.courseId !== ''
              ? slot.courseId
              : block.courseId
          return `${getWeekdayShort(dayValue)} ${slot.time} (${slot.duration} мин${courseSuffix(effectiveCourse)})`
        })
        .join(', ') + intervalNote
    )
  }

  const base = formatRecurrenceSummary({
    recurrenceType: block.recurrenceType,
    intervalValue: block.intervalValue,
    daysOfWeek: block.daysOfWeek,
    dayOfWeek: block.daysOfWeek[0],
  })
  return `${base} в ${block.time} (${block.duration} мин${courseSuffix(block.courseId)})`
}

export default function LessonCreateModal({
  isOpen,
  initialStart,
  initialSlotEnd,
  selectionSource = 'click',
  defaultDuration,
  students,
  onClose,
  onCreated,
  onRefreshRequested,
}) {
  const [scheduleMode, setScheduleMode] = useState('single')
  const [studentId, setStudentId] = useState('')
  const [date, setDate] = useState('')
  const [time, setTime] = useState('')
  const [duration, setDuration] = useState(60)

  const [studentCourses, setStudentCourses] = useState([])
  const [loadingCourses, setLoadingCourses] = useState(false)
  const [singleCourseId, setSingleCourseId] = useState('')
  const [fillUpcomingEmpty, setFillUpcomingEmpty] = useState(true)

  const [scheduleBlocks, setScheduleBlocks] = useState([])
  const [nextBlockSeq, setNextBlockSeq] = useState(2)

  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!isOpen) return
    const start = initialStart ? new Date(initialStart) : new Date()
    const nextDate = toLocalDateInput(start)
    const nextTime = toLocalTimeInput(start)
    const initialDay = isoDayOfWeekFromDateInput(nextDate)

    const slotLength = initialSlotEnd ? diffMinutes(start, initialSlotEnd) : defaultDuration
    const nextDuration = initialSlotEnd
      ? selectionSource === 'drag-select'
        ? Math.max(15, Math.min(360, slotLength))
        : Math.max(15, Math.min(defaultDuration || 60, slotLength))
      : (defaultDuration || 60)

    setScheduleMode('single')
    setDate(nextDate)
    setTime(nextTime)
    setDuration(nextDuration)
    setSingleCourseId('')
    setFillUpcomingEmpty(true)
    setScheduleBlocks([
      createBlock({
        id: 1,
        date: nextDate,
        time: nextTime,
        duration: nextDuration,
        day: initialDay,
      }),
    ])
    setNextBlockSeq(2)

    if (students.length > 0) {
      setStudentId(String(students[0].id))
    } else {
      setStudentId('')
    }
    setError(null)
    setSubmitting(false)
  }, [isOpen, initialStart, initialSlotEnd, selectionSource, defaultDuration, students])

  useEffect(() => {
    if (!isOpen || !studentId || typeof fetchStudentCurriculum !== 'function') {
      setStudentCourses([])
      return
    }
    let cancelled = false
    setLoadingCourses(true)
    fetchStudentCurriculum(Number(studentId))
      .then((res) => {
        if (!cancelled) {
          setStudentCourses(res?.courses || [])
        }
      })
      .catch(() => {
        if (!cancelled) {
          setStudentCourses([])
        }
      })
      .finally(() => {
        if (!cancelled) {
          setLoadingCourses(false)
        }
      })
    return () => {
      cancelled = true
    }
  }, [isOpen, studentId])

  if (!isOpen) {
    return null
  }

  const courseTitleById = new Map(studentCourses.map((course) => [String(course.id), course.title]))
  const unassignedCountByCourse = (course) =>
    (course.lessons || []).filter((item) => !item.completed && !item.lessonId).length

  const interval = buildIsoInterval(date, time, duration)
  const slotHint =
    initialStart && initialSlotEnd
      ? `${selectionSource === 'drag-select' ? 'Выбрано перетаскиванием' : 'Свободное окно'}: ${formatTimeRange(initialStart, initialSlotEnd)} (${diffMinutes(initialStart, initialSlotEnd)} мин)`
      : null

  const handleStudentChange = (nextStudentId) => {
    setStudentId(nextStudentId)
    setSingleCourseId('')
    setScheduleBlocks((prev) =>
      prev.map((block) => {
        const clearedDays = {}
        for (const [dayKey, slot] of Object.entries(block.perDaySchedule)) {
          clearedDays[dayKey] = { ...slot, courseId: '' }
        }
        return { ...block, courseId: '', perDaySchedule: clearedDays }
      }),
    )
  }

  const updateBlock = (blockId, updater) => {
    setScheduleBlocks((prev) =>
      prev.map((block) => (block.id === blockId ? updater(block) : block)),
    )
  }

  const applyPreset = (blockId, nextKey) => {
    const preset = RECURRENCE_PRESETS.find((item) => item.key === nextKey) || RECURRENCE_PRESETS[0]
    updateBlock(blockId, (block) => ({
      ...block,
      presetKey: preset.key,
      recurrenceType: preset.type,
      intervalValue: preset.interval,
      customDayTimes: preset.type === 'WEEKLY' ? block.customDayTimes : false,
    }))
  }

  const toggleWeekday = (blockId, dayValue) => {
    updateBlock(blockId, (block) => {
      if (block.daysOfWeek.includes(dayValue)) {
        if (block.daysOfWeek.length === 1) return block
        return {
          ...block,
          daysOfWeek: block.daysOfWeek.filter((d) => d !== dayValue),
        }
      }
      const nextPerDay = block.perDaySchedule[dayValue]
        ? block.perDaySchedule
        : {
            ...block.perDaySchedule,
            [dayValue]: {
              time: block.time || '10:00',
              duration: block.duration || 60,
              courseId: block.courseId || '',
            },
          }
      return {
        ...block,
        daysOfWeek: [...block.daysOfWeek, dayValue].sort((a, b) => a - b),
        perDaySchedule: nextPerDay,
      }
    })
  }

  const updateDaySlot = (blockId, dayValue, patch) => {
    updateBlock(blockId, (block) => {
      const current = block.perDaySchedule[dayValue] || {
        time: block.time || '10:00',
        duration: block.duration || 60,
        courseId: block.courseId || '',
      }
      return {
        ...block,
        perDaySchedule: {
          ...block.perDaySchedule,
          [dayValue]: { ...current, ...patch },
        },
      }
    })
  }

  const handleToggleCustomDayTimes = (blockId, enabled) => {
    updateBlock(blockId, (block) => {
      if (!enabled) {
        return { ...block, customDayTimes: false }
      }
      const nextPerDay = { ...block.perDaySchedule }
      for (const dayValue of block.daysOfWeek) {
        if (!nextPerDay[dayValue]) {
          nextPerDay[dayValue] = {
            time: block.time || '10:00',
            duration: block.duration || 60,
            courseId: block.courseId || '',
          }
        } else if (nextPerDay[dayValue].courseId === undefined) {
          nextPerDay[dayValue] = {
            ...nextPerDay[dayValue],
            courseId: block.courseId || '',
          }
        }
      }
      return { ...block, customDayTimes: true, perDaySchedule: nextPerDay }
    })
  }

  const handleBlockDateChange = (blockId, nextDate) => {
    updateBlock(blockId, (block) => {
      if (!nextDate || block.daysOfWeek.length > 1) {
        return { ...block, date: nextDate }
      }
      const nextDay = isoDayOfWeekFromDateInput(nextDate)
      return {
        ...block,
        date: nextDate,
        daysOfWeek: [nextDay],
        perDaySchedule: {
          ...block.perDaySchedule,
          [nextDay]: block.perDaySchedule[nextDay] || {
            time: block.time || '10:00',
            duration: block.duration || 60,
            courseId: block.courseId || '',
          },
        },
      }
    })
  }

  const handleAddBlock = () => {
    const templateBlock = scheduleBlocks[scheduleBlocks.length - 1]
    const baseDate = templateBlock?.date || date
    const fallbackDay = isoDayOfWeekFromDateInput(baseDate)
    const usedDays = new Set(scheduleBlocks.flatMap((b) => b.daysOfWeek))
    const unusedDay = WEEKDAYS.find((d) => !usedDays.has(d.value))?.value ?? fallbackDay

    setScheduleBlocks((prev) => [
      ...prev,
      createBlock({
        id: nextBlockSeq,
        date: baseDate,
        time: templateBlock?.time || time || '10:00',
        duration: templateBlock?.duration || duration || 60,
        day: unusedDay,
      }),
    ])
    setNextBlockSeq((n) => n + 1)
  }

  const handleRemoveBlock = (blockId) => {
    setScheduleBlocks((prev) => (prev.length <= 1 ? prev : prev.filter((b) => b.id !== blockId)))
  }

  const handleSubmit = async (event) => {
    event.preventDefault()
    if (!studentId) {
      setError({ message: 'Выберите ученика' })
      return
    }

    setSubmitting(true)
    setError(null)
    try {
      if (scheduleMode === 'recurring') {
        const payloads = []
        for (const block of scheduleBlocks) {
          if (!block.date) {
            setError({ message: 'Укажите дату начала для каждого графика' })
            setSubmitting(false)
            return
          }
          if (block.recurrenceType === 'WEEKLY' && block.customDayTimes) {
            const grouped = new Map()
            for (const dayValue of block.daysOfWeek) {
              const slot = block.perDaySchedule[dayValue] || {
                time: block.time,
                duration: block.duration,
                courseId: block.courseId,
              }
              if (!slot.time || (Number(slot.duration) || 0) <= 0) {
                setError({
                  message: `Укажите время и длительность для дня ${getWeekdayShort(dayValue)}`,
                })
                setSubmitting(false)
                return
              }
              const effectiveCourseId =
                slot.courseId !== undefined && slot.courseId !== ''
                  ? Number(slot.courseId)
                  : block.courseId
                    ? Number(block.courseId)
                    : null
              const groupKey = `${slot.time}|${Number(slot.duration)}|${effectiveCourseId ?? ''}`
              if (!grouped.has(groupKey)) {
                grouped.set(groupKey, {
                  studentId: Number(studentId),
                  courseId: effectiveCourseId,
                  recurrenceType: 'WEEKLY',
                  intervalValue: Number(block.intervalValue) || 1,
                  daysOfWeek: [],
                  dayOfWeek: dayValue,
                  localTime: slot.time,
                  timezone: browserTimeZone(),
                  durationMinutes: Number(slot.duration),
                  startsOn: block.date,
                  endsOn: block.endsOn || null,
                })
              }
              grouped.get(groupKey).daysOfWeek.push(dayValue)
            }
            for (const entry of grouped.values()) {
              payloads.push({ ...entry, dayOfWeek: entry.daysOfWeek[0] })
            }
          } else {
            if (!block.time || (Number(block.duration) || 0) <= 0) {
              setError({ message: 'Укажите корректные время и длительность' })
              setSubmitting(false)
              return
            }
            payloads.push({
              studentId: Number(studentId),
              courseId: block.courseId ? Number(block.courseId) : null,
              recurrenceType: block.recurrenceType,
              intervalValue: Number(block.intervalValue) || 1,
              daysOfWeek: block.recurrenceType === 'WEEKLY' ? block.daysOfWeek : undefined,
              dayOfWeek:
                block.recurrenceType === 'WEEKLY'
                  ? block.daysOfWeek[0]
                  : isoDayOfWeekFromDateInput(block.date),
              localTime: block.time,
              timezone: browserTimeZone(),
              durationMinutes: Number(block.duration),
              startsOn: block.date,
              endsOn: block.endsOn || null,
            })
          }
        }

        if (payloads.length === 1) {
          await createRecurringRule(payloads[0])
        } else {
          await createRecurringRulesBatch(payloads)
        }
      } else {
        if (!interval || duration <= 0) {
          setError({ message: 'Укажите корректные дату, время и длительность' })
          setSubmitting(false)
          return
        }
        await createLesson({
          studentId: Number(studentId),
          startAt: interval.startAt,
          endAt: interval.endAt,
          courseId: singleCourseId ? Number(singleCourseId) : null,
          fillUpcomingEmpty: singleCourseId ? fillUpcomingEmpty : false,
        })
      }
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
        className="modal modal-wide"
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

          <div className="segmented segmented-full" role="group" aria-label="Тип записи">
            <button
              type="button"
              className={scheduleMode === 'single' ? 'seg-btn seg-active' : 'seg-btn'}
              onClick={() => {
                setError(null)
                setScheduleMode('single')
              }}
              disabled={submitting}
            >
              Разовое занятие
            </button>
            <button
              type="button"
              className={scheduleMode === 'recurring' ? 'seg-btn seg-active' : 'seg-btn'}
              onClick={() => {
                setError(null)
                setScheduleMode('recurring')
              }}
              disabled={submitting}
            >
              Повторять по расписанию
            </button>
          </div>

          <label className="field">
            <span>Ученик</span>
            <select
              value={studentId}
              onChange={(event) => handleStudentChange(event.target.value)}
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

          {scheduleMode === 'single' ? (
            <>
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

              {studentCourses.length > 0 && (
                <div className="stack-sm">
                  <label className="field">
                    <span>Курс ученика (подставит следующую свободную тему)</span>
                    <select
                      value={singleCourseId}
                      onChange={(event) => setSingleCourseId(event.target.value)}
                      disabled={submitting || loadingCourses}
                    >
                      <option value="">Без привязки к курсу</option>
                      {studentCourses.map((course) => (
                        <option key={course.id} value={course.id}>
                          {course.title} (свободных тем: {unassignedCountByCourse(course)})
                        </option>
                      ))}
                    </select>
                  </label>
                  {singleCourseId && (
                    <label className="toggle-row">
                      <input
                        type="checkbox"
                        checked={fillUpcomingEmpty}
                        onChange={(event) => setFillUpcomingEmpty(event.target.checked)}
                        disabled={submitting}
                      />
                      <span>Продолжить выстраивать темы этого курса на последующие пустые занятия</span>
                    </label>
                  )}
                </div>
              )}

              {interval && (
                <p className="interval-preview">
                  Итоговый интервал: <strong>{formatTimeRange(interval.startDate, interval.endDate)}</strong>
                </p>
              )}
            </>
          ) : (
            <div className="stack-sm">
              {scheduleBlocks.map((block, blockIndex) => {
                const showBlockHeader = scheduleBlocks.length > 1
                const blockSummary = summarizeBlock(block, courseTitleById)
                const blockAriaSuffix = showBlockHeader ? ` (график ${blockIndex + 1})` : ''
                return (
                  <div
                    key={block.id}
                    className={showBlockHeader ? 'schedule-block-card' : 'stack-sm'}
                  >
                    {showBlockHeader && (
                      <div className="section-head">
                        <strong>График #{blockIndex + 1}</strong>
                        <button
                          type="button"
                          className="text-button danger-text-button"
                          onClick={() => handleRemoveBlock(block.id)}
                          disabled={submitting}
                        >
                          Убрать график
                        </button>
                      </div>
                    )}

                    <div className="field-row">
                      <label className="field">
                        <span>Частота повторения{blockAriaSuffix}</span>
                        <select
                          value={block.presetKey}
                          onChange={(event) => applyPreset(block.id, event.target.value)}
                          disabled={submitting}
                        >
                          {RECURRENCE_PRESETS.map((preset) => (
                            <option key={preset.key} value={preset.key}>
                              {preset.label}
                            </option>
                          ))}
                        </select>
                      </label>
                      {(block.presetKey === 'WEEKLY_N' ||
                        block.presetKey === 'INTERVAL_DAYS' ||
                        block.presetKey === 'MONTHLY') && (
                        <label className="field">
                          <span>
                            {block.presetKey === 'INTERVAL_DAYS'
                              ? 'Каждые (дней)'
                              : block.presetKey === 'MONTHLY'
                                ? 'Каждые (мес.)'
                                : 'Каждые (нед.)'}
                          </span>
                          <input
                            type="number"
                            min="1"
                            max={block.presetKey === 'INTERVAL_DAYS' ? 365 : 12}
                            value={block.intervalValue}
                            onChange={(event) =>
                              updateBlock(block.id, (prev) => ({
                                ...prev,
                                intervalValue: Math.max(1, Number(event.target.value) || 1),
                              }))
                            }
                            disabled={submitting}
                          />
                        </label>
                      )}
                    </div>

                    {studentCourses.length > 0 && !(block.recurrenceType === 'WEEKLY' && block.customDayTimes) && (
                      <label className="field">
                        <span>Курс для этого графика{blockAriaSuffix}</span>
                        <select
                          value={block.courseId}
                          onChange={(event) =>
                            updateBlock(block.id, (prev) => ({ ...prev, courseId: event.target.value }))
                          }
                          disabled={submitting || loadingCourses}
                        >
                          <option value="">Без привязки к курсу</option>
                          {studentCourses.map((course) => (
                            <option key={course.id} value={course.id}>
                              {course.title} (свободных тем: {unassignedCountByCourse(course)})
                            </option>
                          ))}
                        </select>
                      </label>
                    )}

                    {block.recurrenceType === 'WEEKLY' && (
                      <>
                        <div className="field">
                          <span>Дни недели (выберите один или несколько, напр. Пн и Ср)</span>
                          <div className="chips" role="group" aria-label={`Дни недели${blockAriaSuffix}`}>
                            {WEEKDAYS.map((day) => {
                              const active = block.daysOfWeek.includes(day.value)
                              return (
                                <button
                                  key={day.value}
                                  type="button"
                                  className={active ? 'chip chip-active' : 'chip'}
                                  onClick={() => toggleWeekday(block.id, day.value)}
                                  disabled={submitting}
                                >
                                  {day.short}
                                </button>
                              )
                            })}
                          </div>
                        </div>

                        {block.daysOfWeek.length > 1 && (
                          <label className="toggle-row">
                            <input
                              type="checkbox"
                              checked={block.customDayTimes}
                              onChange={(event) =>
                                handleToggleCustomDayTimes(block.id, event.target.checked)
                              }
                              disabled={submitting}
                            />
                            <span>Разное время, длительность или курс по дням</span>
                          </label>
                        )}

                        {block.customDayTimes && (
                          <div className="weekday-slots-list">
                            {block.daysOfWeek.map((dayValue) => {
                              const slot = block.perDaySchedule[dayValue] || {
                                time: block.time || '10:00',
                                duration: block.duration || 60,
                                courseId: block.courseId || '',
                              }
                              const slotLabel = getWeekdayShort(dayValue)
                              return (
                                <div
                                  key={dayValue}
                                  className={
                                    studentCourses.length > 0
                                      ? 'weekday-slot-row weekday-slot-row-with-course'
                                      : 'weekday-slot-row'
                                  }
                                >
                                  <span className="weekday-slot-name">{slotLabel}</span>
                                  <input
                                    type="time"
                                    value={slot.time}
                                    onChange={(event) =>
                                      updateDaySlot(block.id, dayValue, { time: event.target.value })
                                    }
                                    disabled={submitting}
                                    aria-label={`Время для ${slotLabel}`}
                                    required
                                  />
                                  <input
                                    type="number"
                                    min="15"
                                    max="360"
                                    step="5"
                                    value={slot.duration}
                                    onChange={(event) =>
                                      updateDaySlot(block.id, dayValue, {
                                        duration: Math.max(5, Number(event.target.value) || 5),
                                      })
                                    }
                                    disabled={submitting}
                                    aria-label={`Длительность для ${slotLabel}`}
                                    required
                                  />
                                  {studentCourses.length > 0 ? (
                                    <select
                                      value={slot.courseId ?? ''}
                                      onChange={(event) =>
                                        updateDaySlot(block.id, dayValue, { courseId: event.target.value })
                                      }
                                      disabled={submitting}
                                      aria-label={`Курс для ${slotLabel}`}
                                    >
                                      <option value="">Без курса</option>
                                      {studentCourses.map((course) => (
                                        <option key={course.id} value={course.id}>
                                          {course.title}
                                        </option>
                                      ))}
                                    </select>
                                  ) : (
                                    <span className="rule-meta">мин</span>
                                  )}
                                </div>
                              )
                            })}
                          </div>
                        )}
                      </>
                    )}

                    <div className="field-row">
                      {!(block.recurrenceType === 'WEEKLY' && block.customDayTimes) && (
                        <label className="field">
                          <span>Время</span>
                          <input
                            type="time"
                            value={block.time}
                            onChange={(event) =>
                              updateBlock(block.id, (prev) => ({ ...prev, time: event.target.value }))
                            }
                            disabled={submitting}
                            required
                          />
                        </label>
                      )}
                      <label className="field">
                        <span>Действует с</span>
                        <input
                          type="date"
                          value={block.date}
                          onChange={(event) => handleBlockDateChange(block.id, event.target.value)}
                          disabled={submitting}
                          required
                        />
                      </label>
                      <label className="field">
                        <span>По дату (необяз.)</span>
                        <input
                          type="date"
                          value={block.endsOn}
                          min={block.date || undefined}
                          onChange={(event) =>
                            updateBlock(block.id, (prev) => ({ ...prev, endsOn: event.target.value }))
                          }
                          disabled={submitting}
                        />
                      </label>
                    </div>

                    {!(block.recurrenceType === 'WEEKLY' && block.customDayTimes) && (
                      <div className="field">
                        <span>Длительность, мин</span>
                        <div className="chips">
                          {PRESET_DURATIONS.map((minutes) => (
                            <button
                              key={minutes}
                              type="button"
                              className={minutes === block.duration ? 'chip chip-active' : 'chip'}
                              onClick={() =>
                                updateBlock(block.id, (prev) => ({ ...prev, duration: minutes }))
                              }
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
                            value={block.duration}
                            onChange={(event) =>
                              updateBlock(block.id, (prev) => ({
                                ...prev,
                                duration: Math.max(5, Number(event.target.value) || 5),
                              }))
                            }
                            disabled={submitting}
                            aria-label={`Своя длительность в минутах${blockAriaSuffix}`}
                          />
                        </div>
                      </div>
                    )}

                    {block.date && (
                      <p className="interval-preview">
                        График{showBlockHeader ? ` #${blockIndex + 1}` : ''}: <strong>{blockSummary}</strong>,
                        с {formatShortDate(block.date)}
                        {block.endsOn ? ` по ${formatShortDate(block.endsOn)}` : ' · на 90 дней вперёд'}
                      </p>
                    )}
                  </div>
                )
              })}

              <button
                type="button"
                className="ghost-button"
                onClick={handleAddBlock}
                disabled={submitting}
              >
                + Добавить график (другой курс или периодичность)
              </button>
            </div>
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
              {submitting
                ? 'Создаю…'
                : scheduleMode === 'recurring'
                  ? 'Создать правило'
                  : 'Назначить урок'}
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
