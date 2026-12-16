import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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
  { id: 1, firstName: 'Анна', lastName: null, notes: null, displayName: 'Анна' },
  { id: 2, firstName: 'Марк', lastName: null, notes: null, displayName: 'Марк' },
]

function lesson(id, extra = {}) {
  return {
    id,
    courseId: 10,
    templateLessonId: null,
    position: 0,
    title: `Урок ${id}`,
    description: null,
    titleOverridden: false,
    descriptionOverridden: false,
    completed: false,
    removedFromTemplate: false,
    lessonId: null,
    lessonPosition: 0,
    assignedLesson: null,
    ...extra,
  }
}

function curriculum(courseTitle, lessons = [lesson(100)]) {
  return {
    courses: [
      {
        id: 10,
        studentId: 1,
        templateId: null,
        title: courseTitle,
        description: null,
        titleOverridden: false,
        descriptionOverridden: false,
        lessons,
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

function lessonRow(title) {
  return screen.getByText(title).closest('li')
}

/** jsdom не реализует DataTransfer — хватает простого двойника. */
function dataTransferMock(draggedId) {
  return {
    effectAllowed: '',
    dropEffect: '',
    setData: vi.fn(),
    getData: vi.fn(() => String(draggedId)),
  }
}

/**
 * fireEvent.dragOver не переносит clientY, а от него зависит выбор разрыва
 * (верхняя половина строки — перед ней, нижняя — после). Собираем событие
 * вручную, чтобы проверять настоящую геометрию вставки.
 */
function dragEvent(type, dataTransfer, clientY) {
  const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientY })
  Object.defineProperty(event, 'dataTransfer', { value: dataTransfer })
  return event
}

function dragLesson(fromTitle, toTitle, clientY) {
  const from = lessonRow(fromTitle)
  const to = lessonRow(toTitle)
  const dataTransfer = dataTransferMock(fromTitle.replace(/\D/g, ''))
  fireEvent(from, dragEvent('dragstart', dataTransfer, 0))
  fireEvent(to, dragEvent('dragover', dataTransfer, clientY))
  fireEvent(to, dragEvent('drop', dataTransfer, clientY))
}

/**
 * jsdom не считает раскладку: подменяем getBoundingClientRect строк.
 * Строки по 40px с промежутком 10px: середина i-й строки — i*50 + 20.
 */
function stubRowRects() {
  const original = HTMLElement.prototype.getBoundingClientRect
  HTMLElement.prototype.getBoundingClientRect = function () {
    const row = this.matches?.('[data-lesson-row]') ? this : this.closest?.('[data-lesson-row]')
    if (!row) {
      return { top: 0, left: 0, right: 0, bottom: 0, width: 0, height: 0, x: 0, y: 0 }
    }
    const rows = [...row.parentElement.querySelectorAll('[data-lesson-row]')]
    const index = rows.indexOf(row)
    return {
      top: index * 50,
      height: 40,
      bottom: index * 50 + 40,
      left: 0,
      right: 400,
      width: 400,
      x: 0,
      y: index * 50,
    }
  }
  return () => {
    HTMLElement.prototype.getBoundingClientRect = original
  }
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

describe('StudentsPage: архивные уроки курса', () => {
  it('скрывает уроки «удалён из шаблона» и показывает их по переключателю', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(100),
        lesson(101, { removedFromTemplate: true, templateLessonId: 7 }),
      ]),
    )

    renderPage('/students/1')
    expect(await screen.findByText('Урок 100')).toBeInTheDocument()
    expect(screen.queryByText('Урок 101')).not.toBeInTheDocument()
    expect(screen.getByText('Пройдено 0 из 2')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Показать удалённые (1)' }))

    expect(screen.getByText('Урок 101')).toBeInTheDocument()
    expect(screen.getByText('удалён из шаблона')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Скрыть удалённые' })).toBeInTheDocument()
  })

  it('не показывает переключатель, если удалённых уроков нет', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(curriculum('Курс Анны', [lesson(100)]))

    renderPage('/students/1')
    await screen.findByText('Урок 100')

    expect(screen.queryByRole('button', { name: /Показать удалённые/ })).not.toBeInTheDocument()
  })
})

describe('StudentsPage: перестановка уроков drag&drop', () => {
  it('переставляет уроки полным списком id, сохраняя скрытые на местах', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(100),
        lesson(101, { removedFromTemplate: true }),
        lesson(102),
      ]),
    )
    api.reorderCourseLessons.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(102),
        lesson(101, { removedFromTemplate: true }),
        lesson(100),
      ]),
    )

    const restore = stubRowRects()
    try {
      renderPage('/students/1')
      await screen.findByText('Урок 100')

      // Верхняя половина первой строки — вставка в начало списка.
      dragLesson('Урок 102', 'Урок 100', 5)

      await waitFor(() => {
        expect(api.reorderCourseLessons).toHaveBeenCalledWith(10, [102, 101, 100])
      })
    } finally {
      restore()
    }
  })

  it('не даёт перетащить пройденный урок и переставить уроки через него', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100), lesson(101, { completed: true }), lesson(102)]),
    )

    renderPage('/students/1')
    await screen.findByText('Урок 100')

    const completedRow = lessonRow('Урок 101')
    expect(completedRow).toHaveAttribute('draggable', 'false')
    expect(lessonRow('Урок 100')).toHaveAttribute('draggable', 'true')
    expect(
      within(completedRow).queryByTitle('Перетащите, чтобы изменить порядок'),
    ).not.toBeInTheDocument()

    dragLesson('Урок 100', 'Урок 102', 5)

    expect(api.reorderCourseLessons).not.toHaveBeenCalled()
  })
})

describe('StudentsPage: линия вставки между уроками', () => {
  it('не показывает линию через пройденный урок, но показывает внутри сегмента', async () => {
    // 101 — пройденный разделитель; сегменты: [100] и [102, 103].
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(100),
        lesson(101, { completed: true }),
        lesson(102),
        lesson(103),
      ]),
    )
    const restore = stubRowRects()
    try {
      renderPage('/students/1')
      await screen.findByText('Урок 100')

      const rows = ['Урок 100', 'Урок 101', 'Урок 102', 'Урок 103'].map(lessonRow)
      const dataTransfer = dataTransferMock(103)
      fireEvent(rows[3], dragEvent('dragstart', dataTransfer, 0))

      // Верхняя половина второй строки — разрыв через пройденный урок: линии нет.
      fireEvent(rows[1], dragEvent('dragover', dataTransfer, 55))
      expect(rows.every((row) => row.getAttribute('data-drop-before') === 'false')).toBe(true)
      expect(rows.every((row) => row.getAttribute('data-drop-after') === 'false')).toBe(true)

      // Верхняя половина третьей строки — разрыв внутри своего сегмента: линия есть.
      fireEvent(rows[2], dragEvent('dragover', dataTransfer, 105))
      expect(rows[2].getAttribute('data-drop-before')).toBe('true')

      fireEvent(rows[3], dragEvent('dragend', dataTransfer, 0))
    } finally {
      restore()
    }
  })
})

describe('StudentsPage: действия — значки с подписями', () => {
  it('профиль, курс и урок управляются значками с aria-label', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(curriculum('Курс Анны', [lesson(100)]))
    renderPage('/students/1')
    await screen.findByText('Урок 100')

    expect(screen.queryByText('Редактировать')).not.toBeInTheDocument()
    expect(screen.queryByText('Удалить')).not.toBeInTheDocument()
    expect(screen.queryByText('Переименовать')).not.toBeInTheDocument()

    const buttons = [
      screen.getByRole('button', { name: 'Редактировать ученика' }),
      screen.getByRole('button', { name: 'Удалить ученика' }),
      screen.getByRole('button', { name: 'Переименовать курс' }),
      screen.getByRole('button', { name: 'Удалить курс' }),
      screen.getByRole('button', { name: 'Изменить урок' }),
      screen.getByRole('button', { name: 'Удалить урок' }),
    ]
    for (const button of buttons) {
      expect(button.querySelector('svg')).not.toBeNull()
      expect(button.getAttribute('title')).toBe(button.getAttribute('aria-label'))
    }
  })
})

describe('StudentsPage: пройденный урок', () => {
  const assigned = {
    id: 5,
    startAt: '2026-01-10T10:00:00.000Z',
    endAt: '2026-01-10T11:00:00.000Z',
  }

  it('оставляет бейдж занятия, но скрывает «Снять с занятия»', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100, { completed: true, assignedLesson: assigned })]),
    )

    renderPage('/students/1')
    await screen.findByText('Урок 100')

    expect(screen.getByText(/Занятие:/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Снять с занятия' })).not.toBeInTheDocument()
  })

  it('не показывает «Изменить» и «Сбросить к шаблону»', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(100, { completed: true, templateLessonId: 7, titleOverridden: true }),
      ]),
    )

    renderPage('/students/1')
    await screen.findByText('Урок 100')

    expect(screen.queryByRole('button', { name: 'Изменить урок' })).not.toBeInTheDocument()
    expect(
      screen.queryByRole('button', { name: 'Сбросить урок к шаблону' }),
    ).not.toBeInTheDocument()
  })
})
