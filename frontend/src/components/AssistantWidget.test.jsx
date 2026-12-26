import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AuthProvider } from '../context/AuthContext'
import AssistantWidget from './AssistantWidget'

vi.mock('../api/client', () => ({
  fetchCurrentTutor: vi.fn(),
  loginTutor: vi.fn(),
  registerTutor: vi.fn(),
  logoutTutor: vi.fn(),
  setUnauthorizedHandler: vi.fn(),
  sendAssistantMessage: vi.fn(),
}))

const api = await import('../api/client')

async function renderWidget() {
  api.fetchCurrentTutor.mockResolvedValue({ id: 42, email: 'demo@example.test', bufferMinutes: 5 })
  const utils = render(
    <AuthProvider>
      <AssistantWidget />
    </AuthProvider>,
  )
  await screen.findByRole('button', { name: 'Открыть помощника' })
  return utils
}

describe('AssistantWidget', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    window.localStorage.clear()
  })

  it('открывает настройки при первом запуске, валидирует и сохраняет конфиг в localStorage', async () => {
    const user = userEvent.setup()
    await renderWidget()

    await user.click(screen.getByRole('button', { name: 'Открыть помощника' }))
    expect(screen.getByRole('dialog', { name: 'Помощник' })).toBeInTheDocument()

    await user.type(screen.getByLabelText(/^Base URL/), 'ftp://invalid.local')
    await user.type(screen.getByLabelText(/^Модель/), 'gpt-4o-mini')
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))
    expect(screen.getByRole('alert')).toHaveTextContent('http:// или https://')

    await user.clear(screen.getByLabelText(/^Base URL/))
    await user.type(screen.getByLabelText(/^Base URL/), 'https://api.openai.com/v1')
    await user.type(screen.getByLabelText(/^API-ключ/), 'sk-test-123')
    await user.click(screen.getByRole('button', { name: 'Сохранить' }))

    expect(JSON.parse(window.localStorage.getItem('infsys_assistant_config'))).toEqual({
      baseUrl: 'https://api.openai.com/v1',
      apiKey: 'sk-test-123',
      model: 'gpt-4o-mini',
    })
    expect(screen.getByText('Спросите о расписании, учениках, свободных окнах или попросите поставить занятие. Опасные действия я всегда уточню кнопкой подтверждения.')).toBeInTheDocument()
  })

  it('отправляет сообщение, рисует чип инструмента и уведомляет страницы об изменениях', async () => {
    window.localStorage.setItem(
      'infsys_assistant_config',
      JSON.stringify({ baseUrl: 'https://api.openai.com/v1', apiKey: 'sk-ok', model: 'gpt-4o-mini' }),
    )
    api.sendAssistantMessage.mockResolvedValue({
      reply: 'Добавил занятие для Анны.',
      toolEvents: [{ name: 'create_lesson', title: 'Создать занятие', ok: true, group: 'WRITE' }],
      dataChanged: true,
      pendingAction: null,
    })

    const onDataChanged = vi.fn()
    window.addEventListener('infsys:data-changed', onDataChanged)

    const user = userEvent.setup()
    await renderWidget()
    await user.click(screen.getByRole('button', { name: 'Открыть помощника' }))

    await user.type(screen.getByPlaceholderText(/Напишите задачу/), 'Поставь Анне урок{Enter}')

    expect(await screen.findByText('Добавил занятие для Анны.')).toBeInTheDocument()
    expect(screen.getByText('✓ Создать занятие')).toBeInTheDocument()
    expect(onDataChanged).toHaveBeenCalledTimes(1)
    expect(api.sendAssistantMessage).toHaveBeenCalledWith(expect.objectContaining({
      llmConfig: { baseUrl: 'https://api.openai.com/v1', apiKey: 'sk-ok', model: 'gpt-4o-mini' },
    }))
    expect(JSON.parse(window.localStorage.getItem('infsys_assistant_history_42'))).toHaveLength(2)

    await user.click(screen.getByRole('button', { name: 'Очистить чат' }))
    expect(window.localStorage.getItem('infsys_assistant_history_42')).toBe('[]')
    window.removeEventListener('infsys:data-changed', onDataChanged)
  })

  it('показывает карточку подтверждения для опасного действия и отправляет решение пользователя', async () => {
    window.localStorage.setItem(
      'infsys_assistant_config',
      JSON.stringify({ baseUrl: 'https://api.openai.com/v1', apiKey: 'sk-ok', model: 'gpt-4o-mini' }),
    )
    const pending = {
      toolCallId: 'call_del',
      name: 'cancel_lesson',
      title: 'Отменить занятие',
      arguments: { lessonId: 12, version: 3 },
      summary: 'Отменить занятие',
      continuationMessages: [{ role: 'user', content: 'Отмени урок 12' }],
      remainingToolCalls: [],
    }
    api.sendAssistantMessage
      .mockResolvedValueOnce({
        reply: '',
        toolEvents: [{ name: 'list_lessons', title: 'Расписание за период', ok: true, group: 'READ' }],
        dataChanged: false,
        pendingAction: pending,
      })
      .mockResolvedValueOnce({
        reply: 'Занятие отменено.',
        toolEvents: [{ name: 'cancel_lesson', title: 'Отменить занятие', ok: true, group: 'WRITE' }],
        dataChanged: true,
        pendingAction: null,
      })

    const onDataChanged = vi.fn()
    window.addEventListener('infsys:data-changed', onDataChanged)

    const user = userEvent.setup()
    await renderWidget()
    await user.click(screen.getByRole('button', { name: 'Открыть помощника' }))
    await user.click(screen.getByRole('button', { name: 'Какие уроки сегодня?' }))

    expect(await screen.findByText('Подтвердите действие')).toBeInTheDocument()
    expect(screen.getByText('Отменить занятие')).toBeInTheDocument()
    expect(screen.getByText('ID занятия')).toBeInTheDocument()
    expect(screen.getByText('12')).toBeInTheDocument()
    expect(onDataChanged).not.toHaveBeenCalled()

    await user.click(screen.getByRole('button', { name: 'Подтвердить' }))

    expect(await screen.findByText('Занятие отменено.')).toBeInTheDocument()
    expect(onDataChanged).toHaveBeenCalledTimes(1)
    await waitFor(() => {
      expect(api.sendAssistantMessage).toHaveBeenLastCalledWith(expect.objectContaining({
        pendingDecision: expect.objectContaining({
          toolCallId: 'call_del',
          name: 'cancel_lesson',
          approved: true,
        }),
      }))
    })
    window.removeEventListener('infsys:data-changed', onDataChanged)
  })

  it('показывает ошибку провайдера, не ломая чат', async () => {
    window.localStorage.setItem(
      'infsys_assistant_config',
      JSON.stringify({ baseUrl: 'https://api.openai.com/v1', apiKey: 'bad', model: 'gpt-4o-mini' }),
    )
    api.sendAssistantMessage.mockRejectedValue(
      new Error('API-ключ отклонён провайдером (401). Проверьте ключ в настройках помощника.'),
    )

    const user = userEvent.setup()
    await renderWidget()
    await user.click(screen.getByRole('button', { name: 'Открыть помощника' }))
    await user.click(screen.getByRole('button', { name: 'Список моих учеников' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('API-ключ отклонён провайдером (401)')
  })
})
