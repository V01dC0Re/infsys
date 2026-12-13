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

function dragLesson(fromTitle, toTitle) {
  const from = lessonRow(fromTitle)
  const to = lessonRow(toTitle)
  const dataTransfer = {
    effectAllowed: '',
    dropEffect: '',
    setData: vi.fn(),
    getData: vi.fn(() => fromTitle.replace(/\D/g, '')),
  }
  fireEvent.dragStart(from, { dataTransfer })
  fireEvent.dragOver(to, { dataTransfer })
  fireEvent.drop(to, { dataTransfer })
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

describe('TemplatesPage: перестановка уроков drag&drop', () => {
  it('отправляет полный список id, сохраняя скрытый архивный урок на месте', async () => {
    const initial = template([lesson(10), lesson(11, { archived: true }), lesson(12)])
    api.fetchTemplates.mockResolvedValue({ templates: [initial] })
    api.reorderTemplateLessons.mockResolvedValue(
      template([lesson(12), lesson(11, { archived: true }), lesson(10)]),
    )

    renderPage()
    await screen.findByText('Урок 10')

    dragLesson('Урок 12', 'Урок 10')

    await waitFor(() => {
      expect(api.reorderTemplateLessons).toHaveBeenCalledWith(1, [12, 11, 10])
    })
  })
})
