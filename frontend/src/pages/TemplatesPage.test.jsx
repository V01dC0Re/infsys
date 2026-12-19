import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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
  fetchMaterials: vi.fn(() => Promise.resolve({ usedBytes: 0, quotaBytes: 100, materials: [] })),
  attachTemplateMaterial: vi.fn(),
  detachTemplateMaterial: vi.fn(),
  attachTemplateLessonMaterial: vi.fn(),
  detachTemplateLessonMaterial: vi.fn(),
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

function handleFor(title) {
  return within(lessonRow(title)).getByText('⠿')
}

/** Список видимых уроков по DOM (без щели-заглушки). */
function domOrder() {
  return [...document.querySelectorAll('[data-lesson-row]')].map(
    (row) => row.querySelector('strong').textContent,
  )
}

function slotIndex() {
  const list = document.querySelector('ul.curriculum-list')
  return [...list.children].findIndex((child) => child.classList.contains('curriculum-slot'))
}

function dragHandleTo(fromTitle, clientY, { drop = false, dataTransfer, fromHandle } = {}) {
  const handle = fromHandle ?? handleFor(fromTitle)
  const list = document.querySelector('ul.curriculum-list')
  const dt = dataTransfer ?? dataTransferFor(fromTitle)
  fireEvent(handle, dragEvent('dragstart', dt, 0))
  fireEvent(list, dragEvent('dragover', dt, clientY))
  if (drop) {
    fireEvent(list, dragEvent('drop', dt, clientY))
    fireEvent(handle, dragEvent('dragend', dt, 0))
  }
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


describe('TemplatesPage: режим изменения порядка', () => {
  it('вне режима нет ручек и перетаскивание недоступно', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    renderPage()
    await screen.findByText('Урок 10')

    expect(screen.queryByText('⠿')).not.toBeInTheDocument()
    for (const title of ['Урок 10', 'Урок 11', 'Урок 12']) {
      expect(lessonRow(title)).not.toHaveAttribute('draggable')
    }
    expect(screen.queryByRole('button', { name: 'Сохранить' })).not.toBeInTheDocument()
  })

  it('кнопка «Изменить порядок» включает режим без запросов к серверу', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11)])] })
    renderPage()
    await screen.findByText('Урок 10')

    await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

    expect(screen.getAllByText('⠿')).toHaveLength(2)
    expect(screen.getByRole('button', { name: 'Сохранить' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Сбросить' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Отмена' })).toBeInTheDocument()
    expect(api.reorderTemplateLessons).not.toHaveBeenCalled()
  })
})

describe('TemplatesPage: перетаскивание работает с первого события', () => {
  it('dragstart и dragover в одном тике: щель появляется (id в ref, а не в state)', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      const handle = handleFor('Урок 12')
      const list = document.querySelector('ul.curriculum-list')
      const dataTransfer = dataTransferFor('Урок 12')

      // Оба события синхронно, без flush между ними: так ведёт себя браузер,
      // и именно на этом ломалось перетаскивание «через раз».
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

  it('перетаскивание начинается только с ручки ⠿, а не со строки или кнопок', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11)])] })
    renderPage()
    await screen.findByText('Урок 10')
    await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

    for (const title of ['Урок 10', 'Урок 11']) {
      const row = lessonRow(title)
      expect(row).not.toHaveAttribute('draggable')
      expect(within(row).getByText('⠿')).toHaveAttribute('draggable', 'true')
    }
    // Кнопки действий не draggable — клики по ним не начинают drag.
    for (const button of screen.getAllByRole('button', { name: 'Изменить урок' })) {
      expect(button).not.toHaveAttribute('draggable')
    }
  })
})

describe('TemplatesPage: черновик порядка — без автосохранения', () => {
  it('drop меняет порядок только локально, а «Сохранить» шлёт один PUT полным списком', async () => {
    const initial = template([lesson(10), lesson(11, { archived: true }), lesson(12)])
    api.fetchTemplates.mockResolvedValue({ templates: [initial] })
    api.reorderTemplateLessons.mockResolvedValue(
      template([lesson(12), lesson(11, { archived: true }), lesson(10)]),
    )

    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      // Верхняя половина первой строки — вставка в начало списка.
      dragHandleTo('Урок 12', 5, { drop: true })

      expect(domOrder()).toEqual(['Урок 12', 'Урок 10'])
      expect(api.reorderTemplateLessons).not.toHaveBeenCalled()

      await userEvent.click(screen.getByRole('button', { name: 'Сохранить' }))

      await waitFor(() => {
        expect(api.reorderTemplateLessons).toHaveBeenCalledTimes(1)
        expect(api.reorderTemplateLessons).toHaveBeenCalledWith(1, [12, 11, 10])
      })
    } finally {
      restore()
    }
  })

  it('«Сбросить» возвращает исходный порядок и не шлёт запросов', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      dragHandleTo('Урок 12', 5, { drop: true })
      expect(domOrder()).toEqual(['Урок 12', 'Урок 10', 'Урок 11'])

      await userEvent.click(screen.getByRole('button', { name: 'Сбросить' }))

      expect(domOrder()).toEqual(['Урок 10', 'Урок 11', 'Урок 12'])
      expect(api.reorderTemplateLessons).not.toHaveBeenCalled()
      // Режим остаётся включённым.
      expect(screen.getAllByText('⠿')).toHaveLength(3)
    } finally {
      restore()
    }
  })

  it('«Отмена» выходит из режима без сохранения', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      dragHandleTo('Урок 11', 5, { drop: true })
      expect(domOrder()).toEqual(['Урок 11', 'Урок 10'])

      await userEvent.click(screen.getByRole('button', { name: 'Отмена' }))

      expect(domOrder()).toEqual(['Урок 10', 'Урок 11'])
      expect(api.reorderTemplateLessons).not.toHaveBeenCalled()
      expect(screen.queryByText('⠿')).not.toBeInTheDocument()
    } finally {
      restore()
    }
  })
})

describe('TemplatesPage: drop разрешён везде, меняет порядок только в допустимом разрыве', () => {
  it('собственное место урока: drop не запрещён, но порядок не меняется', async () => {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    const restore = stubRowRects()
    try {
      renderPage()
      await screen.findByText('Урок 10')
      await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))

      const handle = handleFor('Урок 12')
      const list = document.querySelector('ul.curriculum-list')
      const dataTransfer = dataTransferFor('Урок 12')
      fireEvent(handle, dragEvent('dragstart', dataTransfer, 0))

      // Низ последней строки — собственное место урока 12: щели нет,
      // но drop всё равно разрешён, чтобы курсор не показывал «запрет».
      const event = dragEvent('dragover', dataTransfer, 135)
      fireEvent(list, event)
      expect(event.defaultPrevented).toBe(true)
      expect(document.querySelector('.curriculum-slot')).toBeNull()

      fireEvent(list, dragEvent('drop', dataTransfer, 135))
      fireEvent(handle, dragEvent('dragend', dataTransfer, 0))

      expect(domOrder()).toEqual(['Урок 10', 'Урок 11', 'Урок 12'])
      expect(api.reorderTemplateLessons).not.toHaveBeenCalled()
    } finally {
      restore()
    }
  })
})

describe('TemplatesPage: щель-заглушка вместо линии', () => {
  // Строки по 40px с промежутком 10px: середины 20, 70, 120.
  async function renderInEditMode() {
    api.fetchTemplates.mockResolvedValue({ templates: [template([lesson(10), lesson(11), lesson(12)])] })
    renderPage()
    await screen.findByText('Урок 10')
    await userEvent.click(screen.getByRole('button', { name: 'Изменить порядок' }))
  }

  it('щель встаёт в начало, в середину и в конец списка', async () => {
    const restore = stubRowRects()
    try {
      await renderInEditMode()
      // Тащим последний урок: начало и середина — не «своё место».
      const lastHandle = handleFor('Урок 12')
      const list = document.querySelector('ul.curriculum-list')
      const lastDt = dataTransferFor('Урок 12')
      fireEvent(lastHandle, dragEvent('dragstart', lastDt, 0))

      // Верх первой строки — начало списка (щель первым ребёнком списка).
      fireEvent(list, dragEvent('dragover', lastDt, 5))
      expect(slotIndex()).toBe(0)

      // Низ первой строки — между первой и второй.
      fireEvent(list, dragEvent('dragover', lastDt, 35))
      expect(slotIndex()).toBe(1)

      fireEvent(lastHandle, dragEvent('dragend', lastDt, 0))

      // Тащим первый урок: низ последней строки — конец списка (щель последняя).
      const firstHandle = handleFor('Урок 10')
      const firstDt = dataTransferFor('Урок 10')
      fireEvent(firstHandle, dragEvent('dragstart', firstDt, 0))
      fireEvent(list, dragEvent('dragover', firstDt, 500))
      const list2 = document.querySelector('ul.curriculum-list')
      expect([...list2.children].at(-1).className).toBe('curriculum-slot')

      fireEvent(firstHandle, dragEvent('dragend', firstDt, 0))
    } finally {
      restore()
    }
  })

  it('drop в щель в конце списка переносит урок в конец', async () => {
    const restore = stubRowRects()
    try {
      await renderInEditMode()
      dragHandleTo('Урок 10', 500, { drop: true })
      expect(domOrder()).toEqual(['Урок 11', 'Урок 12', 'Урок 10'])
    } finally {
      restore()
    }
  })

  it('щель исчезает после завершения перетаскивания', async () => {
    const restore = stubRowRects()
    try {
      await renderInEditMode()
      dragHandleTo('Урок 10', 35, { drop: true })
      expect(document.querySelector('.curriculum-slot')).toBeNull()
    } finally {
      restore()
    }
  })
})
