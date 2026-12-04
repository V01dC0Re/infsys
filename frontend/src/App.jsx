import { BrowserRouter, Routes, Route } from 'react-router-dom'
import SlotFinderPage from './pages/SlotFinderPage'

function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<SlotFinderPage />} />
      </Routes>
    </BrowserRouter>
  )
}

export default App
