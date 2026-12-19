import { useEffect, useState } from 'react'
import { fetchMaterials, getMaterialFileUrl } from '../api/client'
import Icon from './Icon'
import MaterialPreviewModal from './MaterialPreviewModal'
import { formatBytes } from '../utils/dateTime'

/**
 * Блок материалов урока или курса: прикрепление файлов из библиотеки,
 * открепление своих, скрытие и возврат унаследованных из шаблона.
 *
 * Данные приходят уже разрешёнными с сервера (итоговый список урока курса
 * или материалы шаблона), действия делегируются странице: она обновляет
 * курс/шаблон ответом API.
 */
export default function LessonMaterials({
  materials = [],
  hiddenMaterials = [],
  readOnly = false,
  disabled = false,
  editing = false,
  hint = null,
  onAttach,
  onDetach,
}) {
  const [library, setLibrary] = useState([])
  const [selectedId, setSelectedId] = useState('')
  const [showHidden, setShowHidden] = useState(false)
  const [preview, setPreview] = useState(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    fetchMaterials()
      .then((res) => setLibrary(res.materials || []))
      .catch(() => setLibrary([]))
  }, [])

  const attachedIds = new Set(materials.map((item) => item.id))
  const available = library.filter((item) => !attachedIds.has(item.id))
  const busyNow = busy || disabled

  useEffect(() => {
    if (available.length === 0) {
      setSelectedId('')
    } else if (!available.some((item) => String(item.id) === selectedId)) {
      setSelectedId(String(available[0].id))
    }
  }, [available, selectedId])

  const run = async (task) => {
    setBusy(true)
    try {
      await task()
    } finally {
      setBusy(false)
    }
  }

  const handleAttach = () => {
    if (!selectedId || !onAttach) return
    run(() => onAttach(Number(selectedId)))
  }

  const handleDetach = (materialId) => {
    if (!onDetach) return
    run(() => onDetach(materialId))
  }

  const hasAttachControls = !readOnly && editing && available.length > 0
  const hasContent = hint || materials.length > 0 || hiddenMaterials.length > 0 || hasAttachControls
  if (!hasContent) {
    return <MaterialPreviewModal material={preview} onClose={() => setPreview(null)} />
  }

  return (
    <div className="course-materials-box">
      {hint && <p className="empty-note">{hint}</p>}
      {materials.length > 0 && (
        <ul className="course-materials-list">
          {materials.map((item) => (
            <li key={item.id} className="course-material-item">
              <span className="course-material-name">
                {item.previewable ? (
                  <button type="button" className="text-button" onClick={() => setPreview(item)}>
                    {item.originalName}
                  </button>
                ) : (
                  <span>{item.originalName}</span>
                )}{' '}
                <span className="material-meta">({formatBytes(item.sizeBytes)})</span>
                {item.inherited && (
                  <span className="meta-chip meta-chip-muted">из шаблона</span>
                )}
              </span>
              <span className="action-group">
                <a
                  href={getMaterialFileUrl(item.id, true)}
                  download={item.originalName}
                  className="ghost-button link-button"
                >
                  Скачать
                </a>
                {!readOnly && (
                  <button
                    type="button"
                    className="icon-button icon-button-compact icon-button-danger"
                    onClick={() => handleDetach(item.id)}
                    disabled={busyNow}
                    aria-label={`Открепить ${item.originalName}`}
                    title={item.inherited ? 'Скрыть унаследованный файл' : 'Открепить от урока'}
                  >
                    <Icon name="trash" size={14} />
                  </button>
                )}
              </span>
            </li>
          ))}
        </ul>
      )}

      {hiddenMaterials.length > 0 && (
        <div>
          <button
            type="button"
            className="text-button"
            onClick={() => setShowHidden((prev) => !prev)}
          >
            {showHidden ? 'Скрыть скрытые файлы' : `Скрытые из шаблона (${hiddenMaterials.length})`}
          </button>
          {showHidden && (
            <ul className="course-materials-list">
              {hiddenMaterials.map((item) => (
                <li key={item.id} className="course-material-item">
                  <span className="course-material-name">
                    <span>{item.originalName}</span>{' '}
                    <span className="meta-chip meta-chip-muted">скрыт</span>
                  </span>
                  {!readOnly && (
                    <button
                      type="button"
                      className="ghost-button"
                      onClick={() => handleAttachHidden(item)}
                      disabled={busyNow}
                      title="Вернуть унаследованный файл"
                    >
                      Вернуть
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {!readOnly && editing && available.length > 0 && (
        <div className="assign-controls">
          <select
            value={selectedId}
            onChange={(event) => setSelectedId(event.target.value)}
            disabled={busyNow}
            aria-label="Выбрать материал из библиотеки"
          >
            {available.map((item) => (
              <option key={item.id} value={item.id}>
                {item.originalName} ({formatBytes(item.sizeBytes)})
              </option>
            ))}
          </select>
          <button
            type="button"
            className="ghost-button"
            onClick={handleAttach}
            disabled={busyNow || !selectedId}
          >
            Прикрепить файл
          </button>
        </div>
      )}

      <MaterialPreviewModal material={preview} onClose={() => setPreview(null)} />
    </div>
  )

  function handleAttachHidden(item) {
    if (!onAttach) return
    run(() => onAttach(item.id))
  }
}
