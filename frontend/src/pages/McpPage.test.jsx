// @vitest-environment-options {"url":"https://tutor.example.test:8443/settings/mcp"}

import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import McpPage from './McpPage'

vi.mock('../api/client', () => ({
  fetchMcpTools: vi.fn(),
  fetchMcpTokens: vi.fn(),
  createMcpToken: vi.fn(),
  updateMcpToken: vi.fn(),
  deleteMcpToken: vi.fn(),
}))

const api = await import('../api/client')

const TOOLS = [
  {
    name: 'list_students',
    title: 'Список учеников',
    description: 'Возвращает учеников преподавателя.',
    group: 'READ',
  },
  {
    name: 'list_lessons',
    title: 'Расписание за период',
    description: 'Возвращает занятия за период.',
    group: 'READ',
  },
  {
    name: 'create_lesson',
    title: 'Создать занятие',
    description: 'Создаёт занятие ученику.',
    group: 'WRITE',
  },
  { name: 'cancel_lesson', group: 'DANGEROUS' },
  { name: 'get_student_share_link', group: 'DANGEROUS' },
]

const TOKENS = [
  {
    id: 1,
    name: 'Ноутбук',
    tokenPrefix: 'mcp_abcdefgh',
    allowedTools: ['list_students'],
    revoked: false,
    createdAt: '2026-12-20T10:00:00Z',
    lastUsedAt: null,
  },
  {
    id: 2,
    name: 'Старый',
    tokenPrefix: 'mcp_old00000',
    allowedTools: ['list_students'],
    revoked: true,
    createdAt: '2026-12-19T10:00:00Z',
    lastUsedAt: '2026-12-19T12:00:00Z',
  },
]

function renderPage() {
  return render(
    <MemoryRouter>
      <McpPage />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  api.fetchMcpTools.mockResolvedValue({ tools: TOOLS })
  api.fetchMcpTokens.mockResolvedValue({ tokens: TOKENS })
})

describe('McpPage: загрузка и список токенов', () => {
  it('показывает каталог инструментов с безопасным набором чтения по умолчанию', async () => {
    renderPage()

    expect(await screen.findByText('Ноутбук')).toBeInTheDocument()
    expect(screen.getByText('Старый')).toBeInTheDocument()
    expect(screen.getByText('Отозван')).toBeInTheDocument()
    expect(screen.getByText('Ещё не использовался')).toBeInTheDocument()
    expect(screen.getByText(/mcp_abcdefgh/)).toBeInTheDocument()
    expect(screen.getAllByRole('checkbox')).toHaveLength(3)
    expect(screen.getByRole('checkbox', { name: 'Чтение' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Запись' })).not.toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Опасные действия' })).not.toBeChecked()
    expect(screen.getAllByText('Чтение (частично)')).toHaveLength(2)
  })

  it('показывает ошибку загрузки', async () => {
    api.fetchMcpTools.mockRejectedValue(new Error('Сеть недоступна'))

    renderPage()

    expect(await screen.findByText('Сеть недоступна')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Создать токен' })).toBeDisabled()
  })
})

describe('McpPage: создание токена', () => {
  it('создаёт токен с выбранными инструментами и один раз показывает секрет с конфигом', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })

    const created = {
      id: 3,
      name: 'Мой токен',
      tokenPrefix: 'mcp_secret-va',
      allowedTools: ['list_students', 'list_lessons', 'create_lesson'],
      revoked: false,
      createdAt: '2026-12-20T12:00:00Z',
      lastUsedAt: null,
      token: 'mcp_secret-value',
    }
    api.createMcpToken.mockResolvedValue(created)
    api.fetchMcpTokens.mockResolvedValueOnce({ tokens: TOKENS })
      .mockResolvedValueOnce({ tokens: [...TOKENS, created] })

    renderPage()
    await screen.findByText('Ноутбук')

    await userEvent.type(screen.getByLabelText('Название токена'), '  Мой токен  ')
    await userEvent.click(screen.getByRole('checkbox', { name: 'Запись' }))
    await userEvent.click(screen.getByRole('button', { name: 'Создать токен' }))

    await waitFor(() => {
      expect(api.createMcpToken).toHaveBeenCalledWith({
        name: 'Мой токен',
        allowedTools: ['list_students', 'list_lessons', 'create_lesson'],
      })
    })

    expect(await screen.findByText('Токен создан')).toBeInTheDocument()
    expect(screen.getByText('mcp_secret-value')).toBeInTheDocument()
    expect(JSON.parse(document.querySelector('.mcp-config-snippet').textContent)).toEqual({
      mcpServers: {
        'infsys-tutor': {
          url: 'https://tutor.example.test:8443/mcp',
          headers: { Authorization: 'Bearer mcp_secret-value' },
        },
      },
    })

    await userEvent.click(screen.getByRole('button', { name: 'Скопировать' }))
    expect(writeText).toHaveBeenCalledWith('mcp_secret-value')
    expect(await screen.findByText('Токен скопирован')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Скрыть' }))
    expect(screen.queryByText('mcp_secret-value')).not.toBeInTheDocument()
  })

  it('не отправляет запрос без названия токена', async () => {
    renderPage()
    await screen.findByText('Ноутбук')

    await userEvent.click(screen.getByRole('button', { name: 'Создать токен' }))

    expect(await screen.findByText('Укажите название токена')).toBeInTheDocument()
    expect(api.createMcpToken).not.toHaveBeenCalled()
  })

  it('позволяет включить опасные действия отдельно от чтения и записи', async () => {
    api.createMcpToken.mockResolvedValue({ token: 'mcp_danger' })
    renderPage()
    await screen.findByText('Ноутбук')

    await userEvent.click(screen.getByRole('checkbox', { name: 'Чтение' }))
    await userEvent.click(screen.getByRole('checkbox', { name: 'Опасные действия' }))
    await userEvent.type(screen.getByLabelText('Название токена'), 'Опасный')
    await userEvent.click(screen.getByRole('button', { name: 'Создать токен' }))

    expect(api.createMcpToken).toHaveBeenCalledWith({
      name: 'Опасный', allowedTools: ['cancel_lesson', 'get_student_share_link'],
    })
    expect(await screen.findByText('Токен создан')).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Чтение' })).toBeChecked()
    expect(screen.getByRole('checkbox', { name: 'Опасные действия' })).not.toBeChecked()
  })
})

describe('McpPage: управление токенами', () => {
  it('редактирует название и набор инструментов', async () => {
    const updated = {
      ...TOKENS[0],
      name: 'Рабочий ноутбук',
      allowedTools: ['list_students', 'create_lesson'],
    }
    api.updateMcpToken.mockResolvedValue(updated)

    renderPage()
    const card = (await screen.findByText('Ноутбук')).closest('li')

    await userEvent.click(within(card).getByRole('button', { name: 'Изменить токен' }))
    expect(within(card).getByRole('checkbox', { name: 'Чтение' })).toBePartiallyChecked()
    const nameInput = within(card).getByLabelText('Название токена')
    await userEvent.clear(nameInput)
    await userEvent.type(nameInput, 'Рабочий ноутбук')
    await userEvent.click(within(card).getByRole('checkbox', { name: 'Запись' }))
    await userEvent.click(within(card).getByRole('button', { name: 'Сохранить' }))

    await waitFor(() => {
      expect(api.updateMcpToken).toHaveBeenCalledWith(1, {
        name: 'Рабочий ноутбук',
        allowedTools: ['list_students', 'create_lesson'],
      })
    })
    expect(await within(card).findByText('Рабочий ноутбук')).toBeInTheDocument()
  })

  it('отзывает активный токен после подтверждения и удаляет отозванный', async () => {
    const revoked = { ...TOKENS[0], revoked: true }
    api.updateMcpToken.mockResolvedValue(revoked)
    api.deleteMcpToken.mockResolvedValue(null)

    renderPage()
    const activeCard = (await screen.findByText('Ноутбук')).closest('li')

    await userEvent.click(within(activeCard).getByRole('button', { name: 'Отозвать' }))
    expect(within(activeCard).getByText('Отозвать токен?')).toBeInTheDocument()
    await userEvent.click(within(activeCard).getByRole('button', { name: 'Отозвать' }))

    await waitFor(() => {
      expect(api.updateMcpToken).toHaveBeenCalledWith(1, { revoked: true })
    })
    expect(await within(activeCard).findByText('Отозван')).toBeInTheDocument()
    expect(within(activeCard).queryByRole('button', { name: 'Изменить токен' })).not.toBeInTheDocument()

    const revokedCard = screen.getByText('Старый').closest('li')
    await userEvent.click(within(revokedCard).getByRole('button', { name: 'Удалить токен' }))
    expect(within(revokedCard).getByText('Удалить токен?')).toBeInTheDocument()
    await userEvent.click(within(revokedCard).getByRole('button', { name: 'Удалить' }))

    await waitFor(() => {
      expect(api.deleteMcpToken).toHaveBeenCalledWith(2)
    })
    expect(screen.queryByText('Старый')).not.toBeInTheDocument()
  })
})
