import { NavLink } from 'react-router-dom'
import { useOptionalAuth } from '../context/AuthContext'

export default function AppHeader({ subtitle, bufferMinutes, workDay }) {
  const auth = useOptionalAuth()

  return (
    <header className="topbar">
      <div className="topbar-left">
        <div className="brand">
          <span className="brand-mark" aria-hidden="true" />
          <div>
            <strong>Органайзер репетитора</strong>
            <span className="brand-sub">{subtitle}</span>
          </div>
        </div>

        <nav className="main-nav" aria-label="Разделы">
          <NavLink
            to="/"
            end
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            Календарь
          </NavLink>
          <NavLink
            to="/students"
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            Ученики и планы
          </NavLink>
          <NavLink
            to="/templates"
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            Шаблоны курсов
          </NavLink>
          <NavLink
            to="/preparation"
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            Подготовка
          </NavLink>
          <NavLink
            to="/materials"
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            Материалы
          </NavLink>
          <NavLink
            to="/mcp"
            className={({ isActive }) => (isActive ? 'nav-link nav-link-active' : 'nav-link')}
          >
            MCP
          </NavLink>
        </nav>
      </div>

      <div className="topbar-meta">
        {workDay?.start && workDay?.end && (
          <span className="pill">Рабочий день {workDay.start}–{workDay.end}</span>
        )}
        {typeof bufferMinutes === 'number' && (
          <span className="pill pill-accent">Буфер {bufferMinutes} мин</span>
        )}
        {auth?.user && (
          <>
            <span className="pill">{auth.user.email}</span>
            <button
              type="button"
              className="ghost-button topbar-logout"
              onClick={() => auth.logout()}
            >
              Выйти
            </button>
          </>
        )}
      </div>
    </header>
  )
}
