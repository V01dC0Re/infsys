import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import AssistantWidget from './components/AssistantWidget'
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

function TutorLayout() {
  return (
    <RequireTutor>
      <Outlet />
      <AssistantWidget />
    </RequireTutor>
  )
}

function App() {
  return (
    <BrowserRouter>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/s/:token" element={<StudentPortalPage />} />
          <Route element={<TutorLayout />}>
            <Route path="/" element={<CalendarPage />} />
            <Route path="/preparation" element={<PreparationPage />} />
            <Route path="/materials" element={<MaterialsPage />} />
            <Route path="/students" element={<StudentsPage />} />
            <Route path="/students/:studentId" element={<StudentsPage />} />
            <Route path="/templates" element={<TemplatesPage />} />
            <Route path="/settings/mcp" element={<McpPage />} />
          </Route>
        </Routes>
      </AuthProvider>
    </BrowserRouter>
  )
}

export default App
