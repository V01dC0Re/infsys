import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import MaterialsPage from './MaterialsPage'

vi.mock('../api/client', () => ({
  fetchMaterials: vi.fn(),
  uploadMaterial: vi.fn(),
  deleteMaterial: vi.fn(),
  getMaterialFileUrl: vi.fn((id, download) => `/api/v1/materials/${id}/file?download=${Boolean(download)}`),
  fetchMaterialBlob: vi.fn(),
}))

const api = await import('../api/client')

describe('MaterialsPage', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('показывает квоту и предупреждает при превышении QUOTA_EXCEEDED', async () => {
    api.fetchMaterials.mockResolvedValue({
      usedBytes: 1024,
      quotaBytes: 2048,
      materials: [
        {
          id: 5,
          originalName: 'plan.pdf',
          mimeType: 'application/pdf',
          sizeBytes: 1024,
          status: 'READY',
          createdAt: '2026-12-18T09:00:00Z',
          previewable: true,
        },
      ],
    })
    const quotaErr = new Error('Превышена квота дискового пространства')
    quotaErr.code = 'QUOTA_EXCEEDED'
    quotaErr.status = 409
    api.uploadMaterial.mockRejectedValue(quotaErr)

    const user = userEvent.setup()
    render(
      <MemoryRouter>
        <MaterialsPage />
      </MemoryRouter>,
    )

    expect(await screen.findByText('plan.pdf')).toBeInTheDocument()
    expect(screen.getByText('Файлов: 1')).toBeInTheDocument()

    const fileInput = document.querySelector('input[type="file"]')
    const bigFile = new File(['hello'], 'oversize.pdf', { type: 'application/pdf' })
    await user.upload(fileInput, bigFile)

    await waitFor(() => {
      expect(api.uploadMaterial).toHaveBeenCalledWith({ file: bigFile })
    })
    expect(await screen.findByText('Квота хранилища исчерпана')).toBeInTheDocument()
  })
})
