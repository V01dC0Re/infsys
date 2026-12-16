import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import TemplatesPage from './TemplatesPage'

vi.mock('../api/client', () => ({
  fetchTemplates: vi.fn(),
  createTemplate: vi.fn(),
  updateTemplate: vi.fn(),
  deleteTemplate: vi.fn(),
  addTemplateLesson: vi.fn(),
  updateTemplateLesson: vi.fn(),
  archiveTemplateLesson: vi.fn(),
  restoreTemplateLesson: vi.fn(),
  reorderTemplateLessons: vi.fn(),
}))

const api = await import('../api/client')

function lesson(id, extra = {}) {
  return { id, title: `Урок ${id}`, description: null, archived: false, ...extra }
}

function template(lessons) {
  return { id: 1, title: 'ОГЭ математика', description: null, lessons }
}

function lessonRow(title) {
  return screen.getByText(title).closest('li')
}

function dataTransferFor(title) {
  return {
    effectAllowed: '',
    dropEffect: '',
    setData: vi.fn(),
    getData: vi.fn(() => title.replace(/\D/g, '')),
  }
}

/**
 * fireEvent.dragOver не переносит clientY в событие, а от него зависит выбор
 * разрыва (верхняя половина строки — перед ней, нижняя — после). Собираем
 * событие вручную, чтобы проверять настоящую геометрию вставки.
 */
function dragEvent(type, dataTransfer, clientY) {
  const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientY })
  Object.defineProperty(event, 'dataTransfer', { value: dataTransfer })
  return event
}

function dragLesson(fromTitle, toTitle, clientY) {
  const from = lessonRow(fromTitle)
  const to = lessonRow(toTitle)
  const dataTransfer = dataTransferFor(fromTitle)
  fireEvent(from, dragEvent('dragstart', dataTransfer, 0))
  fireEvent(to, dragEvent('dragover', dataTransfer, clientY))
  fireEvent(to, dragEvent('drop', dataTransfer, clientY))
}

/**
 * jsdom не считает раскладку: подменяем getBoundingClientRect строк, чтобы
 * проверить, что линия вставки встаёт в разрыв под курсором.
 * Строки по 40px с промежутком 10px: середины 20, 70, 120, ...
 */
function stubRowRects() {
  const original = HTMLElement.prototype.getBoundingClientRect
  HTMLElement.prototype.getBoundingClientRect = function () {
    const row = this.matches('[data-lesson-row]') ? this : this.closest('[data-lesson-row]')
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

function lineState(li) {
  return {
    before: li.getAttribute('data-drop-before'),
    after: li.getAttribute('data-drop-after'),
  }
}

function renderPage() {
  return render(
    <MemoryRouter>
      <TemplatesPage />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('TemplatesPage: архивные уроки', () => {
  it('скрывает архивные уроки и показывает их по переключателю', async () => {
    api.fetchTemplates.mockResolvedValue({
      templates: [template([lesson(10), lesson(11, { archived: true })])],
    })

    renderPage()

    expect(await screen.findByText('Урок 10')).toBeInTheDocument()
    expect(screen.queryByText('Урок 11')).not.toBeInTheDocument()
    expect(screen.getByText('Уроки шаблона (1 из 2)')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Показать удалённые (1)' }))

    expect(screen.getByText('Урок 11')).toBeInTheDocument()
    expect(screen.getByText('Уроки шаблона (2 из 2)')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Скрыть удалённые' })).toBeInTheDocument()
  })
})

describe('TemplatesPage: действия — значки с подписями', () => {
  it('кнопки удаления и правки показываются значком, но доступны по имени', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10)])] })
    renderPage()
    await screen.findByText('Урок 10')

    // Подписи «Редактировать»/«Удалить» ушли в aria-label и title.
    expect(screen.queryByText('Редактировать')).not.toBeInTheDocument()
    expect(screen.queryByText('Удалить')).not.toBeInTheDocument()

    const editTemplate = screen.getByRole('button', { name: 'Редактировать шаблон' })
    const deleteTemplate = screen.getByRole('button', { name: 'Удалить шаблон' })
    const editLesson = screen.getByRole('button', { name: 'Изменить урок' })
    const deleteLesson = screen.getByRole('button', { name: 'Удалить урок из шаблона' })

    for (const button of [editTemplate, deleteTemplate, editLesson, deleteLesson]) {
      expect(button.querySelector('svg')).not.toBeNull()
      expect(button.getAttribute('title')).toBe(button.getAttribute('aria-label'))
    }
  })
})

describe('TemplatesPage: линия не гаснет от dragleave', () => {
  it('переход между строками (dragleave с relatedTarget = null) сохраняет линию', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')

      const rows = ['Урок 10', 'Урок 11', 'Урок 12'].map(lessonRow)
      const list = rows[0].parentElement
      const dataTransfer = dataTransferFor('Урок 12')
      fireEvent(rows[2], dragEvent('dragstart', dataTransfer, 0))
      fireEvent(rows[1], dragEvent('dragover', dataTransfer, 55))
      expect(lineState(rows[1]).before).toBe('true')

      // Браузер шлёт dragleave при переходе между дочерними элементами
      // с relatedTarget = null — раньше это гасило линию.
      fireEvent(list, dragEvent('dragleave', dataTransfer, 55))
      fireEvent(rows[2], dragEvent('dragleave', dataTransfer, 55))
      expect(lineState(rows[1]).before).toBe('true')

      fireEvent(rows[2], dragEvent('dragend', dataTransfer, 0))
    } finally {
      restore()
    }
  })
})

describe('TemplatesPage: перестановка уроков drag&drop', () => {
  it('отправляет полный список id, сохраняя скрытый архивный урок на месте', async () => {
    const initial = template([lesson(10), lesson(11, { archived: true }), lesson(12)])
    api.fetchTemplates.mockResolvedValue({ templates: [initial] })
    api.reorderTemplateLessons.mockResolvedValue(
      template([lesson(12), lesson(11, { archived: true }), lesson(10)]),
    )

    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')

      // Верхняя половина первой строки — вставка в начало списка.
      dragLesson('Урок 12', 'Урок 10', 5)

      await waitFor(() => {
        expect(api.reorderTemplateLessons).toHaveBeenCalledWith(1, [12, 11, 10])
      })
    } finally {
      restore()
    }
  })
})

describe('TemplatesPage: линия вставки между уроками', () => {
  it('линия встаёт над строкой в верхней половине и под строкой в нижней', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')

      const rows = ['Урок 10', 'Урок 11', 'Урок 12'].map(lessonRow)
      // Тащим последний урок: разрывы 0 и 1 для него не «своё место».
      const dataTransfer = dataTransferFor('Урок 12')
      fireEvent(rows[2], dragEvent('dragstart', dataTransfer, 0))

      // Верхняя половина первой строки (top 0, середина 20) — разрыв перед ней.
      fireEvent(rows[0], dragEvent('dragover', dataTransfer, 5))
      expect(lineState(rows[0]).before).toBe('true')
      expect(lineState(rows[0]).after).toBe('false')

      // Нижняя половина первой строки — разрыв после неё: линия над второй строкой.
      fireEvent(rows[0], dragEvent('dragover', dataTransfer, 35))
      expect(lineState(rows[0]).before).toBe('false')
      expect(lineState(rows[0]).after).toBe('false')
      expect(lineState(rows[1]).before).toBe('true')
      expect(lineState(rows[1]).after).toBe('false')

      fireEvent(rows[2], dragEvent('dragend', dataTransfer, 0))
    } finally {
      restore()
    }
  })

  it('курсор ниже последней строки даёт линию в конце списка', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')

      const rows = ['Урок 10', 'Урок 11'].map(lessonRow)
      const dataTransfer = dataTransferFor('Урок 10')
      fireEvent(rows[0], dragEvent('dragstart', dataTransfer, 0))
      fireEvent(rows[1], dragEvent('dragover', dataTransfer, 500))

      expect(lineState(rows[1]).after).toBe('true')
      expect(lineState(rows[1]).before).toBe('false')

      fireEvent(rows[0], dragEvent('dragend', dataTransfer, 0))
    } finally {
      restore()
    }
  })

  it('drop в линию в конце списка переносит урок в конец', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    api.reorderTemplateLessons.mockResolvedValue(
      template([lesson(11), lesson(12), lesson(10)]),
    )
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')

      const rows = ['Урок 10', 'Урок 11', 'Урок 12'].map(lessonRow)
      const dataTransfer = dataTransferFor('Урок 10')
      fireEvent(rows[0], dragEvent('dragstart', dataTransfer, 0))
      fireEvent(rows[2], dragEvent('dragover', dataTransfer, 500))
      fireEvent(rows[2], dragEvent('drop', dataTransfer, 500))

      await waitFor(() => {
        expect(api.reorderTemplateLessons).toHaveBeenCalledWith(1, [11, 12, 10])
      })
    } finally {
      restore()
    }
  })
})
