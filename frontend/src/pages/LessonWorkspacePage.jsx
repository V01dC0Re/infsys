import { Suspense, lazy, useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import MaterialPreviewModal from '../components/MaterialPreviewModal'
import {
  attachMaterialToLesson,
  detachMaterialFromLesson,
  fetchLessonWorkspace,
  fetchMaterials,
  getMaterialFileUrl,
  saveLessonBoard,
  updateLessonPreparation,
  uploadMaterial,
} from '../api/client'
import { LESSON_STATUS_META, formatBytes, formatFullDate, formatTimeRange } from '../utils/dateTime'

const Excalidraw = lazy(() =>
  import('@excalidraw/excalidraw').then((mod) => ({ default: mod.Excalidraw })),
)

const CHECKLIST_ITEMS = [
  { key: 'homeworkChecked', label: 'Домашнее задание проверено' },
  { key: 'materialsReady', label: 'Материалы подготовлены' },
  { key: 'linksAttached', label: 'Ссылки прикреплены' },
  { key: 'homeworkFormulated', label: 'Новое ДЗ сформулировано' },
]

function serializeAppState(appState) {
  if (!appState) {
    return { viewBackgroundColor: '#ffffff', currentItemFontFamily: 1, gridSize: null }
  }
  return {
    viewBackgroundColor: appState.viewBackgroundColor || '#ffffff',
    currentItemFontFamily: appState.currentItemFontFamily ?? 1,
    gridSize: appState.gridSize ?? null,
  }
}

function boardSignature(elements, appState, files) {
  const safeElements = Array.isArray(elements)
    ? elements.map((el) => `${el.id}:${el.version ?? 0}:${el.versionNonce ?? 0}:${el.isDeleted ? 1 : 0}`)
    : []
  const persistedState = serializeAppState(appState)
  const fileKeys = files && typeof files === 'object' ? Object.keys(files).sort() : []
  return JSON.stringify({ elements: safeElements, appState: persistedState, files: fileKeys })
}

export default function LessonWorkspacePage() {
  const { lessonId } = useParams()
  const numericLessonId = Number(lessonId)

  const [workspace, setWorkspace] = useState(null)
  const [libraryMaterials, setLibraryMaterials] = useState([])
  const [attachMaterialId, setAttachMaterialId] = useState('')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const [checklistBusy, setChecklistBusy] = useState(false)
  const [materialBusy, setMaterialBusy] = useState(false)
  const [previewItem, setPreviewItem] = useState(null)

  const [excalidrawApi, setExcalidrawApi] = useState(null)
  const [boardVersion, setBoardVersion] = useState(null)
  const [boardDirty, setBoardDirty] = useState(false)
  const [boardSaving, setBoardSaving] = useState(false)
  const [boardMessage, setBoardMessage] = useState('')
  const [boardRenderKey, setBoardRenderKey] = useState(0)

  const fileInputRef = useRef(null)
  const savedSignatureRef = useRef(boardSignature([], null, {}))

  const loadWorkspace = useCallback(async ({ reloadBoard = false } = {}) => {
    setLoading(true)
    setError('')
    try {
      const [ws, lib] = await Promise.all([
        fetchLessonWorkspace(numericLessonId),
        fetchMaterials(),
      ])
      setWorkspace(ws)
      setLibraryMaterials(lib.materials || [])
      setBoardVersion(ws.boardVersion)
      if (reloadBoard) {
        const raw = ws?.sceneData || {}
        savedSignatureRef.current = boardSignature(raw.elements, raw.appState, raw.files)
        setBoardDirty(false)
        setBoardRenderKey((k) => k + 1)
      }
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [numericLessonId])

  useEffect(() => {
    setBoardDirty(false)
    loadWorkspace({ reloadBoard: true })
  }, [loadWorkspace])

  const initialBoardData = useMemo(() => {
    const raw = workspace?.sceneData
    if (!raw || typeof raw !== 'object') {
      return { elements: [], appState: { viewBackgroundColor: '#ffffff' }, files: {} }
    }
    return {
      elements: Array.isArray(raw.elements) ? raw.elements : [],
      appState: {
        viewBackgroundColor: raw.appState?.viewBackgroundColor || '#ffffff',
        ...(raw.appState || {}),
      },
      files: raw.files && typeof raw.files === 'object' ? raw.files : {},
    }
  }, [workspace?.sceneData])

  const availableToAttach = useMemo(() => {
    const directIds = new Set(
      (workspace?.materials || [])
        .filter((m) => m.sources?.includes('LESSON'))
        .map((m) => m.id),
    )
    return libraryMaterials.filter((m) => !directIds.has(m.id))
  }, [libraryMaterials, workspace?.materials])

  useEffect(() => {
    if (availableToAttach.length > 0 && !availableToAttach.some((m) => String(m.id) === attachMaterialId)) {
      setAttachMaterialId(String(availableToAttach[0].id))
    } else if (availableToAttach.length === 0) {
      setAttachMaterialId('')
    }
  }, [availableToAttach, attachMaterialId])

  const handleToggleChecklist = async (fieldKey) => {
    if (!workspace) return
    setChecklistBusy(true)
    setError('')
    try {
      const updated = await updateLessonPreparation(numericLessonId, {
        version: workspace.version,
        homeworkChecked: workspace.homeworkChecked,
        materialsReady: workspace.materialsReady,
        linksAttached: workspace.linksAttached,
        homeworkFormulated: workspace.homeworkFormulated,
        [fieldKey]: !workspace[fieldKey],
      })
      setWorkspace((prev) => ({
        ...prev,
        version: updated.version,
        homeworkChecked: updated.homeworkChecked,
        materialsReady: updated.materialsReady,
        linksAttached: updated.linksAttached,
        homeworkFormulated: updated.homeworkFormulated,
      }))
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setChecklistBusy(false)
    }
  }

  const handleUploadToLesson = async (event) => {
    const file = event.target.files?.[0]
    if (!file) return
    if (fileInputRef.current) {
      fileInputRef.current.value = ''
    }
    setMaterialBusy(true)
    setError('')
    try {
      await uploadMaterial({ file, lessonId: numericLessonId })
      await loadWorkspace()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setMaterialBusy(false)
    }
  }

  const handleAttachExisting = async () => {
    if (!attachMaterialId) return
    setMaterialBusy(true)
    setError('')
    try {
      await attachMaterialToLesson(Number(attachMaterialId), numericLessonId)
      await loadWorkspace()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setMaterialBusy(false)
    }
  }

  const handleDetachFromLesson = async (materialId) => {
    setMaterialBusy(true)
    setError('')
    try {
      await detachMaterialFromLesson(materialId, numericLessonId)
      await loadWorkspace()
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setMaterialBusy(false)
    }
  }

  const handleExcalidrawApi = useCallback((api) => {
    setExcalidrawApi(api)
  }, [])

  const handleBoardChange = useCallback((elements, appState, files) => {
    const nextSignature = boardSignature(elements, appState, files)
    const isDirty = nextSignature !== savedSignatureRef.current
    setBoardDirty(isDirty)
    if (isDirty) {
      setBoardMessage('')
    }
  }, [])

  const handleSaveBoard = async () => {
    if (!excalidrawApi) return
    setBoardSaving(true)
    setError('')
    setBoardMessage('')
    try {
      const elements = excalidrawApi.getSceneElements()
      const appState = serializeAppState(excalidrawApi.getAppState())
      const files = excalidrawApi.getFiles()
      const saved = await saveLessonBoard(numericLessonId, {
        version: boardVersion,
        sceneData: { elements, appState, files },
      })
      savedSignatureRef.current = boardSignature(elements, appState, files)
      setBoardVersion(saved.version)
      setBoardDirty(false)
      setBoardMessage(`Сохранено (версия v${saved.version})`)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setBoardSaving(false)
    }
  }

  const statusMeta = workspace
    ? (LESSON_STATUS_META[workspace.status] || LESSON_STATUS_META.SCHEDULED)
    : LESSON_STATUS_META.SCHEDULED

  return (
    <div className="app">
      <AppHeader subtitle="Рабочее место занятия и интерактивная доска" />

      <main className="page-container workspace-page">
        <div className="workspace-topbar">
          <div className="workspace-breadcrumbs">
            <Link to="/" className="ghost-button link-button">
              ← Календарь
            </Link>
            <Link to="/preparation" className="ghost-button link-button">
              Подготовка
            </Link>
          </div>
          {workspace && (
            <div className="workspace-heading">
              <div>
                <div className="badge-row">
                  <span className={`status-badge ${statusMeta.badgeClass}`}>{statusMeta.label}</span>
                  <span className="version-tag">Занятие v{workspace.version}</span>
                </div>
                <h1>
                  <Link to={`/students/${workspace.studentId}`} className="inline-link">
                    {workspace.studentName}
                  </Link>
                </h1>
                <p className="page-lead">
                  {formatFullDate(workspace.startAt)} · {formatTimeRange(workspace.startAt, workspace.endAt)}
                </p>
              </div>
            </div>
          )}
        </div>

        {error && (
          <div className="alert modal-alert">
            <span>{error}</span>
            <button
              type="button"
              className="ghost-button alert-action"
              onClick={() => loadWorkspace({ reloadBoard: true })}
            >
              Перезагрузить
            </button>
          </div>
        )}

        {loading && !workspace ? (
          <section className="card">
            <p className="empty-note">Загружаю рабочее место урока…</p>
          </section>
        ) : workspace && (
          <div className="workspace-layout">
            <aside className="workspace-sidebar">
              <section className="card">
                <div className="section-head">
                  <h2>Темы занятия</h2>
                  <Link to={`/students/${workspace.studentId}`} className="inline-link">
                    Курс →
                  </Link>
                </div>
                {workspace.topics.length === 0 ? (
                  <p className="empty-note">Уроки курса не привязаны.</p>
                ) : (
                  <ul className="topic-list">
                    {workspace.topics.map((topic, index) => (
                      <li key={topic.id} className="topic-item">
                        <span className="topic-pos">#{index + 1}</span>
                        <span className={topic.completed ? 'topic-title topic-done' : 'topic-title'}>
                          {topic.title}
                        </span>
                        {topic.completed && <span className="topic-flag">Пройден</span>}
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              <section className="card">
                <h2>Подготовка к занятию</h2>
                <div className="checklist-stack">
                  {CHECKLIST_ITEMS.map((item) => (
                    <label key={item.key} className="checklist-item">
                      <input
                        type="checkbox"
                        className="item-check"
                        checked={Boolean(workspace[item.key])}
                        onChange={() => handleToggleChecklist(item.key)}
                        disabled={checklistBusy}
                      />
                      <span>{item.label}</span>
                    </label>
                  ))}
                </div>
              </section>

              <section className="card">
                <div className="section-head">
                  <h2>Планшет материалов</h2>
                  <label className="ghost-button upload-trigger-compact">
                    <Icon name="upload" size={14} />
                    <span>Загрузить</span>
                    <input
                      ref={fileInputRef}
                      type="file"
                      className="sr-only"
                      onChange={handleUploadToLesson}
                      disabled={materialBusy}
                    />
                  </label>
                </div>

                {availableToAttach.length > 0 && (
                  <div className="assign-controls">
                    <select
                      value={attachMaterialId}
                      onChange={(event) => setAttachMaterialId(event.target.value)}
                      disabled={materialBusy}
                      aria-label="Выбрать файл из библиотеки"
                    >
                      {availableToAttach.map((mat) => (
                        <option key={mat.id} value={mat.id}>
                          {mat.originalName} ({formatBytes(mat.sizeBytes)})
                        </option>
                      ))}
                    </select>
                    <button
                      type="button"
                      className="ghost-button"
                      onClick={handleAttachExisting}
                      disabled={materialBusy || !attachMaterialId}
                    >
                      Прикрепить
                    </button>
                  </div>
                )}

                {workspace.materials.length === 0 ? (
                  <p className="empty-note">Материалы к занятию пока не прикреплены.</p>
                ) : (
                  <ul className="ws-material-list">
                    {workspace.materials.map((mat) => {
                      const canDetachDirect = mat.sources?.includes('LESSON')
                      return (
                        <li key={mat.id} className="ws-material-item">
                          <div className="ws-material-head">
                            <strong>{mat.originalName}</strong>
                            <span className="material-meta">{formatBytes(mat.sizeBytes)}</span>
                          </div>
                          <div className="badge-row">
                            {mat.sources?.includes('LESSON') && (
                              <span className="meta-chip">К занятию</span>
                            )}
                            {mat.sources?.includes('COURSE_LESSON') && (
                              <span className="meta-chip meta-chip-muted">Из урока курса</span>
                            )}
                          </div>
                          <div className="action-group">
                            {mat.previewable && (
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => setPreviewItem(mat)}
                              >
                                Открыть
                              </button>
                            )}
                            <a
                              href={getMaterialFileUrl(mat.id, true)}
                              download={mat.originalName}
                              className="ghost-button link-button"
                            >
                              Скачать
                            </a>
                            {canDetachDirect && (
                              <button
                                type="button"
                                className="icon-button icon-button-compact icon-button-danger"
                                onClick={() => handleDetachFromLesson(mat.id)}
                                disabled={materialBusy}
                                aria-label={`Открепить ${mat.originalName}`}
                                title="Открепить от занятия"
                              >
                                <Icon name="trash" size={14} />
                              </button>
                            )}
                          </div>
                        </li>
                      )
                    })}
                  </ul>
                )}
              </section>
            </aside>

            <section className="card board-panel">
              <div className="board-toolbar">
                <div className="board-status-group">
                  <h2>Интерактивная доска</h2>
                  <span className={boardDirty ? 'pill pill-warn' : 'pill'}>
                    {boardDirty
                      ? 'Есть несохранённые изменения'
                      : boardVersion === null
                        ? 'Пустая доска'
                        : `Сохранена · v${boardVersion}`}
                  </span>
                  {boardMessage && <span className="board-saved-msg">{boardMessage}</span>}
                </div>
                <button
                  type="button"
                  className="primary-button"
                  onClick={handleSaveBoard}
                  disabled={boardSaving || !excalidrawApi}
                >
                  {boardSaving ? 'Сохраняю…' : 'Сохранить доску'}
                </button>
              </div>

              <div className="board-canvas-shell">
                <Suspense fallback={<p className="empty-note">Загружаю интерактивную доску…</p>}>
                  <Excalidraw
                    key={`${numericLessonId}-${boardRenderKey}`}
                    excalidrawAPI={handleExcalidrawApi}
                    initialData={initialBoardData}
                    langCode="ru-RU"
                    onChange={handleBoardChange}
                  />
                </Suspense>
              </div>
            </section>
          </div>
        )}
      </main>

      <MaterialPreviewModal material={previewItem} onClose={() => setPreviewItem(null)} />
    </div>
  )
}
