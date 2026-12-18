import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import LessonWorkspacePage from './LessonWorkspacePage'

const fakeBoardApi = {
  getSceneElements: () => [{ id: 'rect-1', type: 'rectangle' }],
  getAppState: () => ({ viewBackgroundColor: '#ffffff', currentItemFontFamily: 1, gridSize: null }),
  getFiles: () => ({}),
}

vi.mock('@excalidraw/excalidraw', async () => {
  const React = await import('react')
  return {
    Excalidraw: function MockExcalidraw({ excalidrawAPI, onChange }) {
      const mountedRef = React.useRef(false)
      React.useEffect(() => {
        if (mountedRef.current) return
        mountedRef.current = true
        excalidrawAPI?.(fakeBoardApi)
        onChange?.([], { viewBackgroundColor: '#ffffff', currentItemFontFamily: 1, gridSize: null }, {})
      }, [excalidrawAPI, onChange])
      return (
        <div data-testid="mock-excalidraw">
          Доска готова
          <button
            type="button"
            onClick={() =>
              onChange?.(
                [{ id: 'rect-1', version: 2, versionNonce: 42 }],
                { viewBackgroundColor: '#ffffff', currentItemFontFamily: 1, gridSize: null },
                {},
              )
            }
          >
            Нарисовать
          </button>
        </div>
      )
    },
  }
})

vi.mock('../api/client', () => ({
  fetchLessonWorkspace: vi.fn(),
  fetchMaterials: vi.fn(),
  updateLessonPreparation: vi.fn(),
  uploadMaterial: vi.fn(),
  attachMaterialToLesson: vi.fn(),
  detachMaterialFromLesson: vi.fn(),
  saveLessonBoard: vi.fn(),
  getMaterialFileUrl: vi.fn((id, download) => `/api/v1/materials/${id}/file?download=${Boolean(download)}`),
  fetchMaterialBlob: vi.fn(),
}))

const api = await import('../api/client')

describe('LessonWorkspacePage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('загружает рабочее место, материалы из двух источников и сохраняет доску', async () => {
    api.fetchLessonWorkspace.mockResolvedValue({
      lessonId: 9,
      studentId: 1,
      studentName: 'Анна Смирнова',
      startAt: '2026-12-18T10:00:00Z',
      endAt: '2026-12-18T11:00:00Z',
      status: 'SCHEDULED',
      version: 0,
      homeworkChecked: true,
      materialsReady: false,
      linksAttached: false,
      homeworkFormulated: false,
      topics: [{ id: 101, title: 'Тригонометрия', position: 0, lessonPosition: 0, completed: false }],
      materials: [
        {
          id: 7,
          originalName: 'formulas.pdf',
          mimeType: 'application/pdf',
          sizeBytes: 1200,
          previewable: true,
          sources: ['LESSON', 'COURSE_LESSON'],
        },
      ],
      boardVersion: null,
      sceneData: {},
    })
    api.fetchMaterials.mockResolvedValue({ usedBytes: 1200, quotaBytes: 1024 ** 3, materials: [] })
    api.saveLessonBoard.mockResolvedValue({
      lessonId: 9,
      version: 0,
      sceneData: { elements: [{ id: 'rect-1', type: 'rectangle' }] },
    })

    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/lessons/9']}>
        <Routes>
          <Route path="/lessons/:lessonId" element={<LessonWorkspacePage />} />
        </Routes>
      </MemoryRouter>,
    )

    expect(await screen.findByText('Анна Смирнова')).toBeInTheDocument()
    expect(screen.getByText('formulas.pdf')).toBeInTheDocument()
    expect(screen.getByText('Из урока курса')).toBeInTheDocument()
    expect(await screen.findByTestId('mock-excalidraw')).toBeInTheDocument()
    expect(screen.getByText('Пустая доска')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Нарисовать' }))
    expect(screen.getByText('Есть несохранённые изменения')).toBeInTheDocument()

    const saveBtn = screen.getByRole('button', { name: 'Сохранить доску' })
    await waitFor(() => expect(saveBtn).toBeEnabled())
    await user.click(saveBtn)

    await waitFor(() => {
      expect(api.saveLessonBoard).toHaveBeenCalledWith(9, {
        version: null,
        sceneData: {
          elements: [{ id: 'rect-1', type: 'rectangle' }],
          appState: { viewBackgroundColor: '#ffffff', currentItemFontFamily: 1, gridSize: null },
          files: {},
        },
      })
    })

    expect(await screen.findByText('Сохранена · v0')).toBeInTheDocument()
  })
})
