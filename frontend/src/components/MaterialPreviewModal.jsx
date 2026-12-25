import { useEffect, useState } from 'react'
import { fetchMaterialBlob, getMaterialFileUrl } from '../api/client'
import MaterialDownloadButton from './MaterialDownloadButton'
import { formatBytes } from '../utils/dateTime'

export default function MaterialPreviewModal({
  material,
  onClose,
  fetchBlob,
  fetchDownload,
}) {
  const [state, setState] = useState({ loading: false, url: '', text: null, error: '' })

  useEffect(() => {
    if (!material) {
      setState({ loading: false, url: '', text: null, error: '' })
      return undefined
    }

    let active = true
    let objectUrl = ''
    setState({ loading: true, url: '', text: null, error: '' })

    const loadBlob = fetchBlob || fetchMaterialBlob
    loadBlob(material.id)
      .then(async (blob) => {
        if (!active) return
        if (material.mimeType?.startsWith('text/')) {
          const text = await blob.text()
          if (active) {
            setState({ loading: false, url: '', text, error: '' })
          }
        } else {
          objectUrl = URL.createObjectURL(blob)
          if (active) {
            setState({ loading: false, url: objectUrl, text: null, error: '' })
          } else {
            URL.revokeObjectURL(objectUrl)
          }
        }
      })
      .catch((requestError) => {
        if (active) {
          setState({ loading: false, url: '', text: null, error: requestError.message })
        }
      })

    return () => {
      active = false
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl)
      }
    }
  }, [material, fetchBlob])

  if (!material) {
    return null
  }

  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div
        className="modal modal-wide"
        role="dialog"
        aria-modal="true"
        aria-labelledby="preview-modal-title"
        onClick={(event) => event.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <h2 id="preview-modal-title">{material.originalName}</h2>
            <p className="modal-sub">
              {formatBytes(material.sizeBytes)} · {material.mimeType}
            </p>
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label="Закрыть">
            ×
          </button>
        </div>
        <div className="modal-body">
          {state.loading && <p className="empty-note">Загружаю файл для просмотра…</p>}
          {state.error && <p className="alert">{state.error}</p>}
          {!state.loading && !state.error && state.text !== null && (
            <pre className="preview-text">{state.text}</pre>
          )}
          {!state.loading && !state.error && state.url && (
            material.mimeType?.startsWith('image/') ? (
              <img src={state.url} alt={material.originalName} className="preview-image" />
            ) : (
              <iframe src={state.url} title={material.originalName} className="preview-frame" />
            )
          )}
          <div className="modal-actions">
            {fetchDownload ? (
              <MaterialDownloadButton key={material.id} material={material} fetchDownload={fetchDownload} />
            ) : (
              <a href={getMaterialFileUrl(material.id, true)} download={material.originalName}
                className="ghost-button link-button">
                Скачать оригинал
              </a>
            )}
            <button type="button" className="primary-button" onClick={onClose}>
              Закрыть
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
