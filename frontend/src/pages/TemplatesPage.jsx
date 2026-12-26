import { Fragment, useCallback, useEffect, useRef, useState } from 'react'
import {
  addTemplateLesson,
  archiveTemplateLesson,
  attachTemplateLessonMaterial,
  attachTemplateMaterial,
  createTemplate,
  deleteTemplate,
  detachTemplateLessonMaterial,
  detachTemplateMaterial,
  fetchTemplates,
  reorderTemplateLessons,
  restoreTemplateLesson,
  updateTemplate,
  updateTemplateLesson,
} from '../api/client'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import LessonMaterials from '../components/LessonMaterials'
import { useLessonReorder } from '../hooks/useLessonReorder'

const EMPTY_LESSONS = []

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

  useEffect(() => {
    const onDataChanged = () => loadTemplates()
    window.addEventListener('infsys:data-changed', onDataChanged)
    return () => window.removeEventListener('infsys:data-changed', onDataChanged)
  }, [loadTemplates])

  const selected = templates.find((t) => t.id === selectedId) || null
  const archivedCount = selected ? selected.lessons.filter((lesson) => lesson.archived).length : 0
  // Скрытые уроки остаются на своих позициях: в reorder уходит полный список.
  const hiddenLessonIds = selected
    ? selected.lessons.filter((lesson) => lesson.archived && !showArchived).map((lesson) => lesson.id)
    : []

  const replaceTemplateInState = (updated) => {
    setTemplates((prev) => prev.map((t) => (t.id === updated.id ? updated : t)))
  }

  // Режим изменения порядка: локальный черновик, сохранение только по кнопке.
  const order = useLessonReorder({
    lessons: selected ? selected.lessons : EMPTY_LESSONS,
    hiddenIds: hiddenLessonIds,
    scopeKey: selected ? selected.id : null,
    onSave: async (lessonIds) => {
      if (!selected) return false
      setSaving(true)
      setError('')
      try {
        const updated = await reorderTemplateLessons(selected.id, lessonIds)
        replaceTemplateInState(updated)
        return true
      } catch (err) {
        setError(err.message)
        return false
      } finally {
        setSaving(false)
      }
    },
  })
  const visibleLessons = order.visibleLessons

  const handleAttachTemplateMaterial = async (materialId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      replaceTemplateInState(await attachTemplateMaterial(selected.id, materialId))
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDetachTemplateMaterial = async (materialId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      replaceTemplateInState(await detachTemplateMaterial(selected.id, materialId))
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleAttachLessonMaterial = async (lessonId, materialId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      replaceTemplateInState(await attachTemplateLessonMaterial(selected.id, lessonId, materialId))
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDetachLessonMaterial = async (lessonId, materialId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      replaceTemplateInState(await detachTemplateLessonMaterial(selected.id, lessonId, materialId))
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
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

  return (
    <div className="app">
      <AppHeader />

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
                <LessonMaterials
                  materials={selected.materials || []}
                  disabled={saving}
                  editing={editingTemplate}
                  hint="Материалы курса: видны всем ученикам, чьи курсы назначены из шаблона"
                  onAttach={handleAttachTemplateMaterial}
                  onDetach={handleDetachTemplateMaterial}
                />
              </section>

              <section className="card">
                <div className="section-head">
                  <h2>
                    Уроки шаблона ({visibleLessons.length}
                    {archivedCount > 0 ? ` из ${selected.lessons.length}` : ''})
                  </h2>
                  <div className="action-group">
                    {archivedCount > 0 && (
                      <button
                        type="button"
                        className="text-button"
                        onClick={() => setShowArchived((prev) => !prev)}
                        disabled={order.editing}
                      >
                        {showArchived ? 'Скрыть удалённые' : `Показать удалённые (${archivedCount})`}
                      </button>
                    )}
                    {!order.editing && selected.lessons.length > 1 && (
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={order.startEditing}
                        disabled={saving}
                      >
                        Изменить порядок
                      </button>
                    )}
                  </div>
                </div>

                {order.editing && (
                  <div className="order-mode-bar">
                    <span className="order-mode-hint">
                      Перетаскивайте уроки за ручку ⠿ — порядок применится после сохранения.
                    </span>
                    <div className="action-group">
                      <button
                        type="button"
                        className="primary-button"
                        onClick={order.saveOrder}
                        disabled={saving || order.savingOrder || !order.changed}
                      >
                        Сохранить
                      </button>
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={order.resetDraft}
                        disabled={saving || order.savingOrder || !order.changed}
                      >
                        Сбросить
                      </button>
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={order.cancelEditing}
                        disabled={saving || order.savingOrder}
                      >
                        Отмена
                      </button>
                    </div>
                  </div>
                )}

                {selected.lessons.length === 0 ? (
                  <p className="empty-note">Добавьте первый урок курса в форме ниже.</p>
                ) : visibleLessons.length === 0 ? (
                  <p className="empty-note">Все уроки удалены из шаблона — включите показ удалённых.</p>
                ) : (
                  <ul
                    className={order.editing ? 'curriculum-list curriculum-list-editing' : 'curriculum-list'}
                    onDragOver={order.handleDragOver}
                    onDrop={order.handleDrop}
                    onDragEnd={order.handleDragEnd}
                  >
                    {visibleLessons.map((lesson, index) => (
                      <Fragment key={lesson.id}>
                        {order.dropGap === index && (
                          <li className="curriculum-slot" aria-hidden="true" />
                        )}
                        <li
                          data-lesson-row={lesson.id}
                          className={[
                            'curriculum-row',
                            lesson.archived ? 'curriculum-row-archived' : '',
                            order.draggingId === lesson.id ? 'curriculum-row-dragging' : '',
                          ]
                            .filter(Boolean)
                            .join(' ')}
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
                            <LessonMaterials
                              materials={lesson.materials || []}
                              editing
                              disabled={saving}
                              onAttach={(materialId) =>
                                handleAttachLessonMaterial(lesson.id, materialId)
                              }
                              onDetach={(materialId) =>
                                handleDetachLessonMaterial(lesson.id, materialId)
                              }
                            />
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
                              {order.editing && (
                                <span
                                  className="drag-handle"
                                  draggable
                                  title="Перетащите, чтобы изменить порядок"
                                  onDragStart={(event) => order.handleDragStart(event, lesson.id)}
                                >
                                  ⠿
                                </span>
                              )}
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
                              <LessonMaterials
                                materials={lesson.materials || []}
                                disabled={saving || order.editing}
                                onAttach={(materialId) => handleAttachLessonMaterial(lesson.id, materialId)}
                                onDetach={(materialId) => handleDetachLessonMaterial(lesson.id, materialId)}
                              />
                            </div>

                            <div className="action-group">
                              <button
                                type="button"
                                className="icon-button"
                                onClick={() => startEditLesson(lesson)}
                                disabled={saving || order.editing}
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
                                  disabled={saving || order.editing}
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
                                  disabled={saving || order.editing}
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
                      </Fragment>
                    ))}
                    {order.dropGap === visibleLessons.length && (
                      <li className="curriculum-slot" aria-hidden="true" />
                    )}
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
                      disabled={saving || order.editing}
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
                      disabled={saving || order.editing}
                    />
                  </label>
                  <div className="modal-actions">
                    <button type="submit" className="primary-button" disabled={saving || order.editing}>
                      + Добавить урок
                    </button>
                  </div>
                </form>
              </section>
            </div>
          )}
        </section>
      </main>
      <div ref={order.ghostRef} className="drag-ghost" aria-hidden="true" />
    </div>
  )
}
