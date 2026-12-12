import { useCallback, useEffect, useRef, useState } from 'react'
import {
  addTemplateTopic,
  createTemplate,
  deleteTemplate,
  deleteTemplateTopic,
  fetchTemplates,
  reorderTemplateTopics,
  updateTemplate,
  updateTemplateTopic,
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

  const [newTopicTitle, setNewTopicTitle] = useState('')
  const [newTopicDuration, setNewTopicDuration] = useState('60')
  const [newTopicDescription, setNewTopicDescription] = useState('')

  const [editingTopicId, setEditingTopicId] = useState(null)
  const [editTopicTitle, setEditTopicTitle] = useState('')
  const [editTopicDuration, setEditTopicDuration] = useState('')
  const [editTopicDescription, setEditTopicDescription] = useState('')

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

  const handleAddTopic = async (event) => {
    event.preventDefault()
    if (!selected || !newTopicTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const duration = newTopicDuration ? Number(newTopicDuration) : null
      const updated = await addTemplateTopic(selected.id, {
        title: newTopicTitle.trim(),
        description: newTopicDescription.trim() || null,
        durationMinutes: duration && duration > 0 ? duration : null,
      })
      replaceTemplateInState(updated)
      setNewTopicTitle('')
      setNewTopicDescription('')
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const startEditTopic = (topic) => {
    setEditingTopicId(topic.id)
    setEditTopicTitle(topic.title)
    setEditTopicDuration(topic.durationMinutes ? String(topic.durationMinutes) : '')
    setEditTopicDescription(topic.description || '')
  }

  const handleSaveTopic = async (event) => {
    event.preventDefault()
    if (!selected || !editingTopicId || !editTopicTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const duration = editTopicDuration ? Number(editTopicDuration) : null
      const updated = await updateTemplateTopic(selected.id, editingTopicId, {
        title: editTopicTitle.trim(),
        description: editTopicDescription.trim() || null,
        durationMinutes: duration && duration > 0 ? duration : null,
      })
      replaceTemplateInState(updated)
      setEditingTopicId(null)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteTopic = async (topicId) => {
    if (!selected) return
    setSaving(true)
    setError('')
    try {
      const updated = await deleteTemplateTopic(selected.id, topicId)
      replaceTemplateInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const moveTopic = async (index, delta) => {
    if (!selected) return
    const target = index + delta
    const list = [...selected.topics]
    if (target < 0 || target >= list.length) return
    const [moved] = list.splice(index, 1)
    list.splice(target, 0, moved)

    setSaving(true)
    setError('')
    try {
      const updated = await reorderTemplateTopics(selected.id, list.map((t) => t.id))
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
                        setEditingTopicId(null)
                      }}
                    >
                      <span className="entity-title">{tpl.title}</span>
                      <span className="entity-meta">{tpl.topics.length} тем</span>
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
                        {selected.description || 'Описание не заполнено. Темы копируются в план ученика независимо.'}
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
                  <h2>Темы шаблона ({selected.topics.length})</h2>
                </div>

                {selected.topics.length === 0 ? (
                  <p className="empty-note">Добавьте первую тему курса в форме ниже.</p>
                ) : (
                  <ul className="curriculum-list">
                    {selected.topics.map((topic, index) => (
                      <li key={topic.id} className="curriculum-row">
                        {editingTopicId === topic.id ? (
                          <form className="stack-sm full-width" onSubmit={handleSaveTopic}>
                            <div className="field-row">
                              <label className="field">
                                <span>Название темы</span>
                                <input
                                  type="text"
                                  value={editTopicTitle}
                                  onChange={(e) => setEditTopicTitle(e.target.value)}
                                  required
                                />
                              </label>
                              <label className="field">
                                <span>Длит., мин</span>
                                <input
                                  type="number"
                                  min="5"
                                  step="5"
                                  value={editTopicDuration}
                                  onChange={(e) => setEditTopicDuration(e.target.value)}
                                />
                              </label>
                            </div>
                            <label className="field">
                              <span>Описание</span>
                              <textarea
                                rows={2}
                                value={editTopicDescription}
                                onChange={(e) => setEditTopicDescription(e.target.value)}
                              />
                            </label>
                            <div className="modal-actions">
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => setEditingTopicId(null)}
                              >
                                Отмена
                              </button>
                              <button type="submit" className="primary-button" disabled={saving}>
                                Сохранить тему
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
                                onClick={() => moveTopic(index, -1)}
                                title="Поднять выше"
                              >
                                ↑
                              </button>
                              <span className="topic-pos">#{index + 1}</span>
                              <button
                                type="button"
                                className="mini-btn"
                                disabled={index === selected.topics.length - 1 || saving}
                                onClick={() => moveTopic(index, 1)}
                                title="Опустить ниже"
                              >
                                ↓
                              </button>
                            </div>

                            <div className="curriculum-body">
                              <div className="curriculum-title-row">
                                <strong>{topic.title}</strong>
                                {topic.durationMinutes && (
                                  <span className="meta-chip">{topic.durationMinutes} мин</span>
                                )}
                              </div>
                              {topic.description && <p className="curriculum-desc">{topic.description}</p>}
                            </div>

                            <div className="action-group">
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => startEditTopic(topic)}
                                disabled={saving}
                              >
                                Изменить
                              </button>
                              <button
                                type="button"
                                className="danger-ghost-button"
                                onClick={() => handleDeleteTopic(topic.id)}
                                disabled={saving}
                              >
                                Удалить
                              </button>
                            </div>
                          </>
                        )}
                      </li>
                    ))}
                  </ul>
                )}

                <form className="add-box" onSubmit={handleAddTopic}>
                  <h3>Добавить тему в шаблон</h3>
                  <div className="field-row">
                    <label className="field">
                      <span>Название темы</span>
                      <input
                        type="text"
                        placeholder="Например, Тригонометрические уравнения"
                        value={newTopicTitle}
                        onChange={(e) => setNewTopicTitle(e.target.value)}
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
                        value={newTopicDuration}
                        onChange={(e) => setNewTopicDuration(e.target.value)}
                        disabled={saving}
                      />
                    </label>
                  </div>
                  <label className="field">
                    <span>Описание (необязательно)</span>
                    <textarea
                      rows={2}
                      placeholder="Ключевые подтемы, задачи, методические заметки"
                      value={newTopicDescription}
                      onChange={(e) => setNewTopicDescription(e.target.value)}
                      disabled={saving}
                    />
                  </label>
                  <div className="modal-actions">
                    <button type="submit" className="primary-button" disabled={saving}>
                      + Добавить тему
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
