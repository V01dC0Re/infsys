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
  const [newLessonDuration, setNewLessonDuration] = useState('60')
  const [newLessonDescription, setNewLessonDescription] = useState('')

  const [editingLessonId, setEditingLessonId] = useState(null)
  const [editLessonTitle, setEditLessonTitle] = useState('')
  const [editLessonDuration, setEditLessonDuration] = useState('')
  const [editLessonDescription, setEditLessonDescription] = useState('')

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
      const duration = newLessonDuration ? Number(newLessonDuration) : null
      const updated = await addTemplateLesson(selected.id, {
        title: newLessonTitle.trim(),
        description: newLessonDescription.trim() || null,
        durationMinutes: duration && duration > 0 ? duration : null,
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
    setEditLessonDuration(lesson.durationMinutes ? String(lesson.durationMinutes) : '')
    setEditLessonDescription(lesson.description || '')
  }

  const handleSaveLesson = async (event) => {
    event.preventDefault()
    if (!selected || !editingLessonId || !editLessonTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const duration = editLessonDuration ? Number(editLessonDuration) : null
      const updated = await updateTemplateLesson(selected.id, editingLessonId, {
        title: editLessonTitle.trim(),
        description: editLessonDescription.trim() || null,
        durationMinutes: duration && duration > 0 ? duration : null,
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

  const moveLesson = async (index, delta) => {
    if (!selected) return
    const target = index + delta
    const list = [...selected.lessons]
    if (target < 0 || target >= list.length) return
    const [moved] = list.splice(index, 1)
    list.splice(target, 0, moved)

    setSaving(true)
    setError('')
    try {
      const updated = await reorderTemplateLessons(selected.id, list.map((t) => t.id))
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
                      <button type="button" className="ghost-button" onClick={startEditTemplate}>
                        Редактировать
                      </button>
                      <button
                        type="button"
                        className="danger-ghost-button"
                        onClick={handleDeleteTemplate}
                        disabled={saving}
                      >
                        Удалить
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
                  <h2>Уроки шаблона ({selected.lessons.length})</h2>
                </div>

                {selected.lessons.length === 0 ? (
                  <p className="empty-note">Добавьте первый урок курса в форме ниже.</p>
                ) : (
                  <ul className="curriculum-list">
                    {selected.lessons.map((lesson, index) => (
                      <li key={lesson.id} className={lesson.archived ? 'curriculum-row curriculum-row-archived' : 'curriculum-row'}>
                        {editingLessonId === lesson.id ? (
                          <form className="stack-sm full-width" onSubmit={handleSaveLesson}>
                            <div className="field-row">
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
                                <span>Длит., мин</span>
                                <input
                                  type="number"
                                  min="5"
                                  step="5"
                                  value={editLessonDuration}
                                  onChange={(e) => setEditLessonDuration(e.target.value)}
                                />
                              </label>
                            </div>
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
                              <button
                                type="button"
                                className="mini-btn"
                                disabled={index === 0 || saving}
                                onClick={() => moveLesson(index, -1)}
                                title="Поднять выше"
                              >
                                ↑
                              </button>
                              <span className="topic-pos">#{index + 1}</span>
                              <button
                                type="button"
                                className="mini-btn"
                                disabled={index === selected.lessons.length - 1 || saving}
                                onClick={() => moveLesson(index, 1)}
                                title="Опустить ниже"
                              >
                                ↓
                              </button>
                            </div>

                            <div className="curriculum-body">
                              <div className="curriculum-title-row">
                                <strong>{lesson.title}</strong>
                                {lesson.archived && (
                                  <span className="meta-chip meta-chip-muted">удалён из шаблона</span>
                                )}
                                {lesson.durationMinutes && (
                                  <span className="meta-chip">{lesson.durationMinutes} мин</span>
                                )}
                              </div>
                              {lesson.description && <p className="curriculum-desc">{lesson.description}</p>}
                            </div>

                            <div className="action-group">
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => startEditLesson(lesson)}
                                disabled={saving}
                              >
                                Изменить
                              </button>
                              <button
                                type="button"
                                className={lesson.archived ? 'ghost-button' : 'danger-ghost-button'}
                                onClick={() =>
                                  lesson.archived
                                    ? handleRestoreLesson(lesson.id)
                                    : handleArchiveLesson(lesson.id)
                                }
                                disabled={saving}
                              >
                                {lesson.archived ? 'Вернуть' : 'Удалить'}
                              </button>
                            </div>
                          </>
                        )}
                      </li>
                    ))}
                  </ul>
                )}

                <form className="add-box" onSubmit={handleAddLesson}>
                  <h3>Добавить урок в шаблон</h3>
                  <div className="field-row">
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
                      <span>Длительность, мин</span>
                      <input
                        type="number"
                        min="5"
                        step="5"
                        value={newLessonDuration}
                        onChange={(e) => setNewLessonDuration(e.target.value)}
                        disabled={saving}
                      />
                    </label>
                  </div>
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
