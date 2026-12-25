import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import { AuthProvider, useAuth } from './context/AuthContext'
import CalendarPage from './pages/CalendarPage'
import LoginPage from './pages/LoginPage'
import MaterialsPage from './pages/MaterialsPage'
import McpPage from './pages/McpPage'
import PreparationPage from './pages/PreparationPage'
import StudentPortalPage from './pages/StudentPortalPage'
import StudentsPage from './pages/StudentsPage'
import TemplatesPage from './pages/TemplatesPage'

function RequireTutor({ children }) {
  const { user, loading } = useAuth()
  const location = useLocation()

  if (loading) {
    return (
      <div className="auth-shell">
        <div className="card">
          <p className="empty-note">Проверяю авторизацию…</p>
        </div>
      </div>
    )
  }

  if (!user) {
    return <Navigate to="/login" state={{ from: location.pathname }} replace />
  }

  return children
}

function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/s/:token" element={<StudentPortalPage />} />
          <Route path="/portal" element={<StudentPortalPage />} />
          <Route path="/portal/:portalToken" element={<StudentPortalPage />} />
          <Route path="/" element={<RequireTutor><CalendarPage /></RequireTutor>} />
          <Route path="/preparation" element={<RequireTutor><PreparationPage /></RequireTutor>} />
          <Route path="/materials" element={<RequireTutor><MaterialsPage /></RequireTutor>} />
          <Route path="/students" element={<RequireTutor><StudentsPage /></RequireTutor>} />
          <Route path="/students/:studentId" element={<RequireTutor><StudentsPage /></RequireTutor>} />
          <Route path="/templates" element={<RequireTutor><TemplatesPage /></RequireTutor>} />
          <Route path="/mcp" element={<RequireTutor><McpPage /></RequireTutor>} />
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  )
}

export default App
