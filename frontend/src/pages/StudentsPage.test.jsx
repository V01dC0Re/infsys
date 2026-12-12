import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import StudentsPage from './StudentsPage'

vi.mock('../api/client', () => ({
  fetchStudents: vi.fn(),
  fetchTemplates: vi.fn(),
  fetchStudentCurriculum: vi.fn(),
  createStudent: vi.fn(),
  updateStudent: vi.fn(),
  deleteStudent: vi.fn(),
  createStudentCourse: vi.fn(),
  updateStudentCourse: vi.fn(),
  resetStudentCourse: vi.fn(),
  deleteStudentCourse: vi.fn(),
  addOwnCourseLesson: vi.fn(),
  updateCourseLesson: vi.fn(),
  resetCourseLesson: vi.fn(),
  updateCourseLessonPriority: vi.fn(),
  deleteCourseLesson: vi.fn(),
  reorderCourseLessons: vi.fn(),
  completeCourseLesson: vi.fn(),
  detachCourseLesson: vi.fn(),
  addTemplateLessonsToCourse: vi.fn(),
  assignCourseLessonToClass: vi.fn(),
  pairCourseLessonsOnClass: vi.fn(),
}))

const api = await import('../api/client')

const STUDENTS = [
  { id: 1, firstName: 'Анна', lastName: null, notes: null, boardUrl: null, displayName: 'Анна' },
  { id: 2, firstName: 'Марк', lastName: null, notes: null, boardUrl: null, displayName: 'Марк' },
]

function curriculum(courseTitle) {
  return {
    courses: [
      {
        id: 10,
        studentId: 1,
        templateId: null,
        title: courseTitle,
        description: null,
        titleOverridden: true,
        descriptionOverridden: false,
        lessons: [
          {
            id: 100,
            courseId: 10,
            templateLessonId: null,
            position: 0,
            title: 'Урок',
            description: null,
            durationMinutes: null,
            titleOverridden: true,
            descriptionOverridden: false,
            durationOverridden: false,
            completed: false,
            updatedByTemplate: false,
            removedFromTemplate: false,
            priority: 'STANDARD',
            lastViewedAt: null,
            lessonId: null,
            lessonPosition: 0,
            assignedLesson: null,
          },
        ],
        newTemplateLessons: [],
      },
    ],
    upcomingLessons: [],
  }
}

function renderPage(path = '/students/1') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/students/:studentId" element={<StudentsPage />} />
        <Route path="/students" element={<StudentsPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

/** Промис, который разрешается вручную — так управляем порядком ответов. */
function deferred() {
  let resolve
  let reject
  const promise = new Promise((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

beforeEach(() => {
  vi.clearAllMocks()
  api.fetchStudents.mockResolvedValue({ students: STUDENTS })
  api.fetchTemplates.mockResolvedValue({ templates: [] })
})

describe('StudentsPage: устойчивость к устаревшим ответам', () => {
  it('не показывает план предыдущего ученика, если его ответ пришёл позже', async () => {
    const anna = deferred()
    const mark = deferred()
    api.fetchStudentCurriculum.mockImplementation((studentId) =>
      studentId === 1 ? anna.promise : mark.promise,
    )

    renderPage('/students/1')
    await waitFor(() => expect(api.fetchStudentCurriculum).toHaveBeenCalledWith(1))

    // Переключаемся на Марка, пока ответ Анны ещё не пришёл.
    await userEvent.click(await screen.findByRole('button', { name: /Марк/ }))
    await waitFor(() => expect(api.fetchStudentCurriculum).toHaveBeenCalledWith(2))

    // Марк отвечает первым, затем «догоняет» устаревший ответ Анны.
    mark.resolve(curriculum('Курс Марка'))
    expect(await screen.findByText('Курс Марка')).toBeInTheDocument()

    anna.resolve(curriculum('Курс Анны'))
    await waitFor(() => {
      expect(screen.queryByText('Курс Анны')).not.toBeInTheDocument()
    })
    expect(screen.getByText('Курс Марка')).toBeInTheDocument()
  })

  it('очищает план, если загрузка выбранного ученика упала', async () => {
    api.fetchStudentCurriculum.mockImplementation((studentId) =>
      studentId === 1
        ? Promise.resolve(curriculum('Курс Анны'))
        : Promise.reject(new Error('Сеть недоступна')),
    )

    renderPage('/students/1')
    expect(await screen.findByText('Курс Анны')).toBeInTheDocument()

    await userEvent.click(await screen.findByRole('button', { name: /Марк/ }))

    expect(await screen.findByText('Сеть недоступна')).toBeInTheDocument()
    await waitFor(() => {
      expect(screen.queryByText('Курс Анны')).not.toBeInTheDocument()
    })
  })

  it('не переключает на первого ученика после позднего удаления', async () => {
    const removal = deferred()
    api.deleteStudent.mockReturnValue(removal.promise)
    api.fetchStudentCurriculum.mockImplementation((studentId) =>
      Promise.resolve(curriculum(`Курс ${studentId === 1 ? 'Анны' : 'Марка'}`)),
    )

    renderPage('/students/1')
    await screen.findByText('Курс Анны')

    // Пользователь уходит на Марка, пока удаление Анны ещё висит.
    await userEvent.click(await screen.findByRole('button', { name: /Марк/ }))
    await screen.findByText('Курс Марка')

    removal.resolve(null)
    await waitFor(() => {
      expect(screen.getByText('Курс Марка')).toBeInTheDocument()
    })
  })
})
