import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import {
  addPlanItem,
  assignPlanItemToLesson,
  createStudent,
  createStudyPlan,
  deletePlanItem,
  deleteStudent,
  deleteStudyPlan,
  fetchStudentCurriculum,
  fetchStudents,
  fetchTemplates,
  pairPlanItemsOnLesson,
  reorderPlanItems,
  updatePlanItem,
  updateStudent,
  updateStudyPlan,
} from '../api/client'
import AppHeader from '../components/AppHeader'
import { formatShortDateTime, TOPIC_PRIORITY_META } from '../utils/dateTime'

const PRIORITY_OPTIONS = [
  { value: 'HIGH', label: 'Высокий' },
  { value: 'STANDARD', label: 'Базовый' },
  { value: 'OPTIONAL', label: 'Факультативный' },
]

export default function StudentsPage() {
  const { studentId: routeStudentId } = useParams()
  const navigate = useNavigate()

  const [students, setStudents] = useState([])
  const [templates, setTemplates] = useState([])
  const [selectedStudentId, setSelectedStudentId] = useState(
    routeStudentId ? Number(routeStudentId) : null,
  )

  const [curriculum, setCurriculum] = useState({ plans: [], upcomingLessons: [] })
  const [curriculumStudentId, setCurriculumStudentId] = useState(null)
  const [activePlanId, setActivePlanId] = useState(null)

  const curriculumRequestId = useRef(0)
  const selectedStudentIdRef = useRef(selectedStudentId)
  selectedStudentIdRef.current = selectedStudentId

  const [loadingList, setLoadingList] = useState(true)
  const [loadingPlan, setLoadingPlan] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  // Форма добавления ученика
  const [creatingStudent, setCreatingStudent] = useState(false)
  const [newFirstName, setNewFirstName] = useState('')
  const [newLastName, setNewLastName] = useState('')
  const [newBoardUrl, setNewBoardUrl] = useState('')
  const [newNotes, setNewNotes] = useState('')

  // Редактирование ученика
  const [editingStudent, setEditingStudent] = useState(false)
  const [editFirstName, setEditFirstName] = useState('')
  const [editLastName, setEditLastName] = useState('')
  const [editBoardUrl, setEditBoardUrl] = useState('')
  const [editNotes, setEditNotes] = useState('')

  // Создание учебного плана
  const [creatingPlan, setCreatingPlan] = useState(false)
  const [newPlanTemplateId, setNewPlanTemplateId] = useState('')
  const [newPlanTitle, setNewPlanTitle] = useState('')

  // Переименование плана
  const [renamingPlan, setRenamingPlan] = useState(false)
  const [editPlanTitle, setEditPlanTitle] = useState('')

  // Добавление и редактирование темы плана
  const [newItemTitle, setNewItemTitle] = useState('')
  const [newItemPriority, setNewItemPriority] = useState('STANDARD')
  const [newItemDescription, setNewItemDescription] = useState('')

  const [editingItemId, setEditingItemId] = useState(null)
  const [editItemTitle, setEditItemTitle] = useState('')
  const [editItemPriority, setEditItemPriority] = useState('STANDARD')
  const [editItemDescription, setEditItemDescription] = useState('')

  // Выбранный урок для назначения у каждой темы (itemId -> lessonId)
  const [lessonSelections, setLessonSelections] = useState({})

  useEffect(() => {
    if (!routeStudentId) {
      return
    }
    const parsed = Number(routeStudentId)
    if (Number.isFinite(parsed) && parsed > 0) {
      setSelectedStudentId(parsed)
    }
  }, [routeStudentId])

  useEffect(() => {
    setLoadingList(true)
    Promise.all([fetchStudents(), fetchTemplates()])
      .then(([studentsRes, templatesRes]) => {
        const list = studentsRes.students || []
        setStudents(list)
        setTemplates(templatesRes.templates || [])
        const current = selectedStudentIdRef.current
        const next = current && list.some((s) => s.id === current) ? current : list[0]?.id ?? null
        if (next !== current) {
          setSelectedStudentId(next)
          navigate(next ? `/students/${next}` : '/students', { replace: true })
        }
      })
      .catch((err) => setError(err.message))
      .finally(() => setLoadingList(false))
  }, [navigate])

  const loadCurriculum = useCallback(async (studentId, preferPlanId = null) => {
    const requestId = ++curriculumRequestId.current
    if (!studentId) {
      setCurriculum({ plans: [], upcomingLessons: [] })
      setCurriculumStudentId(null)
      setActivePlanId(null)
      setLessonSelections({})
      return
    }
    setLoadingPlan(true)
    setError('')
    try {
      const res = await fetchStudentCurriculum(studentId)
      if (requestId !== curriculumRequestId.current) {
        return
      }
      const plans = res.plans || []
      const upcomingLessons = res.upcomingLessons || []
      setCurriculum({ plans, upcomingLessons })
      setCurriculumStudentId(studentId)
      setActivePlanId((prev) => {
        const target = preferPlanId ?? prev
        if (target && plans.some((p) => p.id === target)) return target
        return plans[0]?.id ?? null
      })
      if (upcomingLessons.length > 0) {
        const upcomingIds = new Set(upcomingLessons.map((lesson) => String(lesson.id)))
        const defaultLessonId = String(upcomingLessons[0].id)
        setLessonSelections((prev) => {
          const next = {}
          for (const plan of plans) {
            for (const item of plan.items) {
              const previous = prev[item.id]
              next[item.id] = previous && upcomingIds.has(previous) ? previous : defaultLessonId
            }
          }
          return next
        })
      } else {
        setLessonSelections({})
      }
    } catch (err) {
      if (requestId !== curriculumRequestId.current) {
        return
      }
      setError(err.message)
      setCurriculum({ plans: [], upcomingLessons: [] })
      setCurriculumStudentId(null)
      setActivePlanId(null)
      setLessonSelections({})
    } finally {
      if (requestId === curriculumRequestId.current) {
        setLoadingPlan(false)
      }
    }
  }, [])

  useEffect(() => {
    setEditingStudent(false)
    setCreatingPlan(false)
    setRenamingPlan(false)
    setEditingItemId(null)
    loadCurriculum(selectedStudentId)
  }, [selectedStudentId, loadCurriculum])

  const selectedStudent = students.find((s) => s.id === selectedStudentId) || null
  const currentCurriculum = curriculumStudentId === selectedStudentId ? curriculum : null
  const activePlan = currentCurriculum?.plans.find((p) => p.id === activePlanId) || null

  const replacePlanInState = (updatedPlan) => {
    setCurriculum((prev) => ({
      ...prev,
      plans: prev.plans.map((p) => (p.id === updatedPlan.id ? updatedPlan : p)),
    }))
  }

  const handleSelectStudent = (id) => {
    setSelectedStudentId(id)
    navigate(`/students/${id}`, { replace: true })
  }

  const handleCreateStudent = async (event) => {
    event.preventDefault()
    if (!newFirstName.trim()) return
    setSaving(true)
    setError('')
    try {
      const created = await createStudent({
        firstName: newFirstName.trim(),
        lastName: newLastName.trim() || null,
        boardUrl: newBoardUrl.trim() || null,
        notes: newNotes.trim() || null,
      })
      setStudents((prev) => [...prev, created])
      setNewFirstName('')
      setNewLastName('')
      setNewBoardUrl('')
      setNewNotes('')
      setCreatingStudent(false)
      handleSelectStudent(created.id)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const startEditStudent = () => {
    if (!selectedStudent) return
    setEditFirstName(selectedStudent.firstName)
    setEditLastName(selectedStudent.lastName || '')
    setEditBoardUrl(selectedStudent.boardUrl || '')
    setEditNotes(selectedStudent.notes || '')
    setEditingStudent(true)
  }

  const handleUpdateStudent = async (event) => {
    event.preventDefault()
    if (!selectedStudent || !editFirstName.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateStudent(selectedStudent.id, {
        firstName: editFirstName.trim(),
        lastName: editLastName.trim() || null,
        boardUrl: editBoardUrl.trim() || null,
        notes: editNotes.trim() || null,
      })
      setStudents((prev) => prev.map((s) => (s.id === updated.id ? updated : s)))
      setEditingStudent(false)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteStudent = async () => {
    if (!selectedStudent) return
    const deletedId = selectedStudent.id
    setSaving(true)
    setError('')
    try {
      await deleteStudent(deletedId)
      const remaining = students.filter((s) => s.id !== deletedId)
      setStudents(remaining)
      if (selectedStudentIdRef.current !== deletedId) {
        return
      }
      const nextId = remaining[0]?.id ?? null
      setSelectedStudentId(nextId)
      navigate(nextId ? `/students/${nextId}` : '/students', { replace: true })
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleCreatePlan = async (event) => {
    event.preventDefault()
    if (!selectedStudent) return
    const studentId = selectedStudent.id
    setSaving(true)
    setError('')
    try {
      const created = await createStudyPlan(studentId, {
        templateId: newPlanTemplateId ? Number(newPlanTemplateId) : null,
        title: newPlanTitle.trim() || null,
      })
      if (selectedStudentIdRef.current !== studentId) {
        return
      }
      setCreatingPlan(false)
      setNewPlanTemplateId('')
      setNewPlanTitle('')
      await loadCurriculum(studentId, created.id)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleRenamePlan = async (event) => {
    event.preventDefault()
    if (!activePlan || !editPlanTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await updateStudyPlan(activePlan.id, editPlanTitle.trim())
      replacePlanInState(updated)
      setRenamingPlan(false)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDeletePlan = async () => {
    if (!activePlan || !selectedStudent) return
    const studentId = selectedStudent.id
    setSaving(true)
    setError('')
    try {
      await deleteStudyPlan(activePlan.id)
      if (selectedStudentIdRef.current === studentId) {
        await loadCurriculum(studentId)
      }
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleAddItem = async (event) => {
    event.preventDefault()
    if (!activePlan || !newItemTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await addPlanItem(activePlan.id, {
        title: newItemTitle.trim(),
        description: newItemDescription.trim() || null,
        priority: newItemPriority,
        completed: false,
      })
      replacePlanInState(updated)
      setNewItemTitle('')
      setNewItemDescription('')
      setNewItemPriority('STANDARD')
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleToggleCompleted = async (item) => {
    if (!activePlan) return
    setSaving(true)
    setError('')
    try {
      const updated = await updatePlanItem(activePlan.id, item.id, {
        title: item.title,
        description: item.description,
        priority: item.priority,
        completed: !item.completed,
      })
      replacePlanInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const startEditItem = (item) => {
    setEditingItemId(item.id)
    setEditItemTitle(item.title)
    setEditItemPriority(item.priority || 'STANDARD')
    setEditItemDescription(item.description || '')
  }

  const handleSaveItem = async (event, item) => {
    event.preventDefault()
    if (!activePlan || !editItemTitle.trim()) return
    setSaving(true)
    setError('')
    try {
      const updated = await updatePlanItem(activePlan.id, item.id, {
        title: editItemTitle.trim(),
        description: editItemDescription.trim() || null,
        priority: editItemPriority,
        completed: item.completed,
      })
      replacePlanInState(updated)
      setEditingItemId(null)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDeleteItem = async (itemId) => {
    if (!activePlan) return
    setSaving(true)
    setError('')
    try {
      const updated = await deletePlanItem(activePlan.id, itemId)
      replacePlanInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const moveItem = async (index, delta) => {
    if (!activePlan) return
    const target = index + delta
    const list = [...activePlan.items]
    if (target < 0 || target >= list.length) return
    const [moved] = list.splice(index, 1)
    list.splice(target, 0, moved)

    setSaving(true)
    setError('')
    try {
      const updated = await reorderPlanItems(activePlan.id, list.map((i) => i.id))
      replacePlanInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleAssignLesson = async (itemId, lessonId) => {
    if (!activePlan) return
    setSaving(true)
    setError('')
    try {
      const updated = await assignPlanItemToLesson(activePlan.id, itemId, lessonId)
      replacePlanInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handlePairAdjacent = async (itemId) => {
    if (!activePlan) return
    const lessonId = lessonSelections[itemId] || currentCurriculum?.upcomingLessons[0]?.id
    if (!lessonId) {
      setError('Сначала создайте в календаре предстоящий урок для этого ученика')
      return
    }
    setSaving(true)
    setError('')
    try {
      const updated = await pairPlanItemsOnLesson(activePlan.id, itemId, Number(lessonId))
      replacePlanInState(updated)
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const completedCount = activePlan ? activePlan.items.filter((i) => i.completed).length : 0

  return (
    <div className="app">
      <AppHeader subtitle="Профили учеников и индивидуальные учебные планы" />

      <main className="layout layout-wide">
        <aside className="panel">
          <section className="card">
            <div className="section-head">
              <h2>Ученики</h2>
              <button
                type="button"
                className="text-button"
                onClick={() => setCreatingStudent((prev) => !prev)}
              >
                {creatingStudent ? 'Скрыть' : '+ Добавить'}
              </button>
            </div>

            {creatingStudent && (
              <form className="inline-form" onSubmit={handleCreateStudent}>
                <label className="field">
                  <span>Имя</span>
                  <input
                    type="text"
                    placeholder="Например, Дмитрий"
                    value={newFirstName}
                    onChange={(e) => setNewFirstName(e.target.value)}
                    disabled={saving}
                    required
                  />
                </label>
                <label className="field">
                  <span>Фамилия</span>
                  <input
                    type="text"
                    placeholder="Необязательно"
                    value={newLastName}
                    onChange={(e) => setNewLastName(e.target.value)}
                    disabled={saving}
                  />
                </label>
                <label className="field">
                  <span>Ссылка на внешнюю доску</span>
                  <input
                    type="url"
                    placeholder="https://miro.com/..."
                    value={newBoardUrl}
                    onChange={(e) => setNewBoardUrl(e.target.value)}
                    disabled={saving}
                  />
                </label>
                <label className="field">
                  <span>Заметки</span>
                  <textarea
                    rows={2}
                    placeholder="Цель, класс, уровень"
                    value={newNotes}
                    onChange={(e) => setNewNotes(e.target.value)}
                    disabled={saving}
                  />
                </label>
                <button type="submit" className="primary-button" disabled={saving}>
                  Создать ученика
                </button>
              </form>
            )}

            {loadingList ? (
              <p className="empty-note">Загружаю…</p>
            ) : students.length === 0 ? (
              <p className="empty-note">Учеников пока нет.</p>
            ) : (
              <ul className="entity-list">
                {students.map((student) => (
                  <li key={student.id}>
                    <button
                      type="button"
                      className={student.id === selectedStudentId ? 'entity-item entity-active' : 'entity-item'}
                      onClick={() => handleSelectStudent(student.id)}
                    >
                      <span className="entity-title">{student.displayName}</span>
                      {student.boardUrl && <span className="entity-meta">Доска</span>}
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </aside>

        <section className="workspace">
          {error && <p className="alert">{error}</p>}

          {!selectedStudent ? (
            <div className="card">
              <p className="empty-note">Выберите ученика слева или добавьте нового.</p>
            </div>
          ) : (
            <div className="stack-lg">
              <section className="card">
                {!editingStudent ? (
                  <div className="detail-header">
                    <div>
                      <h1 className="page-title">{selectedStudent.displayName}</h1>
                      <p className="card-hint">
                        {selectedStudent.notes || 'Заметок об ученике пока нет.'}
                      </p>
                      {selectedStudent.boardUrl && (
                        <a
                          href={selectedStudent.boardUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="ghost-button link-button"
                        >
                          Открыть внешнюю доску ↗
                        </a>
                      )}
                    </div>
                    <div className="action-group">
                      <button type="button" className="ghost-button" onClick={startEditStudent}>
                        Редактировать
                      </button>
                      <button
                        type="button"
                        className="danger-ghost-button"
                        onClick={handleDeleteStudent}
                        disabled={saving}
                      >
                        Удалить
                      </button>
                    </div>
                  </div>
                ) : (
                  <form className="stack-sm" onSubmit={handleUpdateStudent}>
                    <div className="field-row">
                      <label className="field">
                        <span>Имя</span>
                        <input
                          type="text"
                          value={editFirstName}
                          onChange={(e) => setEditFirstName(e.target.value)}
                          required
                        />
                      </label>
                      <label className="field">
                        <span>Фамилия</span>
                        <input
                          type="text"
                          value={editLastName}
                          onChange={(e) => setEditLastName(e.target.value)}
                        />
                      </label>
                    </div>
                    <label className="field">
                      <span>Ссылка на внешнюю доску</span>
                      <input
                        type="url"
                        placeholder="https://miro.com/..."
                        value={editBoardUrl}
                        onChange={(e) => setEditBoardUrl(e.target.value)}
                      />
                    </label>
                    <label className="field">
                      <span>Заметки</span>
                      <textarea
                        rows={2}
                        value={editNotes}
                        onChange={(e) => setEditNotes(e.target.value)}
                      />
                    </label>
                    <div className="modal-actions">
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => setEditingStudent(false)}
                      >
                        Отмена
                      </button>
                      <button type="submit" className="primary-button" disabled={saving}>
                        Сохранить профиль
                      </button>
                    </div>
                  </form>
                )}
              </section>

              <section className="card">
                <div className="section-head">
                  <h2>Учебные планы ({currentCurriculum?.plans.length ?? 0})</h2>
                  <button
                    type="button"
                    className="primary-button"
                    onClick={() => setCreatingPlan((prev) => !prev)}
                  >
                    {creatingPlan ? 'Отмена' : '+ Новый план'}
                  </button>
                </div>

                {creatingPlan && (
                  <form className="add-box" onSubmit={handleCreatePlan}>
                    <h3>Создать учебный план для {selectedStudent.displayName}</h3>
                    <div className="field-row">
                      <label className="field">
                        <span>На основе мастер-шаблона</span>
                        <select
                          value={newPlanTemplateId}
                          onChange={(e) => setNewPlanTemplateId(e.target.value)}
                          disabled={saving}
                        >
                          <option value="">Пустой план (с нуля)</option>
                          {templates.map((tpl) => (
                            <option key={tpl.id} value={tpl.id}>
                              {tpl.title} ({tpl.topics.length} тем)
                            </option>
                          ))}
                        </select>
                      </label>
                      <label className="field">
                        <span>Название плана (необязательно)</span>
                        <input
                          type="text"
                          placeholder="По умолчанию как у шаблона"
                          value={newPlanTitle}
                          onChange={(e) => setNewPlanTitle(e.target.value)}
                          disabled={saving}
                        />
                      </label>
                    </div>
                    <div className="modal-actions">
                      <button type="submit" className="primary-button" disabled={saving}>
                        Создать учебный план
                      </button>
                    </div>
                  </form>
                )}

                {loadingPlan || !currentCurriculum ? (
                  <p className="empty-note">Загружаю учебные планы…</p>
                ) : currentCurriculum.plans.length === 0 ? (
                  <p className="empty-note">
                    У ученика пока нет индивидуальных планов. Создайте план с нуля или скопируйте мастер-шаблон.
                  </p>
                ) : (
                  <>
                    <div className="plan-tabs">
                      {currentCurriculum.plans.map((plan) => (
                        <button
                          key={plan.id}
                          type="button"
                          className={plan.id === activePlanId ? 'chip chip-active' : 'chip'}
                          onClick={() => {
                            setActivePlanId(plan.id)
                            setRenamingPlan(false)
                            setEditingItemId(null)
                          }}
                        >
                          {plan.title} ({plan.items.filter((i) => i.completed).length}/{plan.items.length})
                        </button>
                      ))}
                    </div>

                    {activePlan && (
                      <div className="stack-md">
                        <div className="plan-summary">
                          {!renamingPlan ? (
                            <>
                              <div>
                                <strong>{activePlan.title}</strong>
                                <span className="plan-progress">
                                  Пройдено {completedCount} из {activePlan.items.length}
                                </span>
                              </div>
                              <div className="action-group">
                                <button
                                  type="button"
                                  className="ghost-button"
                                  onClick={() => {
                                    setEditPlanTitle(activePlan.title)
                                    setRenamingPlan(true)
                                  }}
                                >
                                  Переименовать
                                </button>
                                <button
                                  type="button"
                                  className="danger-ghost-button"
                                  onClick={handleDeletePlan}
                                  disabled={saving}
                                >
                                  Удалить план
                                </button>
                              </div>
                            </>
                          ) : (
                            <form className="inline-rename full-width" onSubmit={handleRenamePlan}>
                              <input
                                type="text"
                                value={editPlanTitle}
                                onChange={(e) => setEditPlanTitle(e.target.value)}
                                required
                              />
                              <button type="submit" className="primary-button" disabled={saving}>
                                Сохранить
                              </button>
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => setRenamingPlan(false)}
                              >
                                Отмена
                              </button>
                            </form>
                          )}
                        </div>

                        {activePlan.items.length === 0 ? (
                          <p className="empty-note">В этом плане пока нет тем.</p>
                        ) : (
                          <ul className="curriculum-list">
                            {activePlan.items.map((item, index) => {
                              const priorityMeta =
                                TOPIC_PRIORITY_META[item.priority] || TOPIC_PRIORITY_META.STANDARD
                              const hasNext = index + 1 < activePlan.items.length
                              const selectedLesson =
                                lessonSelections[item.id] || currentCurriculum.upcomingLessons[0]?.id || ''

                              return (
                                <li key={item.id} className="curriculum-row curriculum-row-col">
                                  {editingItemId === item.id ? (
                                    <form
                                      className="stack-sm full-width"
                                      onSubmit={(e) => handleSaveItem(e, item)}
                                    >
                                      <div className="field-row">
                                        <label className="field">
                                          <span>Название темы</span>
                                          <input
                                            type="text"
                                            value={editItemTitle}
                                            onChange={(e) => setEditItemTitle(e.target.value)}
                                            required
                                          />
                                        </label>
                                        <label className="field">
                                          <span>Приоритет</span>
                                          <select
                                            value={editItemPriority}
                                            onChange={(e) => setEditItemPriority(e.target.value)}
                                          >
                                            {PRIORITY_OPTIONS.map((opt) => (
                                              <option key={opt.value} value={opt.value}>
                                                {opt.label}
                                              </option>
                                            ))}
                                          </select>
                                        </label>
                                      </div>
                                      <label className="field">
                                        <span>Описание</span>
                                        <textarea
                                          rows={2}
                                          value={editItemDescription}
                                          onChange={(e) => setEditItemDescription(e.target.value)}
                                        />
                                      </label>
                                      <div className="modal-actions">
                                        <button
                                          type="button"
                                          className="ghost-button"
                                          onClick={() => setEditingItemId(null)}
                                        >
                                          Отмена
                                        </button>
                                        <button type="submit" className="primary-button" disabled={saving}>
                                          Сохранить
                                        </button>
                                      </div>
                                    </form>
                                  ) : (
                                    <>
                                      <div className="curriculum-main">
                                        <div className="order-controls">
                                          <button
                                            type="button"
                                            className="mini-btn"
                                            disabled={index === 0 || saving}
                                            onClick={() => moveItem(index, -1)}
                                            title="Выше"
                                          >
                                            ↑
                                          </button>
                                          <span className="topic-pos">#{index + 1}</span>
                                          <button
                                            type="button"
                                            className="mini-btn"
                                            disabled={index === activePlan.items.length - 1 || saving}
                                            onClick={() => moveItem(index, 1)}
                                            title="Ниже"
                                          >
                                            ↓
                                          </button>
                                        </div>

                                        <input
                                          type="checkbox"
                                          className="item-check"
                                          checked={item.completed}
                                          onChange={() => handleToggleCompleted(item)}
                                          disabled={saving}
                                          aria-label={`Отметить тему ${item.title} завершённой`}
                                        />

                                        <div className="curriculum-body">
                                          <div className="curriculum-title-row">
                                            <strong className={item.completed ? 'topic-done' : ''}>
                                              {item.title}
                                            </strong>
                                            <span className={`priority-pill ${priorityMeta.badgeClass}`}>
                                              {priorityMeta.label}
                                            </span>
                                          </div>
                                          {item.description && (
                                            <p className="curriculum-desc">{item.description}</p>
                                          )}
                                        </div>

                                        <div className="action-group">
                                          <button
                                            type="button"
                                            className="ghost-button"
                                            onClick={() => startEditItem(item)}
                                            disabled={saving}
                                          >
                                            Изменить
                                          </button>
                                          <button
                                            type="button"
                                            className="danger-ghost-button"
                                            onClick={() => handleDeleteItem(item.id)}
                                            disabled={saving}
                                          >
                                            Удалить
                                          </button>
                                        </div>
                                      </div>

                                      <div className="curriculum-assign">
                                        {item.assignedLesson ? (
                                          <div className="assigned-bar">
                                            <span className="assigned-badge">
                                              Урок: {formatShortDateTime(item.assignedLesson.startAt, item.assignedLesson.endAt)}
                                              {item.lessonPosition === 1 ? ' · слот 2 (спаренный)' : ''}
                                            </span>
                                            <button
                                              type="button"
                                              className="text-button"
                                              onClick={() => handleAssignLesson(item.id, null)}
                                              disabled={saving}
                                            >
                                              Снять с урока
                                            </button>
                                          </div>
                                        ) : currentCurriculum.upcomingLessons.length === 0 ? (
                                          <span className="empty-note">
                                            Нет предстоящих уроков для назначения — создайте урок в календаре.
                                          </span>
                                        ) : (
                                          <div className="assign-controls">
                                            <select
                                              value={selectedLesson}
                                              onChange={(e) =>
                                                setLessonSelections((prev) => ({
                                                  ...prev,
                                                  [item.id]: e.target.value,
                                                }))
                                              }
                                              disabled={saving}
                                            >
                                              {currentCurriculum.upcomingLessons.map((les) => (
                                                <option key={les.id} value={les.id}>
                                                  {formatShortDateTime(les.startAt, les.endAt)}
                                                </option>
                                              ))}
                                            </select>
                                            <button
                                              type="button"
                                              className="ghost-button"
                                              onClick={() => handleAssignLesson(item.id, Number(selectedLesson))}
                                              disabled={saving || !selectedLesson}
                                            >
                                              Назначить на урок
                                            </button>
                                            {hasNext && (
                                              <button
                                                type="button"
                                                className="ghost-button"
                                                onClick={() => handlePairAdjacent(item.id)}
                                                disabled={saving || !selectedLesson}
                                                title="Назначить эту и следующую темы на выбранный урок"
                                              >
                                                Спарить со следующей
                                              </button>
                                            )}
                                          </div>
                                        )}
                                      </div>
                                    </>
                                  )}
                                </li>
                              )
                            })}
                          </ul>
                        )}

                        <form className="add-box" onSubmit={handleAddItem}>
                          <h3>Добавить авторскую тему в план</h3>
                          <div className="field-row">
                            <label className="field">
                              <span>Название темы</span>
                              <input
                                type="text"
                                placeholder="Например, Индивидуальный разбор ошибок"
                                value={newItemTitle}
                                onChange={(e) => setNewItemTitle(e.target.value)}
                                disabled={saving}
                                required
                              />
                            </label>
                            <label className="field">
                              <span>Приоритет</span>
                              <select
                                value={newItemPriority}
                                onChange={(e) => setNewItemPriority(e.target.value)}
                                disabled={saving}
                              >
                                {PRIORITY_OPTIONS.map((opt) => (
                                  <option key={opt.value} value={opt.value}>
                                    {opt.label}
                                  </option>
                                ))}
                              </select>
                            </label>
                          </div>
                          <label className="field">
                            <span>Описание (необязательно)</span>
                            <textarea
                              rows={2}
                              value={newItemDescription}
                              onChange={(e) => setNewItemDescription(e.target.value)}
                              disabled={saving}
                            />
                          </label>
                          <div className="modal-actions">
                            <button type="submit" className="primary-button" disabled={saving}>
                              + Добавить тему в план
                            </button>
                          </div>
                        </form>
                      </div>
                    )}
                  </>
                )}
              </section>
            </div>
          )}
        </section>
      </main>
    </div>
  )
}
