import { useState } from 'react'
import Icon from './Icon'

export default function MaterialDownloadButton({ material, fetchDownload }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function download() {
    setBusy(true)
    setError('')
    try {
      const blob = await fetchDownload(material.id)
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = material.originalName
      document.body.append(link)
      link.click()
      link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (requestError) {
      setError(requestError.message || 'Не удалось скачать файл')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="portal-download">
      <button
        type="button"
        className="ghost-button portal-file-action"
        aria-label={`Скачать ${material.originalName}`}
        title={`Скачать ${material.originalName}`}
        disabled={busy}
        onClick={download}
      >
        <Icon name="download" />
        {busy ? 'Загружаю…' : 'Скачать'}
      </button>
      {error && <span className="portal-download-error" role="alert">{error}</span>}
    </div>
  )
}
