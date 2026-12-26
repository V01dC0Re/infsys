import { NavLink } from 'react-router-dom'
import { useOptionalAuth } from '../context/AuthContext'

const sections = [
  ['/', 'Календарь'],
  ['/students', 'Ученики'],
  ['/templates', 'Шаблоны'],
  ['/preparation', 'Подготовка'],
  ['/materials', 'Материалы'],
  ['/settings/mcp', 'MCP'],
]

export default function AppHeader() {
  const auth = useOptionalAuth()

  return (
    <header className="topbar tutor-topbar">
      <div className="brand tutor-brand">
        <span className="brand-mark" aria-hidden="true" />
        <strong>Органайзер репетитора</strong>
      </div>

      <nav className="main-nav" aria-label="Разделы">
        {sections.map(([path, label]) => (
          <NavLink key={path} to={path} end={path === '/'}
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}>
            {label}
          </NavLink>
        ))}
      </nav>

      {auth?.user && (
        <details className="account-menu"
          onBlur={(event) => {
            if (!event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false
          }}
          onKeyDown={(event) => {
            if (event.key === 'Escape') {
              event.currentTarget.open = false
              event.currentTarget.querySelector('summary').focus()
            }
          }}>
          <summary>{auth.user.email === 'demo@example.test' ? 'Демо' : 'Аккаунт'}</summary>
          <div className="account-menu-panel">
            <span>{auth.user.email}</span>
            <button type="button" className="ghost-button" onClick={() => auth.logout()}>
              Выйти
            </button>
          </div>
        </details>
      )}
    </header>
  )
}
