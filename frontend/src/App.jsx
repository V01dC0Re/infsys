import { BrowserRouter, Routes, Route } from 'react-router-dom'
import CalendarPage from './pages/CalendarPage'
import MaterialsPage from './pages/MaterialsPage'
import McpPage from './pages/McpPage'
import PreparationPage from './pages/PreparationPage'
import StudentsPage from './pages/StudentsPage'
import TemplatesPage from './pages/TemplatesPage'

function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<CalendarPage />} />
        <Route path="/preparation" element={<PreparationPage />} />
        <Route path="/materials" element={<MaterialsPage />} />
        <Route path="/students" element={<StudentsPage />} />
        <Route path="/students/:studentId" element={<StudentsPage />} />
        <Route path="/templates" element={<TemplatesPage />} />
        <Route path="/mcp" element={<McpPage />} />
      </Routes>
    </BrowserRouter>
  )
}

export default App
