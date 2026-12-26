import { useState } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'

export default function LoginPage() {
  const { user, loading, login, register } = useAuth()
  const location = useLocation()
  const [mode, setMode] = useState('login')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState('')

  if (!loading && user) {
    const destination = location.state?.from || '/'
    return <Navigate to={destination} replace />
  }

  const handleSubmit = async (event) => {
    event.preventDefault()
    const trimmedEmail = email.trim()
    if (!trimmedEmail) {
      setError('Укажите email')
      return
    }
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      setError('Введите корректный email (например, name@example.com)')
      return
    }
    if (!password) {
      setError('Укажите пароль')
      return
    }
    if (mode === 'register' && password.length < 6) {
      setError('Пароль должен содержать минимум 6 символов')
      return
    }

    setSubmitting(true)
    setError('')
    try {
      if (mode === 'register') {
        await register({ email: trimmedEmail, password })
      } else {
        await login({ email: trimmedEmail, password })
      }
    } catch (requestError) {
      setError(requestError.message || 'Не удалось выполнить вход')
    } finally {
      setSubmitting(false)
    }
  }

  const handleDemoLogin = async () => {
    setSubmitting(true)
    setError('')
    try {
      await login({ email: 'demo@example.test', password: 'demo' })
    } catch (requestError) {
      setError(requestError.message || 'Демо-аккаунт не найден в базе данных')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="auth-shell">
      <div className="card auth-card">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true" />
          <div>
            <strong>Органайзер репетитора</strong>
            <span className="brand-sub">Личный кабинет преподавателя</span>
          </div>
        </div>

        <div className="segmented segmented-full" role="tablist" aria-label="Вход и регистрация">
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'login'}
            className={mode === 'login' ? 'seg-btn seg-active' : 'seg-btn'}
            onClick={() => {
              setMode('login')
              setError('')
            }}
            disabled={submitting}
          >
            Вход
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={mode === 'register'}
            className={mode === 'register' ? 'seg-btn seg-active' : 'seg-btn'}
            onClick={() => {
              setMode('register')
              setError('')
            }}
            disabled={submitting}
          >
            Регистрация
          </button>
        </div>

        {error && <p className="alert" role="alert">{error}</p>}

        <form className="stack-sm" onSubmit={handleSubmit} noValidate>
          <label className="field">
            <span>Email</span>
            <input
              type="email"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
              placeholder="tutor@example.com"
              autoComplete="email"
              disabled={submitting}
              required
            />
          </label>
          <label className="field">
            <span>Пароль</span>
            <input
              type="password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              placeholder={mode === 'register' ? 'Минимум 6 символов' : 'Введите пароль'}
              minLength={mode === 'register' ? 6 : undefined}
              autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
              disabled={submitting}
              required
            />
          </label>
          <button type="submit" className="primary-button" disabled={submitting}>
            {submitting
              ? 'Подождите…'
              : mode === 'register'
                ? 'Создать аккаунт'
                : 'Войти'}
          </button>
        </form>

        {mode === 'login' && (
          <div className="auth-demo-box">
            <span className="empty-note">Для ознакомления с готовыми курсами и расписанием:</span>
            <button
              type="button"
              className="ghost-button"
              onClick={handleDemoLogin}
              disabled={submitting}
            >
              Войти в демо-аккаунт (demo@example.test)
            </button>
          </div>
        )}
      </div>
    </div>
  )
}
