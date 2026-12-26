import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AuthProvider } from '../context/AuthContext'
import LoginPage from './LoginPage'

vi.mock('../api/client', () => ({
  fetchCurrentTutor: vi.fn(),
  loginTutor: vi.fn(),
  registerTutor: vi.fn(),
  logoutTutor: vi.fn(),
  setUnauthorizedHandler: vi.fn(),
}))

const api = await import('../api/client')

function renderLogin() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/" element={<div>Календарь репетитора</div>} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  )
}

describe('LoginPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    api.fetchCurrentTutor.mockRejectedValue(new Error('Unauthorized'))
  })

  it('позволяет войти, зарегистрироваться и войти в демо-аккаунт', async () => {
    api.loginTutor.mockResolvedValue({
      accessToken: 'tok',
      user: { id: 1, email: 'demo@example.test', bufferMinutes: 5 },
    })
    const user = userEvent.setup()

    renderLogin()
    await screen.findByRole('button', { name: 'Войти в демо-аккаунт (demo@example.test)' })

    // Вкладка регистрации
    await user.click(screen.getByRole('tab', { name: 'Регистрация' }))
    await user.type(screen.getByLabelText('Email'), 'new-tutor@example.com')
    await user.type(screen.getByLabelText('Пароль'), 'secret123')
    api.registerTutor.mockResolvedValue({
      accessToken: 'reg-tok',
      user: { id: 2, email: 'new-tutor@example.com', bufferMinutes: 5 },
    })
    await user.click(screen.getByRole('button', { name: 'Создать аккаунт' }))

    await waitFor(() =>
      expect(api.registerTutor).toHaveBeenCalledWith({
        email: 'new-tutor@example.com',
        password: 'secret123',
      }),
    )
    expect(await screen.findByText('Календарь репетитора')).toBeInTheDocument()
  })

  it('вход в демо-аккаунт вызывает loginTutor с demo@example.test', async () => {
    api.loginTutor.mockResolvedValue({
      accessToken: 'demo-tok',
      user: { id: 1, email: 'demo@example.test', bufferMinutes: 5 },
    })
    const user = userEvent.setup()

    renderLogin()
    const demoBtn = await screen.findByRole('button', {
      name: 'Войти в демо-аккаунт (demo@example.test)',
    })
    await user.click(demoBtn)

    await waitFor(() =>
      expect(api.loginTutor).toHaveBeenCalledWith({
        email: 'demo@example.test',
        password: 'demo',
      }),
    )
    expect(await screen.findByText('Календарь репетитора')).toBeInTheDocument()
  })

  it('показывает понятные ошибки при некорректном email и коротком пароле', async () => {
    const user = userEvent.setup()

    renderLogin()
    await screen.findByRole('button', { name: 'Войти в демо-аккаунт (demo@example.test)' })

    await user.click(screen.getByRole('tab', { name: 'Регистрация' }))
    await user.type(screen.getByLabelText('Email'), 'vanya')
    await user.type(screen.getByLabelText('Пароль'), '123456')
    await user.click(screen.getByRole('button', { name: 'Создать аккаунт' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Введите корректный email')
    expect(api.registerTutor).not.toHaveBeenCalled()

    const emailInput = screen.getByLabelText('Email')
    const passwordInput = screen.getByLabelText('Пароль')
    await user.clear(emailInput)
    await user.type(emailInput, 'vanya@example.com')
    await user.clear(passwordInput)
    await user.type(passwordInput, '123')
    await user.click(screen.getByRole('button', { name: 'Создать аккаунт' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('минимум 6 символов')
    expect(api.registerTutor).not.toHaveBeenCalled()
  })
})
