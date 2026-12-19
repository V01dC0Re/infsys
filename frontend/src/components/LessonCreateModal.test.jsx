import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import LessonCreateModal from './LessonCreateModal'

vi.mock('../api/client', () => ({
  createLesson: vi.fn(),
  createRecurringRule: vi.fn(),
  createRecurringRulesBatch: vi.fn(),
  fetchStudentCurriculum: vi.fn(),
}))

const api = await import('../api/client')

const SAMPLE_COURSES = [
  {
    id: 101,
    title: 'Алгебра',
    lessons: [
      { id: 1, title: 'А1', completed: false, lessonId: null },
      { id: 2, title: 'А2', completed: false, lessonId: null },
      { id: 3, title: 'А3', completed: true, lessonId: 5 },
    ],
  },
  {
    id: 102,
    title: 'Геометрия',
    lessons: [
      { id: 4, title: 'Г1', completed: false, lessonId: null },
    ],
  },
]

describe('LessonCreateModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.fetchStudentCurriculum.mockResolvedValue({
      studentId: 3,
      courses: [],
      upcomingLessons: [],
    })
  })

  it('подставляет точное время и длительность после выделения мышью в календаре', async () => {
    api.createLesson.mockResolvedValue({ id: 10 })
    const onCreated = vi.fn()
    const user = userEvent.setup()

    render(
      <LessonCreateModal
        isOpen
        initialStart="2026-12-21T14:00:00"
        initialSlotEnd="2026-12-21T15:30:00"
        selectionSource="drag-select"
        defaultDuration={60}
        students={[{ id: 3, displayName: 'София Петрова' }]}
        onClose={vi.fn()}
        onCreated={onCreated}
        onRefreshRequested={vi.fn()}
      />,
    )

    expect(screen.getByDisplayValue('14:00')).toBeInTheDocument()
    expect(screen.getByLabelText('Своя длительность в минутах')).toHaveValue(90)

    await user.click(screen.getByRole('button', { name: 'Назначить урок' }))
    await waitFor(() => expect(api.createLesson).toHaveBeenCalled())
    expect(onCreated).toHaveBeenCalled()
  })

  it('позволяет при разовом создании выбрать курс и автозаполнение следующих пустых занятий', async () => {
    api.fetchStudentCurriculum.mockResolvedValue({
      studentId: 3,
      courses: SAMPLE_COURSES,
      upcomingLessons: [],
    })
    api.createLesson.mockResolvedValue({ id: 11 })
    const onCreated = vi.fn()
    const user = userEvent.setup()

    render(
      <LessonCreateModal
        isOpen
        initialStart="2026-12-21T14:00:00"
        initialSlotEnd={null}
        defaultDuration={60}
        students={[{ id: 3, displayName: 'София Петрова' }]}
        onClose={vi.fn()}
        onCreated={onCreated}
        onRefreshRequested={vi.fn()}
      />,
    )

    const courseSelect = await screen.findByLabelText(/Курс ученика/)
    await user.selectOptions(courseSelect, '101')

    expect(
      screen.getByLabelText('Продолжить выстраивать темы этого курса на последующие пустые занятия'),
    ).toBeChecked()

    await user.click(screen.getByRole('button', { name: 'Назначить урок' }))

    await waitFor(() => {
      expect(api.createLesson).toHaveBeenCalledWith(
        expect.objectContaining({
          studentId: 3,
          courseId: 101,
          fillUpcomingEmpty: true,
        }),
      )
    })
    expect(onCreated).toHaveBeenCalled()
  })

  it('создаёт регулярное расписание по нескольким дням (Пн и Ср) с разными часами через batch', async () => {
    api.createRecurringRulesBatch.mockResolvedValue({ rules: [{ id: 1 }, { id: 2 }], generatedCount: 24 })
    const onCreated = vi.fn()
    const user = userEvent.setup()

    // 2026-12-21 — понедельник
    render(
      <LessonCreateModal
        isOpen
        initialStart="2026-12-21T16:00:00"
        initialSlotEnd={null}
        defaultDuration={60}
        students={[{ id: 3, displayName: 'София Петрова' }]}
        onClose={vi.fn()}
        onCreated={onCreated}
        onRefreshRequested={vi.fn()}
      />,
    )

    await user.click(screen.getByRole('button', { name: 'Повторять по расписанию' }))
    await user.click(screen.getByRole('button', { name: 'Ср' }))
    await user.click(screen.getByLabelText('Разное время, длительность или курс по дням'))

    const wedTime = screen.getByLabelText('Время для Ср')
    await user.clear(wedTime)
    await user.type(wedTime, '18:30')

    await user.click(screen.getByRole('button', { name: 'Создать правило' }))

    await waitFor(() => {
      expect(api.createRecurringRulesBatch).toHaveBeenCalledWith([
        expect.objectContaining({
          studentId: 3,
          recurrenceType: 'WEEKLY',
          daysOfWeek: [1],
          localTime: '16:00',
          timezone: expect.any(String),
          durationMinutes: 60,
        }),
        expect.objectContaining({
          studentId: 3,
          recurrenceType: 'WEEKLY',
          daysOfWeek: [3],
          localTime: '18:30',
          timezone: expect.any(String),
          durationMinutes: 60,
        }),
      ])
    })
    expect(onCreated).toHaveBeenCalled()
  })

  it('поддерживает несколько графиков с разными курсами и периодичностью (Вт+Ср Алгебра, Пт раз в 2 нед. Геометрия)', async () => {
    api.fetchStudentCurriculum.mockResolvedValue({
      studentId: 3,
      courses: SAMPLE_COURSES,
      upcomingLessons: [],
    })
    api.createRecurringRulesBatch.mockResolvedValue({ rules: [{ id: 1 }, { id: 2 }], generatedCount: 16 })
    const onCreated = vi.fn()
    const user = userEvent.setup()

    // 2026-12-22 — вторник
    render(
      <LessonCreateModal
        isOpen
        initialStart="2026-12-22T17:00:00"
        initialSlotEnd={null}
        defaultDuration={60}
        students={[{ id: 3, displayName: 'София Петрова' }]}
        onClose={vi.fn()}
        onCreated={onCreated}
        onRefreshRequested={vi.fn()}
      />,
    )

    await user.click(screen.getByRole('button', { name: 'Повторять по расписанию' }))
    await screen.findByText(/Алгебра \(свободных тем: 2\)/)

    // График #1: Вт + Ср — Алгебра еженедельно
    await user.selectOptions(screen.getByLabelText(/Курс для этого графика/), '101')
    await user.click(screen.getByRole('button', { name: 'Ср' }))

    // Добавляем второй график с другой периодичностью и другим курсом
    await user.click(screen.getByRole('button', { name: /\+ Добавить график/ }))

    await user.selectOptions(screen.getByLabelText('Частота повторения (график 2)'), 'WEEKLY_2')
    await user.selectOptions(screen.getByLabelText('Курс для этого графика (график 2)'), '102')

    const block2Days = screen.getByRole('group', { name: 'Дни недели (график 2)' })
    await user.click(block2Days.querySelector('button:nth-child(5)')) // Пт
    await user.click(block2Days.querySelector('button:nth-child(1)')) // убираем Пн

    await user.click(screen.getByRole('button', { name: 'Создать правило' }))

    await waitFor(() => {
      expect(api.createRecurringRulesBatch).toHaveBeenCalledWith([
        expect.objectContaining({
          studentId: 3,
          courseId: 101,
          recurrenceType: 'WEEKLY',
          intervalValue: 1,
          daysOfWeek: [2, 3],
          localTime: '17:00',
        }),
        expect.objectContaining({
          studentId: 3,
          courseId: 102,
          recurrenceType: 'WEEKLY',
          intervalValue: 2,
          daysOfWeek: [5],
          localTime: '17:00',
        }),
      ])
    })
    expect(onCreated).toHaveBeenCalled()
  })
})
