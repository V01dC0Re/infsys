import { useCallback, useEffect, useRef, useState } from 'react'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import MaterialPreviewModal from '../components/MaterialPreviewModal'
import {
  deleteMaterial,
  fetchMaterials,
  getMaterialFileUrl,
  uploadMaterial,
} from '../api/client'
import { formatBytes, formatShortDateTime } from '../utils/dateTime'

const MAX_FILE_BYTES = 50 * 1024 * 1024

export default function MaterialsPage() {
  const [library, setLibrary] = useState({ usedBytes: 0, quotaBytes: 1024 ** 3, materials: [] })
  const [loading, setLoading] = useState(true)
  const [uploading, setUploading] = useState(false)
  const [deletingId, setDeletingId] = useState(null)
  const [confirmDeleteId, setConfirmDeleteId] = useState(null)
  const [query, setQuery] = useState('')
  const [error, setError] = useState('')
  const [quotaModalMessage, setQuotaModalMessage] = useState('')
  const [previewItem, setPreviewItem] = useState(null)

  const fileInputRef = useRef(null)

  const loadLibrary = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const response = await fetchMaterials()
      setLibrary(response)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadLibrary()
  }, [loadLibrary])

  const handleFileSelected = async (event) => {
    const file = event.target.files?.[0]
    if (!file) return
    if (fileInputRef.current) {
      fileInputRef.current.value = ''
    }
    if (file.size === 0) {
      setError('Файл не должен быть пустым')
      return
    }
    if (file.size > MAX_FILE_BYTES) {
      setError('Максимальный размер одного файла — 50 МБ')
      return
    }

    setUploading(true)
    setError('')
    setQuotaModalMessage('')
    try {
      await uploadMaterial({ file })
      await loadLibrary()
    } catch (requestError) {
      if (requestError.code === 'QUOTA_EXCEEDED') {
        setQuotaModalMessage(requestError.message)
      } else {
        setError(requestError.message)
      }
    } finally {
      setUploading(false)
    }
  }

  const handleDelete = async (materialId) => {
    setDeletingId(materialId)
    setError('')
    try {
      await deleteMaterial(materialId)
      setConfirmDeleteId(null)
      if (previewItem?.id === materialId) {
        setPreviewItem(null)
      }
      await loadLibrary()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setDeletingId(null)
    }
  }

  const usedPercent = library.quotaBytes > 0
    ? Math.min(100, Math.round((library.usedBytes / library.quotaBytes) * 100))
    : 0

  const filteredMaterials = library.materials.filter((item) =>
    item.originalName.toLowerCase().includes(query.trim().toLowerCase()),
  )

  return (
    <div className="app">
      <AppHeader subtitle="Учебные файлы и дисковая квота" />

      <main className="page-container">
        <div className="page-header-row">
          <div>
            <h1>Библиотека материалов</h1>
            <p className="page-lead">
              Загружайте задания и конспекты (до 50 МБ) и прикрепляйте их к урокам или занятиям.
            </p>
          </div>
          <label className="primary-button upload-trigger">
            <Icon name="upload" />
            <span>{uploading ? 'Загружаю…' : 'Загрузить файл'}</span>
            <input
              ref={fileInputRef}
              type="file"
              className="sr-only"
              onChange={handleFileSelected}
              disabled={uploading}
            />
          </label>
        </div>

        {error && <p className="alert">{error}</p>}

        <section className="card prep-summary-card">
          <div className="prep-summary-head">
            <div>
              <h2>Использование хранилища</h2>
              <p className="card-hint">
                Занято <strong>{formatBytes(library.usedBytes)}</strong> из{' '}
                <strong>{formatBytes(library.quotaBytes)}</strong> ({usedPercent}%).
              </p>
            </div>
            <span className={usedPercent >= 90 ? 'pill pill-warn' : 'pill pill-accent'}>
              Файлов: {library.materials.length}
            </span>
          </div>
          <div className="progress-track" aria-label={`Использовано ${usedPercent}% квоты`}>
            <div
              className={usedPercent >= 90 ? 'progress-fill progress-fill-warn' : 'progress-fill'}
              style={{ width: `${usedPercent}%` }}
            />
          </div>
        </section>

        <section className="card">
          <div className="materials-toolbar">
            <h2>Файлы ({filteredMaterials.length})</h2>
            <input
              type="search"
              className="search-input"
              placeholder="Поиск по названию файла…"
              value={query}
              onChange={(event) => setQuery(event.target.value)}
            />
          </div>

          {loading ? (
            <p className="empty-note">Загружаю библиотеку…</p>
          ) : filteredMaterials.length === 0 ? (
            <p className="empty-note">
              {library.materials.length === 0
                ? 'Библиотека пуста. Загрузите первый файл кнопкой выше.'
                : 'Ничего не найдено по вашему запросу.'}
            </p>
          ) : (
            <ul className="material-list">
              {filteredMaterials.map((item) => (
                <li key={item.id} className="material-row">
                  <div className="material-main">
                    <span className="material-icon" aria-hidden="true">
                      <Icon name="file" size={18} />
                    </span>
                    <div className="material-info">
                      <strong>{item.originalName}</strong>
                      <span className="material-meta">
                        {formatBytes(item.sizeBytes)} · {item.mimeType} ·{' '}
                        {formatShortDateTime(item.createdAt)}
                      </span>
                    </div>
                  </div>
                  <div className="action-group">
                    {item.previewable && (
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => setPreviewItem(item)}
                      >
                        Предпросмотр
                      </button>
                    )}
                    <a
                      href={getMaterialFileUrl(item.id, true)}
                      download={item.originalName}
                      className="ghost-button link-button"
                    >
                      Скачать
                    </a>
                    {confirmDeleteId === item.id ? (
                      <div className="action-group">
                        <button
                          type="button"
                          className="danger-button"
                          onClick={() => handleDelete(item.id)}
                          disabled={deletingId === item.id}
                        >
                          Удалить
                        </button>
                        <button
                          type="button"
                          className="ghost-button"
                          onClick={() => setConfirmDeleteId(null)}
                          disabled={deletingId === item.id}
                        >
                          Отмена
                        </button>
                      </div>
                    ) : (
                      <button
                        type="button"
                        className="icon-button icon-button-danger"
                        onClick={() => setConfirmDeleteId(item.id)}
                        disabled={deletingId === item.id}
                        aria-label={`Удалить ${item.originalName}`}
                        title="Удалить файл"
                      >
                        <Icon name="trash" />
                      </button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </section>
      </main>

      {quotaModalMessage && (
        <div className="modal-backdrop" role="presentation" onClick={() => setQuotaModalMessage('')}>
          <div
            className="modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="quota-modal-title"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="modal-header">
              <h2 id="quota-modal-title">Квота хранилища исчерпана</h2>
              <button
                type="button"
                className="icon-button"
                onClick={() => setQuotaModalMessage('')}
                aria-label="Закрыть"
              >
                ×
              </button>
            </div>
            <div className="modal-body">
              <p className="alert">{quotaModalMessage}</p>
              <p className="empty-note">
                Занято {formatBytes(library.usedBytes)} из {formatBytes(library.quotaBytes)}.
                Удалите ненужные материалы или освободите место для загрузки новых файлов.
              </p>
              <div className="modal-actions">
                <button
                  type="button"
                  className="primary-button"
                  onClick={() => setQuotaModalMessage('')}
                >
                  Понятно
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      <MaterialPreviewModal material={previewItem} onClose={() => setPreviewItem(null)} />
    </div>
  )
}
