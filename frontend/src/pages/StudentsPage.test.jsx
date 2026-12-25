import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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
  generateStudentShareLink: vi.fn(),
  revokeStudentShareLink: vi.fn(),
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
  distributeCourse: vi.fn(),
  addTemplateLessonsToCourse: vi.fn(),
  assignCourseLessonToClass: vi.fn(),
  pairCourseLessonsOnClass: vi.fn(),
  syncCourseOrder: vi.fn(),
  fetchMaterials: vi.fn(() => Promise.resolve({ usedBytes: 0, quotaBytes: 100, materials: [] })),
  attachCourseMaterial: vi.fn(),
  detachCourseMaterial: vi.fn(),
  attachCourseLessonMaterial: vi.fn(),
  detachCourseLessonMaterial: vi.fn(),
  getMaterialFileUrl: vi.fn((id) => `/api/v1/materials/${id}/file?download=true`),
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

function handleFor(title) {
  return within(lessonRow(title)).getByText('⠿')
}

/** Порядок строк по DOM (включая пройденные, без щели-заглушки). */
function domOrder() {
  return [...document.querySelectorAll('[data-lesson-row]')].map(
    (row) => row.querySelector('strong').textContent,
  )
}

function slotIndex() {
  const list = document.querySelector('ul.curriculum-list')
  return [...list.children].findIndex((child) => child.classList.contains('curriculum-slot'))
}

function dragHandleTo(fromTitle, clientY, { drop = false } = {}) {
  const handle = handleFor(fromTitle)
  const list = document.querySelector('ul.curriculum-list')
  const dataTransfer = dataTransferMock(fromTitle.replace(/\D/g, ''))
  fireEvent(handle, dragEvent('dragstart', dataTransfer, 0))
  fireEvent(list, dragEvent('dragover', dataTransfer, clientY))
  if (drop) {
    fireEvent(list, dragEvent('drop', dataTransfer, clientY))
    fireEvent(handle, dragEvent('dragend', dataTransfer, 0))
  }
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

describe('StudentsPage: режим изменения порядка', () => {
  it('вне режима нет ручек и строки не перетаскиваются', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100), lesson(101)]),
    )
    renderPage('/students/1')
    await screen.findByText('Урок 100')

    expect(screen.queryByText('⠿')).not.toBeInTheDocument()
    expect(lessonRow('Урок 100')).not.toHaveAttribute('draggable')
    expect(screen.queryByRole('button', { name: 'Сохранить' })).not.toBeInTheDocument()
  })

  it('«Изменить порядок» включает режим без запросов к серверу', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100), lesson(101)]),
    )
    renderPage('/students/1')
    await screen.findByText('Урок 100')

    await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

    expect(screen.getAllByText('⠿')).toHaveLength(2)
    expect(screen.getByRole('button', { name: 'Сохранить' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Сбросить' })).toBeInTheDocument()
    expect(api.reorderCourseLessons).not.toHaveBeenCalled()
  })
})

describe('StudentsPage: перестановка уроков drag&drop', () => {
  it('drop меняет порядок локально, а «Сохранить» шлёт один PUT полным списком', async () => {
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
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      // Верхняя половина первой строки — вставка в начало списка.
      dragHandleTo('Урок 102', 5, { drop: true })

      expect(domOrder()).toEqual(['Урок 102', 'Урок 100'])
      expect(api.reorderCourseLessons).not.toHaveBeenCalled()

      await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }))

      await waitFor(() => {
        expect(api.reorderCourseLessons).toHaveBeenCalledTimes(1)
        expect(api.reorderCourseLessons).toHaveBeenCalledWith(10, [102, 101, 100])
      })
    } finally {
      restore()
    }
  })

  it('«Сбросить» возвращает исходный порядок без запросов', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100), lesson(101), lesson(102)]),
    )
    const restore = stubRowRects()
    try {
      renderPage('/students/1')
      await screen.findByText('Урок 100')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      dragHandleTo('Урок 102', 5, { drop: true })
      expect(domOrder()).toEqual(['Урок 102', 'Урок 100', 'Урок 101'])

      await userEvent.click(screen.getByRole('button', { name: 'Сбросить' }))

      expect(domOrder()).toEqual(['Урок 100', 'Урок 101', 'Урок 102'])
      expect(api.reorderCourseLessons).not.toHaveBeenCalled()
      expect(screen.getAllByText('⠿')).toHaveLength(3)
    } finally {
      restore()
    }
  })

  it('dragstart и dragover в одном тике: щель появляется', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [lesson(100), lesson(101), lesson(102)]),
    )
    const restore = stubRowRects()
    try {
      renderPage('/students/1')
      await screen.findByText('Урок 100')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      const handle = handleFor('Урок 102')
      const list = document.querySelector('ul.curriculum-list')
      const dataTransfer = dataTransferMock(102)

      act(() => {
        handle.dispatchEvent(dragEvent('dragstart', dataTransfer, 0))
        list.dispatchEvent(dragEvent('dragover', dataTransfer, 5))
      })

      expect(document.querySelector('.curriculum-slot')).not.toBeNull()
      expect(slotIndex()).toBe(0)
    } finally {
      restore()
    }
  })
})

describe('StudentsPage: пройденный урок в режиме порядка', () => {
  async function renderCompletedInEditMode() {
    // 101 — пройденный разделитель; сегменты: [100] и [102, 103].
    api.fetchStudentCurriculum.mockResolvedValue(
      curriculum('Курс Анны', [
        lesson(100),
        lesson(101, { completed: true }),
        lesson(102),
        lesson(103),
      ]),
    )
    renderPage('/students/1')
    await screen.findByText('Урок 100')
    await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))
  }

  it('у пройденного урока нет ручки, а у остальных есть', async () => {
    await renderCompletedInEditMode()

    expect(within(lessonRow('Урок 101')).queryByText('⠿')).not.toBeInTheDocument()
    expect(within(lessonRow('Урок 100')).getByText('⠿')).toHaveAttribute('draggable', 'true')
    expect(lessonRow('Урок 101')).not.toHaveAttribute('draggable')
  })

  it('не даёт перетащить через пройденный урок и не показывает щель', async () => {
    const restore = stubRowRects()
    try {
      await renderCompletedInEditMode()
      const handle = handleFor('Урок 100')
      const list = document.querySelector('ul.curriculum-list')
      const dataTransfer = dataTransferMock(100)
      fireEvent(handle, dragEvent('dragstart', dataTransfer, 0))

      // Верхняя половина второй (пройденной) строки — разрыв через разделитель.
      fireEvent(list, dragEvent('dragover', dataTransfer, 55))
      expect(document.querySelector('.curriculum-slot')).toBeNull()

      // Верхняя половина третьей строки — всё ещё через пройденный урок.
      fireEvent(list, dragEvent('dragover', dataTransfer, 105))
      expect(document.querySelector('.curriculum-slot')).toBeNull()

      fireEvent(list, dragEvent('drop', dataTransfer, 105))
      fireEvent(handle, dragEvent('dragend', dataTransfer, 0))
      expect(domOrder()).toEqual(['Урок 100', 'Урок 101', 'Урок 102', 'Урок 103'])
    } finally {
      restore()
    }
  })

  it('внутри своего сегмента щель появляется и перестановка работает', async () => {
    const restore = stubRowRects()
    try {
      await renderCompletedInEditMode()
      // Разрыв 2 — между 102 и 103 (внутри сегмента после разделителя).
      dragHandleTo('Урок 103', 80, { drop: true })
      expect(domOrder()).toEqual(['Урок 100', 'Урок 101', 'Урок 103', 'Урок 102'])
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

  it('блокирует преждевременную отметку прохождения для будущего запланированного занятия и распределяет свободные темы', async () => {
    const futureAssigned = {
      id: 9,
      startAt: '2099-05-10T10:00:00.000Z',
      endAt: '2099-05-10T11:00:00.000Z',
      status: 'SCHEDULED',
    }
    api.fetchStudentCurriculum.mockResolvedValue({
      courses: [
        {
          id: 10,
          studentId: 1,
          templateId: null,
          title: 'Алгебра',
          description: null,
          titleOverridden: false,
          descriptionOverridden: false,
          lessons: [
            lesson(100, { title: 'Будущий урок', assignedLesson: futureAssigned, lessonId: 9 }),
            lesson(101, { title: 'Свободный урок' }),
          ],
          newTemplateLessons: [],
        },
      ],
      upcomingLessons: [{ id: 12, startAt: '2099-05-12T10:00:00.000Z', endAt: '2099-05-12T11:00:00.000Z', status: 'SCHEDULED' }],
    })
    api.distributeCourse.mockResolvedValue({
      id: 10,
      studentId: 1,
      templateId: null,
      title: 'Алгебра',
      description: null,
      titleOverridden: false,
      descriptionOverridden: false,
      lessons: [
        lesson(100, { title: 'Будущий урок', assignedLesson: futureAssigned, lessonId: 9 }),
        lesson(101, {
          title: 'Свободный урок',
          lessonId: 12,
          assignedLesson: { id: 12, startAt: '2099-05-12T10:00:00.000Z', endAt: '2099-05-12T11:00:00.000Z', status: 'SCHEDULED' },
        }),
      ],
      newTemplateLessons: [],
    })

    renderPage('/students/1')
    await screen.findByText('Будущий урок')

    expect(screen.getByLabelText('Отметить урок Будущий урок пройденным')).toBeDisabled()
    expect(screen.getByText(/запланировано/)).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Распределить по расписанию' }))
    await waitFor(() => expect(api.distributeCourse).toHaveBeenCalledWith(10))
  })

  it('генерирует и отключает ссылку доступа для ученика', async () => {
    api.fetchStudentCurriculum.mockResolvedValue(curriculum('Курс Анны', []))
    api.generateStudentShareLink.mockResolvedValue({
      id: 1,
      firstName: 'Анна',
      lastName: null,
      notes: null,
      displayName: 'Анна',
      shareToken: 'share-abc123',
    })
    api.revokeStudentShareLink.mockResolvedValue({
      id: 1,
      firstName: 'Анна',
      lastName: null,
      notes: null,
      displayName: 'Анна',
      shareToken: null,
    })

    const user = userEvent.setup()
    renderPage('/students/1')
    const createBtn = await screen.findByRole('button', { name: 'Создать ссылку для ученика' })
    await user.click(createBtn)

    expect(await screen.findByLabelText('Ссылка для ученика')).toHaveValue(
      `${window.location.origin}/s/share-abc123`,
    )

    await user.click(screen.getByRole('button', { name: 'Отключить ссылку' }))
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Создать ссылку для ученика' })).toBeInTheDocument(),
    )
  })
})
