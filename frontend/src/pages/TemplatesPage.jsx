import { useCallback, useEffect, useRef, useState } from 'react'
import {
  addTemplateLesson,
  archiveTemplateLesson,
  createTemplate,
  deleteTemplate,
  fetchTemplates,
  reorderTemplateLessons,
  restoreTemplateLesson,
  updateTemplate,
  updateTemplateLesson,
} from '../api/client'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import { canMoveToGap, gapFromPointer, moveToGap } from '../utils/lessonOrder'

export default function TemplatesPage() {
  const [templates, setTemplates] = useState([])
  const [selectedId, setSelectedId] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const [creatingTemplate, setCreatingTemplate] = useState(false)
  const [newTplTitle, setNewTplTitle] = useState('')
  const [newTplDescription, setNewTplDescription] = useState('')

  const [editingTemplate, setEditingTemplate] = useState(false)
  const [editTplTitle, setEditTplTitle] = useState('')
  const [editTplDescription, setEditTplDescription] = useState('')

  const [newLessonTitle, setNewLessonTitle] = useState('')
  const [newLessonDescription, setNewLessonDescription] = useState('')

  const [editingLessonId, setEditingLessonId] = useState(null)
  const [editLessonTitle, setEditLessonTitle] = useState('')
  const [editLessonDescription, setEditLessonDescription] = useState('')

  // Архивные уроки скрыты по умолчанию: API отдаёт их всегда, но в списке
  // они появляются только по явному переключателю.
  const [showArchived, setShowArchived] = useState(false)

  // Перетаскивание уроков (нативный HTML5 drag&drop): подсвечивается не строка,
  // а разрыв между уроками, куда урок и встанет.
  const [draggingLessonId, setDraggingLessonId] = useState(null)
  const [dropGap, setDropGap] = useState(null)

  const [saving, setSaving] = useState(false)

  const selectedIdRef = useRef(selectedId)
  selectedIdRef.current = selectedId
  const requestId = useRef(0)

  const loadTemplates = useCallback(async (preferId = null) => {
    const current = ++requestId.current
    setLoading(true)
    setError('')
    try {
      const res = await fetchTemplates()
      if (current !== requestId.current) {
        return
      }
      const list = res.templates || []
      setTemplates(list)
      const targetId = preferId ?? selectedIdRef.current
      setSelectedId(targetId && list.some((t) => t.id === targetId) ? targetId : list[0]?.id ?? null)
    } catch (err) {
      if (current !== requestId.current) {
        return
      }
      setError(err.message)
    } finally {
      if (current === requestId.current) {
        setLoading(false)
      }
    }
  }, [])

  useEffect(() => {
    loadTemplates()
  }, [loadTemplates])

  const selected = templates.find((t) => t.id === selectedId) || null
  const visibleLessons = selected
    ? selected.lessons.filter((lesson) => showArchived || !lesson.archived)
    : []
  const archivedCount = selected ? selected.lessons.filter((lesson) => lesson.archived).length : 0
  // Скрытые уроки остаются на своих позициях: в reorder уходит полный список.
  const hiddenLessonIds = selected
    ? selected.lessons.filter((lesson) => lesson.archived && !showArchived).map((lesson) => lesson.id)
    : []

  const replaceTemplateInState = (updated) => {
    setTemplates((prev) => prev.map((t) => (t.id === updated.id ? updated : t)))
  }

  const handleCreateTemplate = async (event) => {
    event.preventDefault()
    if (!newTplTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const created = await createTemplate({
        title: newTplTitle.trim(),
        description: newTplDescription.trim() || null,
      })
      setTemplates((prev) => [...prev, created])
      setSelectedId(created.id)
      setNewTplTitle('')
      setNewTplDescription('')
      setCreatingTemplate(false)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const startEditTemplate = () => {
    if (!selected) return
    setEditTplTitle(selected.title)
    setEditTplDescription(selected.description || '')
    setEditingTemplate(true)
  }

  const handleUpdateTemplate = async (event) => {
    event.preventDefault()
    if (!selected || !editTplTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateTemplate(selected.id, {
        title: editTplTitle.trim(),
        description: editTplDescription.trim() || null,
      })
      replaceTemplateInState(updated)
      setEditingTemplate(false)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteTemplate = async () => {
    if (!selected) return
    const deletedId = selected.id
    setSaving(true)
    setError('')
    try {
      await deleteTemplate(deletedId)
      const remaining = templates.filter((t) => t.id !== deletedId)
      setTemplates(remaining)
      // Позднее удаление не должно перебивать выбор, сделанный пользователем.
      if (selectedIdRef.current === deletedId) {
        setSelectedId(remaining[0]?.id ?? null)
        setEditingTemplate(false)
      }
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleAddLesson = async (event) => {
    event.preventDefault()
    if (!selected || !newLessonTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await addTemplateLesson(selected.id, {
        title: newLessonTitle.trim(),
        description: newLessonDescription.trim() || null,
      })
      replaceTemplateInState(updated)
      setNewLessonTitle('')
      setNewLessonDescription('')
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const startEditLesson = (lesson) => {
    setEditingLessonId(lesson.id)
    setEditLessonTitle(lesson.title)
    setEditLessonDescription(lesson.description || '')
  }

  const handleSaveLesson = async (event) => {
    event.preventDefault()
    if (!selected || !editingLessonId || !editLessonTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateTemplateLesson(selected.id, editingLessonId, {
        title: editLessonTitle.trim(),
        description: editLessonDescription.trim() || null,
      })
      replaceTemplateInState(updated)
      setEditingLessonId(null)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleArchiveLesson = async (lessonId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      const updated = await archiveTemplateLesson(selected.id, lessonId)
      replaceTemplateInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleRestoreLesson = async (lessonId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      const updated = await restoreTemplateLesson(selected.id, lessonId)
      replaceTemplateInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDragStart = (event, lessonId) => {
    event.dataTransfer.effectAllowed = 'move'
    event.dataTransfer.setData('text/plain', String(lessonId))
    setDraggingLessonId(lessonId)
  }

  /**
   * Линия показывает разрыв под курсором: верхняя половина строки — перед ней,
   * нижняя — после. Поэтому верхняя половина первой строки — начало списка,
   * а нижняя половина последней — его конец.
   */
  const gapForRow = (event, index) =>
    gapFromPointer(index, event.currentTarget.getBoundingClientRect(), event.clientY)

  const handleDragOver = (event, index) => {
    if (draggingLessonId == null || !selected) {
      return
    }
    const gap = gapForRow(event, index)
    if (!canMoveToGap(selected.lessons, draggingLessonId, gap, { hiddenIds: hiddenLessonIds })) {
      // Недопустимый разрыв: линии нет, drop не разрешаем.
      setDropGap(null)
      return
    }
    // preventDefault разрешает drop: только в допустимом разрыве.
    event.preventDefault()
    event.dataTransfer.dropEffect = 'move'
    setDropGap(gap)
  }

  const handleDragEnd = () => {
    setDraggingLessonId(null)
    setDropGap(null)
  }

  const handleDragLeaveList = (event) => {
    if (!event.currentTarget.contains(event.relatedTarget)) {
      setDropGap(null)
    }
  }

  const handleDropLesson = async (event, index) => {
    event.preventDefault()
    const draggedId = draggingLessonId ?? Number(event.dataTransfer.getData('text/plain'))
    const gap = dropGap ?? gapForRow(event, index)
    handleDragEnd()
    if (!selected || draggedId == null || Number.isNaN(draggedId)) return
    const nextOrder = moveToGap(selected.lessons, draggedId, gap, { hiddenIds: hiddenLessonIds })
    if (!nextOrder) return

    setSaving(true)
    setError('')
    try {
      const updated = await reorderTemplateLessons(selected.id, nextOrder.map((lesson) => lesson.id))
      replaceTemplateInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="app">
      <AppHeader subtitle="Библиотека мастер-шаблонов курсов" />

      <main className="layout layout-wide">
        <aside className="panel">
          <section className="card">
            <div className="section-head">
              <h2>Шаблоны курсов</h2>
              <button
                type="button"
                className="text-button"
                onClick={() => setCreatingTemplate((prev) => !prev)}
              >
                {creatingTemplate ? 'Скрыть' : '+ Новый'}
              </button>
            </div>

            {creatingTemplate && (
              <form className="inline-form" onSubmit={handleCreateTemplate}>
                <label className="field">
                  <span>Название курса</span>
                  <input
                    type="text"
                    placeholder="Например, ОГЭ математика"
                    value={newTplTitle}
                    onChange={(e) => setNewTplTitle(e.target.value)}
                    disabled={saving}
                    required
                  />
                </label>
                <label className="field">
                  <span>Описание</span>
                  <textarea
                    rows={2}
                    placeholder="Краткое описание программы"
                    value={newTplDescription}
                    onChange={(e) => setNewTplDescription(e.target.value)}
                    disabled={saving}
                  />
                </label>
                <button type="submit" className="primary-button" disabled={saving}>
                  Создать шаблон
                </button>
              </form>
            )}

            {loading ? (
              <p className="empty-note">Загружаю…</p>
            ) : templates.length === 0 ? (
              <p className="empty-note">Шаблонов пока нет. Создайте первый курс.</p>
            ) : (
              <ul className="entity-list">
                {templates.map((tpl) => (
                  <li key={tpl.id}>
                    <button
                      type="button"
                      className={tpl.id === selectedId ? 'entity-item entity-active' : 'entity-item'}
                      onClick={() => {
                        setSelectedId(tpl.id)
                        setEditingTemplate(false)
                        setEditingLessonId(null)
                      }}
                    >
                      <span className="entity-title">{tpl.title}</span>
                      <span className="entity-meta">{tpl.lessons.length} уроков</span>
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </aside>

        <section className="workspace">
          {error && <p className="alert">{error}</p>}

          {!selected ? (
            <div className="card">
              <p className="empty-note">Выберите шаблон слева или создайте новый мастер-шаблон курса.</p>
            </div>
          ) : (
            <div className="stack-lg">
              <section className="card">
                {!editingTemplate ? (
                  <div className="detail-header">
                    <div>
                      <h1 className="page-title">{selected.title}</h1>
                      <p className="card-hint">
                        {selected.description || 'Описание не заполнено. Уроки попадают в курс ученика как ссылки: правка контента видна ученикам сразу.'}
                      </p>
                    </div>
                    <div className="action-group">
                      <button
                        type="button"
                        className="icon-button"
                        onClick={startEditTemplate}
                        aria-label="Редактировать шаблон"
                        title="Редактировать шаблон"
                      >
                        <Icon name="edit" />
                      </button>
                      <button
                        type="button"
                        className="icon-button icon-button-danger"
                        onClick={handleDeleteTemplate}
                        disabled={saving}
                        aria-label="Удалить шаблон"
                        title="Удалить шаблон"
                      >
                        <Icon name="trash" />
                      </button>
                    </div>
                  </div>
                ) : (
                  <form className="stack-sm" onSubmit={handleUpdateTemplate}>
                    <label className="field">
                      <span>Название шаблона</span>
                      <input
                        type="text"
                        value={editTplTitle}
                        onChange={(e) => setEditTplTitle(e.target.value)}
                        disabled={saving}
                        required
                      />
                    </label>
                    <label className="field">
                      <span>Описание</span>
                      <textarea
                        rows={2}
                        value={editTplDescription}
                        onChange={(e) => setEditTplDescription(e.target.value)}
                        disabled={saving}
                      />
                    </label>
                    <div className="modal-actions">
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => setEditingTemplate(false)}
                        disabled={saving}
                      >
                        Отмена
                      </button>
                      <button type="submit" className="primary-button" disabled={saving}>
                        Сохранить
                      </button>
                    </div>
                  </form>
                )}
              </section>

              <section className="card">
                <div className="section-head">
                  <h2>
                    Уроки шаблона ({visibleLessons.length}
                    {archivedCount > 0 ? ` из ${selected.lessons.length}` : ''})
                  </h2>
                  {archivedCount > 0 && (
                    <button
                      type="button"
                      className="text-button"
                      onClick={() => setShowArchived((prev) => !prev)}
                    >
                      {showArchived ? 'Скрыть удалённые' : `Показать удалённые (${archivedCount})`}
                    </button>
                  )}
                </div>

                {selected.lessons.length === 0 ? (
                  <p className="empty-note">Добавьте первый урок курса в форме ниже.</p>
                ) : visibleLessons.length === 0 ? (
                  <p className="empty-note">Все уроки удалены из шаблона — включите показ удалённых.</p>
                ) : (
                  <ul className="curriculum-list" onDragLeave={handleDragLeaveList}>
                    {visibleLessons.map((lesson, index) => (
                        <li
                          key={lesson.id}
                          data-lesson-row={lesson.id}
                          data-drop-before={dropGap === index ? 'true' : 'false'}
                          data-drop-after={
                            dropGap === visibleLessons.length && index === visibleLessons.length - 1
                              ? 'true'
                              : 'false'
                          }
                          className={[
                            'curriculum-row',
                            lesson.archived ? 'curriculum-row-archived' : '',
                            draggingLessonId === lesson.id ? 'curriculum-row-dragging' : '',
                          ]
                            .filter(Boolean)
                            .join(' ')}
                          draggable={!saving && editingLessonId !== lesson.id}
                          onDragStart={(event) => handleDragStart(event, lesson.id)}
                          onDragOver={(event) => handleDragOver(event, index)}
                          onDrop={(event) => handleDropLesson(event, index)}
                          onDragEnd={handleDragEnd}
                        >
                        {editingLessonId === lesson.id ? (
                          <form className="stack-sm full-width" onSubmit={handleSaveLesson}>
                            <label className="field">
                              <span>Название урока</span>
                              <input
                                type="text"
                                value={editLessonTitle}
                                onChange={(e) => setEditLessonTitle(e.target.value)}
                                required
                              />
                            </label>
                            <label className="field">
                              <span>Описание</span>
                              <textarea
                                rows={2}
                                value={editLessonDescription}
                                onChange={(e) => setEditLessonDescription(e.target.value)}
                              />
                            </label>
                            <div className="modal-actions">
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => setEditingLessonId(null)}
                              >
                                Отмена
                              </button>
                              <button type="submit" className="primary-button" disabled={saving}>
                                Сохранить урок
                              </button>
                            </div>
                          </form>
                        ) : (
                          <>
                            <div className="order-controls">
                              <span className="drag-handle" title="Перетащите, чтобы изменить порядок">
                                ⠿
                              </span>
                              <span className="topic-pos">#{index + 1}</span>
                            </div>

                            <div className="curriculum-body">
                              <div className="curriculum-title-row">
                                <strong>{lesson.title}</strong>
                                {lesson.archived && (
                                  <span className="meta-chip meta-chip-muted">удалён из шаблона</span>
                                )}
                              </div>
                              {lesson.description && <p className="curriculum-desc">{lesson.description}</p>}
                            </div>

                            <div className="action-group">
                              <button
                                type="button"
                                className="icon-button"
                                onClick={() => startEditLesson(lesson)}
                                disabled={saving}
                                aria-label="Изменить урок"
                                title="Изменить урок"
                              >
                                <Icon name="edit" />
                              </button>
                              {lesson.archived ? (
                                <button
                                  type="button"
                                  className="icon-button"
                                  onClick={() => handleRestoreLesson(lesson.id)}
                                  disabled={saving}
                                  aria-label="Вернуть урок в шаблон"
                                  title="Вернуть урок в шаблон"
                                >
                                  <Icon name="restore" />
                                </button>
                              ) : (
                                <button
                                  type="button"
                                  className="icon-button icon-button-danger"
                                  onClick={() => handleArchiveLesson(lesson.id)}
                                  disabled={saving}
                                  aria-label="Удалить урок из шаблона"
                                  title="Удалить урок из шаблона"
                                >
                                  <Icon name="trash" />
                                </button>
                              )}
                            </div>
                          </>
                        )}
                        </li>
                    ))}
                  </ul>
                )}

                <form className="add-box" onSubmit={handleAddLesson}>
                  <h3>Добавить урок в шаблон</h3>
                  <label className="field">
                    <span>Название урока</span>
                    <input
                      type="text"
                      placeholder="Например, Тригонометрические уравнения"
                      value={newLessonTitle}
                      onChange={(e) => setNewLessonTitle(e.target.value)}
                      disabled={saving}
                      required
                    />
                  </label>
                  <label className="field">
                    <span>Описание (необязательно)</span>
                    <textarea
                      rows={2}
                      placeholder="Ключевые подтемы, задачи, методические заметки"
                      value={newLessonDescription}
                      onChange={(e) => setNewLessonDescription(e.target.value)}
                      disabled={saving}
                    />
                  </label>
                  <div className="modal-actions">
                    <button type="submit" className="primary-button" disabled={saving}>
                      + Добавить урок
                    </button>
                  </div>
                </form>
              </section>
            </div>
          )}
        </section>
      </main>
    </div>
  )
}
