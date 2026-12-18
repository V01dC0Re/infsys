import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PreparationPage from './PreparationPage'

vi.mock('../api/client', () => ({
  fetchPreparation: vi.fn(),
  updateLessonPreparation: vi.fn(),
}))

const api = await import('../api/client')

describe('PreparationPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('показывает готовность дня и переключает пункты чек-листа', async () => {
    const initialLesson = {
      id: 12,
      studentId: 1,
      studentName: 'София Петрова',
      startAt: '2026-12-18T10:00:00Z',
      endAt: '2026-12-18T11:00:00Z',
      status: 'SCHEDULED',
      version: 2,
      homeworkChecked: true,
      materialsReady: false,
      linksAttached: false,
      homeworkFormulated: false,
      completedCount: 1,
      topics: [{ id: 100, title: 'Производная', position: 0, lessonPosition: 0, completed: false }],
    }

    api.fetchPreparation
      .mockResolvedValueOnce({
        date: '2026-12-18',
        timeZone: 'Europe/Moscow',
        totalLessons: 1,
        completedChecks: 1,
        totalChecks: 4,
        readinessPercent: 25,
        lessons: [initialLesson],
      })
      .mockResolvedValueOnce({
        date: '2026-12-18',
        timeZone: 'Europe/Moscow',
        totalLessons: 1,
        completedChecks: 2,
        totalChecks: 4,
        readinessPercent: 50,
        lessons: [{ ...initialLesson, version: 3, materialsReady: true, completedCount: 2 }],
      })
    api.updateLessonPreparation.mockResolvedValue({
      ...initialLesson,
      version: 3,
      materialsReady: true,
      completedCount: 2,
    })

    const user = userEvent.setup()
    render(
      <MemoryRouter>
        <PreparationPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('София Петрова')).toBeInTheDocument()
    expect(screen.getByText('Готовность 25%')).toBeInTheDocument()
    expect(screen.getByText('Производная')).toBeInTheDocument()

    const checkbox = screen.getByLabelText('Материалы подготовлены')
    await user.click(checkbox)

    await waitFor(() => {
      expect(api.updateLessonPreparation).toHaveBeenCalledWith(12, {
        version: 2,
        homeworkChecked: true,
        materialsReady: true,
        linksAttached: false,
        homeworkFormulated: false,
      })
    })

    expect(await screen.findByText('Готовность 50%')).toBeInTheDocument()
  })
})
