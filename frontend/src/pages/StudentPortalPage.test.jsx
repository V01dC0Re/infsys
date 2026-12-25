import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import StudentPortalPage from './StudentPortalPage'

vi.mock('@fullcalendar/react', () => ({
  default: function MockCalendar({ events, eventClick }) {
    return (
      <div data-testid="student-calendar">
        {events.map((ev) => (
          <button
            key={ev.id}
            type="button"
            onClick={() => eventClick?.({ event: { extendedProps: ev.extendedProps } })}
          >
            {ev.extendedProps.tutorEmail}
          </button>
        ))}
      </div>
    )
  },
}))

vi.mock('../api/client', () => ({
  attachToStudentPortal: vi.fn(),
  fetchStudentPortal: vi.fn(),
  detachPortalProfile: vi.fn(),
  fetchPortalMaterialBlob: vi.fn(),
  getPortalMaterialFileUrl: vi.fn((id, pt, dl) => `/api/v1/portal/materials/${id}/file?portalToken=${pt}&download=${dl}`),
  fetchMaterialBlob: vi.fn(),
  getMaterialFileUrl: vi.fn(),
}))

const api = await import('../api/client')

describe('StudentPortalPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('открывает портал по ссылке, показывает детали и материалы при клике по уроку и добавляет второго репетитора', async () => {
    api.attachToStudentPortal
      .mockResolvedValueOnce({
        portalToken: 'portal-1',
        profiles: [
          { studentId: 2, studentName: 'Марк Ким', tutorId: 1, tutorEmail: 'math@example.test' },
        ],
        lessons: [
          {
            id: 10,
            studentId: 2,
            studentName: 'Марк Ким',
            tutorId: 1,
            tutorEmail: 'math@example.test',
            startAt: '2026-12-25T12:00:00Z',
            endAt: '2026-12-25T13:00:00Z',
            status: 'SCHEDULED',
            topics: [{ id: 1, courseId: 5, courseTitle: 'Алгебра', title: 'Уравнения', completed: false }],
          },
        ],
        courses: [
          {
            id: 5,
            studentId: 2,
            studentName: 'Марк Ким',
            tutorId: 1,
            tutorEmail: 'math@example.test',
            title: 'Алгебра',
            description: 'База',
            materials: [
              { id: 77, originalName: 'formulas.pdf', mimeType: 'application/pdf', sizeBytes: 1024, previewable: true, inherited: true },
            ],
            lessons: [
              {
                id: 1,
                position: 0,
                title: 'Уравнения',
                description: 'Разбор линейных и квадратных уравнений',
                completed: false,
                materials: [
                  { id: 78, originalName: 'tasks.txt', mimeType: 'text/plain', sizeBytes: 512, previewable: true, inherited: false },
                ],
                assignedLesson: {
                  id: 10,
                  startAt: '2026-12-25T12:00:00Z',
                  endAt: '2026-12-25T13:00:00Z',
                  status: 'SCHEDULED',
                },
              },
            ],
          },
        ],
      })
      .mockResolvedValueOnce({
        portalToken: 'portal-1',
        profiles: [
          { studentId: 2, studentName: 'Марк Ким', tutorId: 1, tutorEmail: 'math@example.test' },
          { studentId: 9, studentName: 'Марк Ким', tutorId: 2, tutorEmail: 'eng@example.test' },
        ],
        lessons: [
          {
            id: 10,
            studentId: 2,
            studentName: 'Марк Ким',
            tutorId: 1,
            tutorEmail: 'math@example.test',
            startAt: '2026-12-25T12:00:00Z',
            endAt: '2026-12-25T13:00:00Z',
            status: 'SCHEDULED',
            topics: [{ id: 1, courseId: 5, courseTitle: 'Алгебра', title: 'Уравнения', completed: false }],
          },
          {
            id: 11,
            studentId: 9,
            studentName: 'Марк Ким',
            tutorId: 2,
            tutorEmail: 'eng@example.test',
            startAt: '2026-12-26T14:00:00Z',
            endAt: '2026-12-26T15:00:00Z',
            status: 'SCHEDULED',
            topics: [],
          },
        ],
        courses: [
          {
            id: 5,
            studentId: 2,
            studentName: 'Марк Ким',
            tutorId: 1,
            tutorEmail: 'math@example.test',
            title: 'Алгебра',
            description: 'База',
            materials: [],
            lessons: [],
          },
          {
            id: 6,
            studentId: 9,
            studentName: 'Марк Ким',
            tutorId: 2,
            tutorEmail: 'eng@example.test',
            title: 'Английский',
            description: null,
            materials: [],
            lessons: [],
          },
        ],
      })

    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/s/share-math']}>
        <Routes>
          <Route path="/s/:token" element={<StudentPortalPage />} />
        </Routes>
      </MemoryRouter>,
    )

    expect(await screen.findByText('formulas.pdf')).toBeInTheDocument()
    expect(screen.getByText('tasks.txt')).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Скачать' })).toHaveLength(2)

    // Клик по занятию в календаре открывает красивую модалку с описанием и материалами
    const calButton = screen.getByTestId('student-calendar').querySelector('button')
    await user.click(calButton)
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('Темы и материалы на этом занятии (1)')).toBeInTheDocument()
    expect(within(dialog).getByText('Разбор линейных и квадратных уравнений')).toBeInTheDocument()
    await user.click(within(dialog).getAllByRole('button', { name: 'Закрыть' })[0])

    // Добавляем второго репетитора с strictMerge: true
    await user.type(screen.getByLabelText('Ссылка или код от репетитора'), 'http://localhost:5173/s/share-eng')
    await user.click(screen.getByRole('button', { name: 'Добавить' }))

    await waitFor(() =>
      expect(api.attachToStudentPortal).toHaveBeenLastCalledWith(
        expect.objectContaining({
          tokenOrUrl: 'http://localhost:5173/s/share-eng',
          portalToken: 'portal-1',
          strictMerge: true,
        }),
      ),
    )

    expect(await screen.findByText('Английский')).toBeInTheDocument()
    expect(screen.getAllByText('eng@example.test').length).toBeGreaterThanOrEqual(1)
  })
})
