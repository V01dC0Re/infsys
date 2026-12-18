import { useCallback, useEffect, useState } from 'react'
import Icon from './Icon'
import {
  attachMaterialToCourseLesson,
  detachMaterialFromCourseLesson,
  fetchCourseLessonMaterials,
  fetchMaterials,
  getMaterialFileUrl,
} from '../api/client'
import { formatBytes } from '../utils/dateTime'

export default function CourseLessonMaterials({ studentLessonId, locked = false, disabled = false }) {
  const [attached, setAttached] = useState([])
  const [library, setLibrary] = useState([])
  const [selectedId, setSelectedId] = useState('')
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const [attachedRes, libRes] = await Promise.all([
        fetchCourseLessonMaterials(studentLessonId),
        fetchMaterials(),
      ])
      const items = attachedRes.materials || []
      const all = libRes.materials || []
      setAttached(items)
      setLibrary(all)
      const attachedIds = new Set(items.map((m) => m.id))
      const firstAvailable = all.find((m) => !attachedIds.has(m.id))
      setSelectedId(firstAvailable ? String(firstAvailable.id) : '')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [studentLessonId])

  useEffect(() => {
    load()
  }, [load])

  const attachedIds = new Set(attached.map((m) => m.id))
  const available = library.filter((m) => !attachedIds.has(m.id))

  const handleAttach = async () => {
    if (!selectedId) return
    setBusy(true)
    setError('')
    try {
      await attachMaterialToCourseLesson(Number(selectedId), studentLessonId)
      await load()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setBusy(false)
    }
  }

  const handleDetach = async (materialId) => {
    setBusy(true)
    setError('')
    try {
      await detachMaterialFromCourseLesson(materialId, studentLessonId)
      await load()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="course-materials-box">
      {error && <p className="alert">{error}</p>}
      {loading ? (
        <p className="empty-note">Загружаю материалы урока…</p>
      ) : (
        <>
          {attached.length === 0 ? (
            <p className="empty-note">К этому уроку курса материалы не прикреплены.</p>
          ) : (
            <ul className="course-materials-list">
              {attached.map((mat) => (
                <li key={mat.id} className="course-material-item">
                  <span>
                    {mat.originalName} ({formatBytes(mat.sizeBytes)})
                  </span>
                  <div className="action-group">
                    <a
                      href={getMaterialFileUrl(mat.id, true)}
                      download={mat.originalName}
                      className="ghost-button link-button"
                    >
                      Скачать
                    </a>
                    {!locked && (
                      <button
                        type="button"
                        className="icon-button icon-button-compact icon-button-danger"
                        onClick={() => handleDetach(mat.id)}
                        disabled={busy || disabled}
                        aria-label={`Открепить ${mat.originalName}`}
                        title="Открепить от урока курса"
                      >
                        <Icon name="trash" size={14} />
                      </button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}

          {!locked && available.length > 0 && (
            <div className="assign-controls">
              <select
                value={selectedId}
                onChange={(e) => setSelectedId(e.target.value)}
                disabled={busy || disabled}
                aria-label="Выбрать материал из библиотеки"
              >
                {available.map((mat) => (
                  <option key={mat.id} value={mat.id}>
                    {mat.originalName} ({formatBytes(mat.sizeBytes)})
                  </option>
                ))}
              </select>
              <button
                type="button"
                className="ghost-button"
                onClick={handleAttach}
                disabled={busy || disabled || !selectedId}
              >
                Прикрепить файл
              </button>
            </div>
          )}
        </>
      )}
    </div>
  )
}
