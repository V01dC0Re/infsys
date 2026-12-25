import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import StudentPortalPage from './StudentPortalPage'

vi.mock('@fullcalendar/react', () => ({
  default: function MockCalendar({ events, eventClick, datesSet }) {
    return (
      <div>
        <button type="button" onClick={() => datesSet({
          start: new Date('2026-12-21T00:00:00Z'), end: new Date('2026-12-28T00:00:00Z'),
        })}>Другая неделя</button>
        {events.map((event) => (
          <button key={event.id} type="button" onClick={() => eventClick({ event })}>
            Открыть занятие
          </button>
        ))}
      </div>
    )
  },
}))

vi.mock('../api/client', () => ({
  fetchStudentPortal: vi.fn(),
  fetchPortalMaterialBlob: vi.fn(),
  fetchMaterialBlob: vi.fn(),
  getMaterialFileUrl: vi.fn(),
}))

const api = await import('../api/client')

function renderPortal() {
  return render(
    <MemoryRouter initialEntries={['/s/share-math']}>
      <Routes>
        <Route path="/s/:token" element={<StudentPortalPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

const startAt = '2026-12-25T12:00:00Z'
const endAt = '2026-12-25T13:00:00Z'
const lesson = { id: 10, startAt, endAt, status: 'SCHEDULED' }
const material = (id, originalName) => ({ id, originalName, sizeBytes: 512, previewable: true })

describe('StudentPortalPage', () => {
  beforeEach(() => vi.clearAllMocks())

  it('открывает кабинет по ссылке, показывает материалы занятия и обновляет расписание', async () => {
    api.fetchStudentPortal.mockResolvedValue({
      studentName: 'Марк Ким',
      tutorEmail: 'math@example.test',
      lessons: [{ ...lesson, topics: [{ id: 1, courseId: 5, title: 'Уравнения' }] }],
      courses: [{
        id: 5, title: 'Алгебра', materials: [material(77, 'formulas.pdf')],
        lessons: [{
          id: 1, position: 0, title: 'Уравнения', description: 'Разбор уравнений',
          completed: false, materials: [material(78, 'tasks.txt')], assignedLesson: lesson,
        }],
      }],
    })
    const user = userEvent.setup()
    renderPortal()

    expect(await screen.findByText('formulas.pdf')).toBeInTheDocument()
    expect(screen.getByText('tasks.txt')).toBeInTheDocument()
    api.fetchPortalMaterialBlob.mockRejectedValueOnce(new Error('Файл материала отсутствует в хранилище'))
    await user.click(screen.getByRole('button', { name: 'Скачать formulas.pdf' }))
    expect(api.fetchPortalMaterialBlob).toHaveBeenCalledWith(77, 'share-math', true)
    expect(await screen.findByRole('alert')).toHaveTextContent('Файл материала отсутствует в хранилище')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(api.fetchStudentPortal).toHaveBeenCalledWith('share-math', {})

    await user.click(screen.getByRole('button', { name: 'Открыть занятие' }))
    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText('Разбор уравнений')).toBeInTheDocument()
    expect(within(dialog).getByText('tasks.txt')).toBeInTheDocument()
    await user.click(within(dialog).getAllByRole('button', { name: 'Закрыть' })[0])

    await user.click(screen.getByRole('button', { name: 'Другая неделя' }))
    await waitFor(() => expect(api.fetchStudentPortal).toHaveBeenLastCalledWith('share-math', {
      from: '2026-12-21T00:00:00.000Z', to: '2026-12-28T00:00:00.000Z',
    }))
  })

  it('сообщает о недействительной ссылке и не показывает материалы', async () => {
    api.fetchStudentPortal.mockRejectedValueOnce(Object.assign(new Error('Ссылка недействительна'), { status: 404 }))
    renderPortal()

    expect(await screen.findByText('Ссылка недействительна')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Моё расписание' })).not.toBeInTheDocument()
  })
})
