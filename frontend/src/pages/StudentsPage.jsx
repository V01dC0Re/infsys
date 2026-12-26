import { Fragment, useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import {
  addOwnCourseLesson,
  addTemplateLessonsToCourse,
  assignCourseLessonToClass,
  completeCourseLesson,
  createStudent,
  createStudentCourse,
  deleteCourseLesson,
  deleteStudent,
  deleteStudentCourse,
  detachCourseLesson,
  distributeCourse,
  fetchStudentCurriculum,
  fetchStudents,
  fetchTemplates,
  generateStudentShareLink,
  attachCourseLessonMaterial,
  attachCourseMaterial,
  detachCourseLessonMaterial,
  detachCourseMaterial,
  pairCourseLessonsOnClass,
  reorderCourseLessons,
  resetCourseLesson,
  resetStudentCourse,
  revokeStudentShareLink,
  syncCourseOrder,
  updateCourseLesson,
  updateStudent,
  updateStudentCourse,
} from '../api/client'
import AppHeader from '../components/AppHeader'
import LessonMaterials from '../components/LessonMaterials'
import Icon from '../components/Icon'
import { formatShortDateTime } from '../utils/dateTime'
import { useLessonReorder } from '../hooks/useLessonReorder'

const EMPTY_LESSONS = []

export default function StudentsPage() {
  const { studentId: routeStudentId } = useParams()
  const navigate = useNavigate()

  const [students, setStudents] = useState([])
  const [templates, setTemplates] = useState([])
  const [selectedStudentId, setSelectedStudentId] = useState(
    routeStudentId ? Number(routeStudentId) : null,
  )

  const [curriculum, setCurriculum] = useState({ courses: [], upcomingLessons: [] })
  const [curriculumStudentId, setCurriculumStudentId] = useState(null)
  const [activeCourseId, setActiveCourseId] = useState(null)

  const curriculumRequestId = useRef(0)
  const selectedStudentIdRef = useRef(selectedStudentId)
  selectedStudentIdRef.current = selectedStudentId

  const [loadingList, setLoadingList] = useState(true)
  const [loadingCourse, setLoadingCourse] = useState(false)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')

  // Форма добавления ученика
  const [creatingStudent, setCreatingStudent] = useState(false)
  const [newFirstName, setNewFirstName] = useState('')
  const [newLastName, setNewLastName] = useState('')
  const [newNotes, setNewNotes] = useState('')

  // Редактирование ученика
  const [editingStudent, setEditingStudent] = useState(false)
  const [editFirstName, setEditFirstName] = useState('')
  const [editLastName, setEditLastName] = useState('')
  const [editNotes, setEditNotes] = useState('')
  const [copiedLink, setCopiedLink] = useState(false)

  // Создание курса
  const [creatingCourse, setCreatingCourse] = useState(false)
  const [newCourseTemplateId, setNewCourseTemplateId] = useState('')
  const [newCourseTitle, setNewCourseTitle] = useState('')

  // Переименование курса (переопределение контента курса)
  const [renamingCourse, setRenamingCourse] = useState(false)
  const [editCourseTitle, setEditCourseTitle] = useState('')

  // Добавление и правка урока курса
  const [newLessonTitle, setNewLessonTitle] = useState('')
  const [newLessonDescription, setNewLessonDescription] = useState('')

  const [editingLessonId, setEditingLessonId] = useState(null)
  const [editLessonTitle, setEditLessonTitle] = useState('')
  const [editLessonDescription, setEditLessonDescription] = useState('')
  const [editLessonOriginal, setEditLessonOriginal] = useState(null)

  // Уроки «удалён из шаблона» скрыты по умолчанию: API отдаёт их всегда.
  const [showRemoved, setShowRemoved] = useState(false)

  // Выбранное занятие для привязки у каждого урока (lessonId -> classId)
  const [classSelections, setClassSelections] = useState({})

  // Куда вставить новые уроки шаблона: пусто — в конец курса (§4.9)
  const [insertBeforeId, setInsertBeforeId] = useState('')
  const [openMaterialsLessonId, setOpenMaterialsLessonId] = useState(null)

  useEffect(() => {
    if (!routeStudentId) {
      return
    }
    const parsed = Number(routeStudentId)
    if (Number.isFinite(parsed) && parsed > 0) {
      setSelectedStudentId(parsed)
    }
  }, [routeStudentId])

  const loadStudentsAndTemplates = useCallback(async () => {
    setLoadingList(true)
    try {
      const [studentsRes, templatesRes] = await Promise.all([fetchStudents(), fetchTemplates()])
      const list = studentsRes.students || []
      setStudents(list)
      setTemplates(templatesRes.templates || [])
      const current = selectedStudentIdRef.current
      const next = current && list.some((s) => s.id === current) ? current : list[0]?.id ?? null
      if (next !== current) {
        setSelectedStudentId(next)
        navigate(next ? `/students/${next}` : '/students', { replace: true })
      }
    } catch (err) {
      setError(err.message)
    } finally {
      setLoadingList(false)
    }
  }, [navigate])

  useEffect(() => {
    loadStudentsAndTemplates()
  }, [loadStudentsAndTemplates])

  const loadCurriculum = useCallback(async (studentId, preferCourseId = null) => {
    const requestId = ++curriculumRequestId.current
    if (!studentId) {
      setCurriculum({ courses: [], upcomingLessons: [] })
      setCurriculumStudentId(null)
      setActiveCourseId(null)
      setClassSelections({})
      return
    }
    setLoadingCourse(true)
    setError('')
    try {
      const res = await fetchStudentCurriculum(studentId)
      if (requestId !== curriculumRequestId.current) {
        return
      }
      const courses = res.courses || []
      const upcomingLessons = res.upcomingLessons || []
      setCurriculum({ courses, upcomingLessons })
      setCurriculumStudentId(studentId)
      setActiveCourseId((prev) => {
        const target = preferCourseId ?? prev
        if (target && courses.some((c) => c.id === target)) return target
        return courses[0]?.id ?? null
      })
      if (upcomingLessons.length > 0) {
        const upcomingIds = new Set(upcomingLessons.map((lesson) => String(lesson.id)))
        const defaultClassId = String(upcomingLessons[0].id)
        setClassSelections((prev) => {
          const next = {}
          for (const course of courses) {
            for (const lesson of course.lessons) {
              const previous = prev[lesson.id]
              next[lesson.id] = previous && upcomingIds.has(previous) ? previous : defaultClassId
            }
          }
          return next
        })
      } else {
        setClassSelections({})
      }
    } catch (err) {
      if (requestId !== curriculumRequestId.current) {
        return
      }
      setError(err.message)
      setCurriculum({ courses: [], upcomingLessons: [] })
      setCurriculumStudentId(null)
      setActiveCourseId(null)
      setClassSelections({})
    } finally {
      if (requestId === curriculumRequestId.current) {
        setLoadingCourse(false)
      }
    }
  }, [])

  useEffect(() => {
    setEditingStudent(false)
    setCreatingCourse(false)
    setRenamingCourse(false)
    setEditingLessonId(null)
    setShowRemoved(false)
    loadCurriculum(selectedStudentId)
  }, [selectedStudentId, loadCurriculum])

  useEffect(() => {
    const onDataChanged = () => {
      loadStudentsAndTemplates()
      if (selectedStudentIdRef.current) {
        loadCurriculum(selectedStudentIdRef.current)
      }
    }
    window.addEventListener('infsys:data-changed', onDataChanged)
    return () => window.removeEventListener('infsys:data-changed', onDataChanged)
  }, [loadStudentsAndTemplates, loadCurriculum])

  const selectedStudent = students.find((s) => s.id === selectedStudentId) || null
  const currentCurriculum = curriculumStudentId === selectedStudentId ? curriculum : null
  const activeCourse = currentCurriculum?.courses.find((c) => c.id === activeCourseId) || null
  const courseLessons = activeCourse ? activeCourse.lessons : EMPTY_LESSONS
  const removedCount = courseLessons.filter((lesson) => lesson.removedFromTemplate).length
  // Скрытые уроки остаются на своих позициях, а пройденные — фиксированные
  // разделители: в reorder уходит полный список id всех уроков курса.
  const hiddenLessonIds = courseLessons
    .filter((lesson) => lesson.removedFromTemplate && !showRemoved)
    .map((lesson) => lesson.id)
  const completedLessonIds = courseLessons
    .filter((lesson) => lesson.completed)
    .map((lesson) => lesson.id)

  const replaceCourseInState = useCallback((updatedCourse) => {
    setCurriculum((prev) => ({
      ...prev,
      courses: prev.courses.map((c) => (c.id === updatedCourse.id ? updatedCourse : c)),
    }))
  }, [])

  // Режим изменения порядка: локальный черновик, сохранение только по кнопке.
  const order = useLessonReorder({
    lessons: courseLessons,
    hiddenIds: hiddenLessonIds,
    blockedIds: completedLessonIds,
    scopeKey: activeCourse ? activeCourse.id : null,
    onSave: async (lessonIds) => {
      if (!activeCourse) return false
      setSaving(true)
      setError('')
      try {
        const updated = await reorderCourseLessons(activeCourse.id, lessonIds)
        replaceCourseInState(updated)
        return true
      } catch (err) {
        setError(err.message)
        return false
      } finally {
        setSaving(false)
      }
    },
  })
  const visibleCourseLessons = order.visibleLessons

  const run = async (task) => {
    setSaving(true)
    setError('')
    try {
      await task()
    } catch (err) {
      setError(err.message)
    } finally {
      setSaving(false)
    }
  }

  const handleSelectStudent = (id) => {
    setCopiedLink(false)
    setSelectedStudentId(id)
    navigate(`/students/${id}`, { replace: true })
  }

  // ---------- Ученик ----------

  const handleCreateStudent = async (event) => {
    event.preventDefault()
    if (!newFirstName.trim()) return
    await run(async () => {
      const created = await createStudent({
        firstName: newFirstName.trim(),
        lastName: newLastName.trim() || null,
        notes: newNotes.trim() || null,
      })
      setStudents((prev) => [...prev, created])
      setNewFirstName('')
      setNewLastName('')
      setNewNotes('')
      setCreatingStudent(false)
      handleSelectStudent(created.id)
    })
  }

  const startEditStudent = () => {
    if (!selectedStudent) return
    setEditFirstName(selectedStudent.firstName)
    setEditLastName(selectedStudent.lastName || '')
    setEditNotes(selectedStudent.notes || '')
    setEditingStudent(true)
  }

  const handleUpdateStudent = async (event) => {
    event.preventDefault()
    if (!selectedStudent || !editFirstName.trim()) return
    await run(async () => {
      const updated = await updateStudent(selectedStudent.id, {
        firstName: editFirstName.trim(),
        lastName: editLastName.trim() || null,
        notes: editNotes.trim() || null,
      })
      setStudents((prev) => prev.map((s) => (s.id === updated.id ? updated : s)))
      setEditingStudent(false)
    })
  }

  const handleDeleteStudent = async () => {
    if (!selectedStudent) return
    const deletedId = selectedStudent.id
    await run(async () => {
      await deleteStudent(deletedId)
      const remaining = students.filter((s) => s.id !== deletedId)
      setStudents(remaining)
      if (selectedStudentIdRef.current !== deletedId) {
        return
      }
      const nextId = remaining[0]?.id ?? null
      setSelectedStudentId(nextId)
      navigate(nextId ? `/students/${nextId}` : '/students', { replace: true })
    })
  }

  const handleGenerateShareLink = async () => {
    if (!selectedStudent) return
    await run(async () => {
      const updated = await generateStudentShareLink(selectedStudent.id)
      setStudents((prev) => prev.map((s) => (s.id === updated.id ? updated : s)))
      setCopiedLink(false)
    })
  }

  const handleRevokeShareLink = async () => {
    if (!selectedStudent) return
    await run(async () => {
      const updated = await revokeStudentShareLink(selectedStudent.id)
      setStudents((prev) => prev.map((s) => (s.id === updated.id ? updated : s)))
      setCopiedLink(false)
    })
  }

  const handleCopyShareLink = async () => {
    if (!selectedStudent?.shareToken) return
    const url = `${window.location.origin}/s/${selectedStudent.shareToken}`
    try {
      await navigator.clipboard?.writeText(url)
      setCopiedLink(true)
      window.setTimeout(() => setCopiedLink(false), 2000)
    } catch {
      setCopiedLink(false)
    }
  }

  // ---------- Курс ----------

  const handleCreateCourse = async (event) => {
    event.preventDefault()
    if (!selectedStudent) return
    const studentId = selectedStudent.id
    const templateId = newCourseTemplateId ? Number(newCourseTemplateId) : null
    if (!templateId && !newCourseTitle.trim()) {
      setError('Укажите название курса или выберите шаблон')
      return
    }
    await run(async () => {
      const created = await createStudentCourse(studentId, {
        templateId,
        title: newCourseTitle.trim() || null,
      })
      if (selectedStudentIdRef.current !== studentId) {
        return
      }
      setCreatingCourse(false)
      setNewCourseTemplateId('')
      setNewCourseTitle('')
      await loadCurriculum(studentId, created.id)
    })
  }

  const handleRenameCourse = async (event) => {
    event.preventDefault()
    if (!activeCourse || !editCourseTitle.trim()) return
    // Отправляем только название: описание не трогаем, иначе оно заморозится
    // переопределением и перестанет наследоваться из шаблона.
    await run(async () => {
      const updated = await updateStudentCourse(activeCourse.id, {
        title: editCourseTitle.trim(),
      })
      replaceCourseInState(updated)
      setRenamingCourse(false)
    })
  }

  const handleResetCourse = async () => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await resetStudentCourse(activeCourse.id)
      replaceCourseInState(updated)
    })
  }

  const handleDeleteCourse = async () => {
    if (!activeCourse || !selectedStudent) return
    const studentId = selectedStudent.id
    await run(async () => {
      await deleteStudentCourse(activeCourse.id)
      if (selectedStudentIdRef.current === studentId) {
        await loadCurriculum(studentId)
      }
    })
  }

  // ---------- Уроки курса ----------

  const handleAddLesson = async (event) => {
    event.preventDefault()
    if (!activeCourse || !newLessonTitle.trim()) return
    await run(async () => {
      const updated = await addOwnCourseLesson(activeCourse.id, {
        title: newLessonTitle.trim(),
        description: newLessonDescription.trim() || null,
      })
      replaceCourseInState(updated)
      setNewLessonTitle('')
      setNewLessonDescription('')
    })
  }

  const startEditLesson = (lesson) => {
    setEditingLessonId(lesson.id)
    setEditLessonTitle(lesson.title)
    setEditLessonDescription(lesson.description || '')
    // Запоминаем исходные значения: в запрос уходят только изменённые поля,
    // иначе любая правка замораживала бы весь контент урока.
    setEditLessonOriginal({
      title: lesson.title,
      description: lesson.description || '',
    })
  }

  const handleSaveLesson = async (event) => {
    event.preventDefault()
    if (!activeCourse || !editingLessonId || !editLessonTitle.trim()) return
    const original = editLessonOriginal || {}
    const payload = {}

    const title = editLessonTitle.trim()
    if (title !== (original.title ?? '')) {
      payload.title = title
    }
    const description = editLessonDescription.trim()
    if (description !== (original.description ?? '')) {
      // Пустая строка — осознанное «переопределено пустым», а не «наследовать».
      payload.description = description
    }

    if (Object.keys(payload).length === 0) {
      setEditingLessonId(null)
      return
    }
    await run(async () => {
      const updated = await updateCourseLesson(activeCourse.id, editingLessonId, payload)
      replaceCourseInState(updated)
      setEditingLessonId(null)
    })
  }

  const handleResetLesson = async (lessonId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await resetCourseLesson(activeCourse.id, lessonId)
      replaceCourseInState(updated)
    })
  }

  const handleCompleteLesson = async (lesson) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await completeCourseLesson(activeCourse.id, lesson.id)
      replaceCourseInState(updated)
    })
  }

  const handleDeleteLesson = async (lesson) => {
    if (!activeCourse) return
    if (lesson.completed) {
      const confirmed = window.confirm(
        'Урок уже пройден: его удаление стирает историю прохождения. Удалить?',
      )
      if (!confirmed) return
    }
    await run(async () => {
      const updated = await deleteCourseLesson(activeCourse.id, lesson.id, {
        confirmCompleted: lesson.completed,
      })
      replaceCourseInState(updated)
    })
  }

  const handleDetachLesson = async (lessonId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await detachCourseLesson(activeCourse.id, lessonId)
      replaceCourseInState(updated)
    })
  }

  const handleAddTemplateLessons = async (templateLessonIds, beforeLessonId = null) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await addTemplateLessonsToCourse(activeCourse.id, templateLessonIds, beforeLessonId)
      replaceCourseInState(updated)
    })
  }

  const handleAssignClass = async (lessonId, classId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await assignCourseLessonToClass(activeCourse.id, lessonId, classId)
      replaceCourseInState(updated)
    })
  }

  const handlePairAdjacent = async (lessonId) => {
    if (!activeCourse) return
    const classId = classSelections[lessonId] || currentCurriculum?.upcomingLessons[0]?.id
    if (!classId) {
      setError('Сначала создайте в календаре предстоящее занятие для этого ученика')
      return
    }
    await run(async () => {
      const updated = await pairCourseLessonsOnClass(activeCourse.id, lessonId, Number(classId))
      replaceCourseInState(updated)
    })
  }

  const handleDistributeCourse = async () => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await distributeCourse(activeCourse.id)
      replaceCourseInState(updated)
    })
  }

  const handleAttachCourseMaterial = async (materialId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await attachCourseMaterial(activeCourse.id, materialId)
      replaceCourseInState(updated)
    })
  }

  const handleDetachCourseMaterial = async (materialId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await detachCourseMaterial(activeCourse.id, materialId)
      replaceCourseInState(updated)
    })
  }

  const handleAttachLessonMaterial = async (lessonId, materialId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await attachCourseLessonMaterial(activeCourse.id, lessonId, materialId)
      replaceCourseInState(updated)
    })
  }

  const handleDetachLessonMaterial = async (lessonId, materialId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await detachCourseLessonMaterial(activeCourse.id, lessonId, materialId)
      replaceCourseInState(updated)
    })
  }

  const handleSyncCourseOrder = async () => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await syncCourseOrder(activeCourse.id)
      replaceCourseInState(updated)
    })
  }

  const completedCount = activeCourse ? activeCourse.lessons.filter((l) => l.completed).length : 0

  return (
    <div className="app">
      <AppHeader />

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
                  <div className="stack-sm">
                    <div className="detail-header">
                      <div>
                        <h1 className="page-title">{selectedStudent.displayName}</h1>
                        <p className="card-hint">
                          {selectedStudent.notes || 'Заметок об ученике пока нет.'}
                        </p>
                      </div>
                      <div className="action-group">
                        <button
                          type="button"
                          className="icon-button"
                          onClick={startEditStudent}
                          aria-label="Редактировать ученика"
                          title="Редактировать ученика"
                        >
                          <Icon name="edit" />
                        </button>
                        <button
                          type="button"
                          className="icon-button icon-button-danger"
                          onClick={handleDeleteStudent}
                          disabled={saving}
                          aria-label="Удалить ученика"
                          title="Удалить ученика"
                        >
                          <Icon name="trash" />
                        </button>
                      </div>
                    </div>

                    <div className="share-link-bar">
                      {!selectedStudent.shareToken ? (
                        <button
                          type="button"
                          className="ghost-button"
                          onClick={handleGenerateShareLink}
                          disabled={saving}
                        >
                          Создать ссылку для ученика
                        </button>
                      ) : (
                        <>
                          <span className="empty-note">Ссылка ученика:</span>
                          <input
                            type="text"
                            className="share-link-input"
                            readOnly
                            value={`${window.location.origin}/s/${selectedStudent.shareToken}`}
                            aria-label="Ссылка для ученика"
                            onFocus={(e) => e.target.select()}
                          />
                          <button
                            type="button"
                            className="ghost-button"
                            onClick={handleCopyShareLink}
                          >
                            {copiedLink ? 'Скопировано' : 'Копировать'}
                          </button>
                          <button
                            type="button"
                            className="icon-button"
                            onClick={handleGenerateShareLink}
                            disabled={saving}
                            aria-label="Перевыпустить ссылку"
                            title="Перевыпустить ссылку"
                          >
                            <Icon name="reset" />
                          </button>
                          <button
                            type="button"
                            className="icon-button icon-button-danger"
                            onClick={handleRevokeShareLink}
                            disabled={saving}
                            aria-label="Отключить ссылку"
                            title="Отключить ссылку"
                          >
                            <Icon name="trash" />
                          </button>
                        </>
                      )}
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
                  <h2>Курсы ({currentCurriculum?.courses.length ?? 0})</h2>
                  <button
                    type="button"
                    className="primary-button"
                    onClick={() => setCreatingCourse((prev) => !prev)}
                  >
                    {creatingCourse ? 'Отмена' : '+ Новый курс'}
                  </button>
                </div>

                {creatingCourse && (
                  <form className="add-box" onSubmit={handleCreateCourse}>
                    <h3>Создать курс для {selectedStudent.displayName}</h3>
                    <div className="field-row">
                      <label className="field">
                        <span>На основе шаблона</span>
                        <select
                          value={newCourseTemplateId}
                          onChange={(e) => setNewCourseTemplateId(e.target.value)}
                          disabled={saving}
                        >
                          <option value="">Свой курс без шаблона</option>
                          {templates.map((tpl) => (
                            <option key={tpl.id} value={tpl.id}>
                              {tpl.title} ({tpl.lessons.length} уроков)
                            </option>
                          ))}
                        </select>
                      </label>
                      <label className="field">
                        <span>Название курса (необязательно)</span>
                        <input
                          type="text"
                          placeholder="По умолчанию как у шаблона"
                          value={newCourseTitle}
                          onChange={(e) => setNewCourseTitle(e.target.value)}
                          disabled={saving}
                        />
                      </label>
                    </div>
                    <div className="modal-actions">
                      <button type="submit" className="primary-button" disabled={saving}>
                        Создать курс
                      </button>
                    </div>
                  </form>
                )}

                {loadingCourse || !currentCurriculum ? (
                  <p className="empty-note">Загружаю курсы…</p>
                ) : currentCurriculum.courses.length === 0 ? (
                  <p className="empty-note">
                    У ученика пока нет курсов. Создайте свой курс или назначьте шаблон — структура скопируется
                    один раз, контент будет наследоваться.
                  </p>
                ) : (
                  <>
                    <div className="plan-tabs">
                      {currentCurriculum.courses.map((course) => (
                        <button
                          key={course.id}
                          type="button"
                          className={course.id === activeCourseId ? 'chip chip-active' : 'chip'}
                          onClick={() => {
                            setActiveCourseId(course.id)
                            setRenamingCourse(false)
                            setEditingLessonId(null)
                            setShowRemoved(false)
                          }}
                        >
                          {course.title} ({course.lessons.filter((l) => l.completed).length}/
                          {course.lessons.length})
                        </button>
                      ))}
                    </div>

                    {activeCourse && (
                      <div className="stack-md">
                        <div className="plan-summary">
                          {!renamingCourse ? (
                            <>
                              <div>
                                <strong>{activeCourse.title}</strong>
                                <span className="plan-progress">
                                  Пройдено {completedCount} из {activeCourse.lessons.length}
                                </span>
                              </div>
                              <div className="action-group">
                                <button
                                  type="button"
                                  className="icon-button"
                                  onClick={() => {
                                    setEditCourseTitle(activeCourse.title)
                                    setRenamingCourse(true)
                                  }}
                                  aria-label="Переименовать курс"
                                  title="Переименовать курс"
                                >
                                  <Icon name="rename" />
                                </button>
                                {activeCourse.templateId &&
                                  (activeCourse.titleOverridden ||
                                    activeCourse.descriptionOverridden) && (
                                  <button
                                    type="button"
                                    className="icon-button"
                                    onClick={handleResetCourse}
                                    disabled={saving || order.editing}
                                    aria-label="Сбросить курс к шаблону"
                                    title="Вернуть название и описание из шаблона"
                                  >
                                    <Icon name="reset" />
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className="icon-button icon-button-danger"
                                  onClick={handleDeleteCourse}
                                  disabled={saving || order.editing}
                                  aria-label="Удалить курс"
                                  title="Удалить курс"
                                >
                                  <Icon name="trash" />
                                </button>
                              </div>
                            </>
                          ) : (
                            <form className="inline-rename full-width" onSubmit={handleRenameCourse}>
                              <input
                                type="text"
                                value={editCourseTitle}
                                onChange={(e) => setEditCourseTitle(e.target.value)}
                                required
                              />
                              <button type="submit" className="primary-button" disabled={saving || order.editing}>
                                Сохранить
                              </button>
                              <button
                                type="button"
                                className="ghost-button"
                                onClick={() => setRenamingCourse(false)}
                              >
                                Отмена
                              </button>
                            </form>
                          )}
                        </div>

                        <LessonMaterials
                          materials={activeCourse.materials || []}
                          editing={renamingCourse}
                          disabled={saving || order.editing}
                          hint={
                            activeCourse.materialsOverridden
                              ? 'Материалы курса: свои (заменяют набор шаблона)'
                              : activeCourse.templateId
                                ? 'Материалы курса наследуются из шаблона'
                                : null
                          }
                          onAttach={handleAttachCourseMaterial}
                          onDetach={handleDetachCourseMaterial}
                        />

                        {activeCourse.newTemplateLessons.length > 0 && (
                          <div className="assign-controls">
                            <span className="meta-chip">
                              В шаблоне есть новые уроки: {activeCourse.newTemplateLessons.length}
                            </span>
                            <select
                              value={insertBeforeId}
                              onChange={(e) => setInsertBeforeId(e.target.value)}
                              disabled={saving || order.editing}
                              aria-label="Куда добавить новые уроки"
                            >
                              <option value="">в конец курса</option>
                              {activeCourse.lessons.map((lesson, index) => (
                                <option key={lesson.id} value={lesson.id}>
                                  перед уроком #{index + 1} «{lesson.title}»
                                </option>
                              ))}
                            </select>
                            <button
                              type="button"
                              className="ghost-button"
                              onClick={() =>
                                handleAddTemplateLessons(
                                  activeCourse.newTemplateLessons.map((l) => l.id),
                                  insertBeforeId ? Number(insertBeforeId) : null,
                                )
                              }
                              disabled={saving || order.editing}
                            >
                              {insertBeforeId ? 'Добавить перед уроком' : 'Добавить в конец'}
                            </button>
                          </div>
                        )}

                        <div className="assign-controls">
                          {removedCount > 0 && (
                            <button
                              type="button"
                              className="text-button"
                              onClick={() => setShowRemoved((prev) => !prev)}
                              disabled={order.editing}
                            >
                              {showRemoved
                                ? 'Скрыть удалённые'
                                : `Показать удалённые (${removedCount})`}
                            </button>
                          )}
                          {!order.editing &&
                            currentCurriculum.upcomingLessons.length > 0 &&
                            courseLessons.some((l) => !l.completed && !l.lessonId) && (
                            <button
                              type="button"
                              className="ghost-button"
                              onClick={handleDistributeCourse}
                              disabled={saving || order.editing}
                              title="Расставить свободные темы курса по ближайшим пустым занятиям ученика"
                            >
                              Распределить по расписанию
                            </button>
                          )}
                          {!order.editing &&
                            courseLessons.some((l) => !l.completed && l.assignedLesson) && (
                            <button
                              type="button"
                              className="ghost-button"
                              onClick={handleSyncCourseOrder}
                              disabled={saving || order.editing}
                              title="Выстроить незавершённые темы по датам назначенных занятий"
                            >
                              Упорядочить по датам
                            </button>
                          )}
                          {!order.editing && courseLessons.length > 1 && (
                            <button
                              type="button"
                              className="ghost-button"
                              onClick={order.startEditing}
                              disabled={saving || order.editing}
                            >
                              Изменить порядок
                            </button>
                          )}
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

                        {courseLessons.length === 0 ? (
                          <p className="empty-note">В этом курсе пока нет уроков.</p>
                        ) : visibleCourseLessons.length === 0 ? (
                          <p className="empty-note">
                            Все уроки курса удалены из шаблона — включите показ удалённых.
                          </p>
                        ) : (
                          <ul
                            className={
                              order.editing ? 'curriculum-list curriculum-list-editing' : 'curriculum-list'
                            }
                            onDragOver={order.handleDragOver}
                            onDrop={order.handleDrop}
                            onDragEnd={order.handleDragEnd}
                          >
                            {visibleCourseLessons.map((lesson, index) => {
                              const hasNext = index + 1 < visibleCourseLessons.length
                              const selectedClass =
                                classSelections[lesson.id] ||
                                currentCurriculum.upcomingLessons[0]?.id ||
                                ''
                              const rowClass = [
                                'curriculum-row',
                                'curriculum-row-col',
                                lesson.removedFromTemplate ? 'curriculum-row-archived' : '',
                                order.draggingId === lesson.id ? 'curriculum-row-dragging' : '',
                              ]
                                .filter(Boolean)
                                .join(' ')

                              return (
                                <Fragment key={lesson.id}>
                                  {order.dropGap === index && (
                                    <li className="curriculum-slot" aria-hidden="true" />
                                  )}
                                  <li
                                  data-lesson-row={lesson.id}
                                  className={rowClass}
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
                                        hiddenMaterials={lesson.hiddenMaterials || []}
                                        readOnly={lesson.completed}
                                        editing
                                        disabled={saving || order.editing}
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
                                        <button type="submit" className="primary-button" disabled={saving || order.editing}>
                                          Сохранить
                                        </button>
                                      </div>
                                    </form>
                                  ) : (
                                    <>
                                      <div className="curriculum-main">
                                        <div className="order-controls">
                                          {order.editing && !lesson.completed && (
                                            <span
                                              className="drag-handle"
                                              draggable
                                              title="Перетащите, чтобы изменить порядок"
                                              onDragStart={(event) =>
                                                order.handleDragStart(event, lesson.id)
                                              }
                                            >
                                              ⠿
                                            </span>
                                          )}
                                          <span className="topic-pos">#{index + 1}</span>
                                        </div>

                                        <input
                                          type="checkbox"
                                          className="item-check"
                                          checked={lesson.completed}
                                          onChange={() => handleCompleteLesson(lesson)}
                                          disabled={
                                            saving ||
                                            lesson.completed ||
                                            order.editing ||
                                            Boolean(
                                              lesson.assignedLesson &&
                                                lesson.assignedLesson.status !== 'COMPLETED' &&
                                                new Date(lesson.assignedLesson.endAt) > new Date(),
                                            )
                                          }
                                          title={
                                            !lesson.completed &&
                                            lesson.assignedLesson &&
                                            lesson.assignedLesson.status !== 'COMPLETED' &&
                                            new Date(lesson.assignedLesson.endAt) > new Date()
                                              ? 'Занятие ещё не прошло — отметить прохождение можно после окончания урока'
                                              : undefined
                                          }
                                          aria-label={`Отметить урок ${lesson.title} пройденным`}
                                        />

                                        <div className="curriculum-body">
                                          <div className="curriculum-title-row">
                                            <strong className={lesson.completed ? 'topic-done' : ''}>
                                              {lesson.title}
                                            </strong>
                                            {lesson.removedFromTemplate && (
                                              <span className="meta-chip meta-chip-muted">
                                                удалён из шаблона
                                              </span>
                                            )}
                                          </div>
                                          {lesson.description && (
                                            <p className="curriculum-desc">{lesson.description}</p>
                                          )}
                                        </div>

                                        <div className="action-group">
                                          <button
                                            type="button"
                                            className="icon-button"
                                            onClick={() =>
                                              setOpenMaterialsLessonId((prev) =>
                                                prev === lesson.id ? null : lesson.id,
                                              )
                                            }
                                            disabled={saving || order.editing}
                                            aria-label="Материалы урока"
                                            title="Материалы урока курса"
                                          >
                                            <Icon name="file" />
                                          </button>
                                          {!lesson.completed && (
                                            <>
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
                                              {lesson.templateLessonId &&
                                                (lesson.titleOverridden ||
                                                  lesson.descriptionOverridden) && (
                                                <button
                                                  type="button"
                                                  className="icon-button"
                                                  onClick={() => handleResetLesson(lesson.id)}
                                                  disabled={saving || order.editing}
                                                  aria-label="Сбросить урок к шаблону"
                                                  title="Вернуть контент из шаблона"
                                                >
                                                  <Icon name="reset" />
                                                </button>
                                              )}
                                              {lesson.templateLessonId && lesson.removedFromTemplate && (
                                                <button
                                                  type="button"
                                                  className="icon-button"
                                                  onClick={() => handleDetachLesson(lesson.id)}
                                                  disabled={saving || order.editing}
                                                  aria-label="Отвязать урок от шаблона"
                                                  title="Записать текущий контент в урок и отвязать от шаблона"
                                                >
                                                  <Icon name="detach" />
                                                </button>
                                              )}
                                            </>
                                          )}
                                          <button
                                            type="button"
                                            className="icon-button icon-button-danger"
                                            onClick={() => handleDeleteLesson(lesson)}
                                            disabled={saving || order.editing}
                                            aria-label="Удалить урок"
                                            title="Удалить урок"
                                          >
                                            <Icon name="trash" />
                                          </button>
                                        </div>
                                      </div>

                                      <div className="curriculum-assign">
                                        {lesson.assignedLesson ? (
                                          <div className="assigned-bar">
                                            <span
                                              className={
                                                lesson.completed || lesson.assignedLesson.status === 'COMPLETED'
                                                  ? 'assigned-badge'
                                                  : lesson.assignedLesson.status === 'CANCELLED'
                                                    ? 'assigned-badge assigned-badge-muted'
                                                    : 'assigned-badge assigned-badge-planned'
                                              }
                                            >
                                              Занятие:{' '}
                                              {formatShortDateTime(
                                                lesson.assignedLesson.startAt,
                                                lesson.assignedLesson.endAt,
                                              )}
                                              {lesson.lessonPosition === 1 ? ' · слот 2 (спаренное)' : ''}
                                              {lesson.assignedLesson.status === 'COMPLETED'
                                                ? ' · проведено'
                                                : lesson.assignedLesson.status === 'CANCELLED'
                                                  ? ' · отменено'
                                                  : lesson.assignedLesson.status
                                                    ? ' · запланировано'
                                                    : ''}
                                            </span>
                                            {!lesson.completed && (
                                              <button
                                                type="button"
                                                className="icon-button icon-button-compact"
                                                onClick={() => handleAssignClass(lesson.id, null)}
                                                disabled={saving || order.editing}
                                                aria-label="Снять с занятия"
                                                title="Снять с занятия"
                                              >
                                                <Icon name="unassign" />
                                              </button>
                                            )}
                                          </div>
                                        ) : currentCurriculum.upcomingLessons.length === 0 ? (
                                          <span className="empty-note">
                                            Нет предстоящих занятий для привязки — создайте занятие в календаре.
                                          </span>
                                        ) : (
                                          <div className="assign-controls">
                                            <select
                                              value={selectedClass}
                                              onChange={(e) =>
                                                setClassSelections((prev) => ({
                                                  ...prev,
                                                  [lesson.id]: e.target.value,
                                                }))
                                              }
                                              disabled={saving || order.editing}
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
                                              onClick={() => handleAssignClass(lesson.id, Number(selectedClass))}
                                              disabled={saving || !selectedClass || order.editing}
                                            >
                                              Назначить на занятие
                                            </button>
                                            {hasNext && (
                                              <button
                                                type="button"
                                                className="ghost-button"
                                                onClick={() => handlePairAdjacent(lesson.id)}
                                                disabled={saving || !selectedClass || order.editing}
                                                title="Назначить этот и следующий уроки на выбранное занятие"
                                              >
                                                Спарить со следующим
                                              </button>
                                            )}
                                          </div>
                                        )}
                                      </div>

                                      {openMaterialsLessonId === lesson.id && (
                                        <LessonMaterials
                                          materials={lesson.materials || []}
                                          hiddenMaterials={lesson.hiddenMaterials || []}
                                          readOnly={lesson.completed}
                                          disabled={saving || order.editing}
                                          onAttach={(materialId) =>
                                            handleAttachLessonMaterial(lesson.id, materialId)
                                          }
                                          onDetach={(materialId) =>
                                            handleDetachLessonMaterial(lesson.id, materialId)
                                          }
                                        />
                                      )}
                                    </>
                                  )}
                                </li>
                                </Fragment>
                              )
                            })}
                            {order.dropGap === visibleCourseLessons.length && (
                              <li className="curriculum-slot" aria-hidden="true" />
                            )}
                          </ul>
                        )}

                        <form className="add-box" onSubmit={handleAddLesson}>
                          <h3>Добавить свой урок в курс</h3>
                          <label className="field">
                            <span>Название урока</span>
                            <input
                              type="text"
                              placeholder="Например, Индивидуальный разбор ошибок"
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
                              value={newLessonDescription}
                              onChange={(e) => setNewLessonDescription(e.target.value)}
                              disabled={saving || order.editing}
                            />
                          </label>
                          <div className="modal-actions">
                            <button type="submit" className="primary-button" disabled={saving || order.editing}>
                              + Добавить урок в курс
                            </button>
                          </div>
                        </form>
                      </div>
                    )}
                  </>
                )}
              </section>

              {currentCurriculum && currentCurriculum.upcomingLessons.length > 0 && (
                <section className="card">
                  <div className="section-head">
                    <h2>Предстоящие занятия ({currentCurriculum.upcomingLessons.length})</h2>
                  </div>
                  <ul className="upcoming-swap-list">
                    {currentCurriculum.upcomingLessons.map((les) => {
                      const topics = les.topics || []
                      return (
                        <li key={les.id} className="upcoming-swap-row">
                          <div className="curriculum-body">
                            <strong>{formatShortDateTime(les.startAt, les.endAt)}</strong>
                            {topics.length === 0 ? (
                              <p className="empty-note">Темы пока не привязаны.</p>
                            ) : (
                              <div className="badge-row">
                                {topics.map((t) => (
                                  <span key={t.id} className="meta-chip">
                                    {t.courseTitle ? `${t.courseTitle}: ` : ''}
                                    {t.title}
                                  </span>
                                ))}
                              </div>
                            )}
                          </div>
                        </li>
                      )
                    })}
                  </ul>
                </section>
              )}
            </div>
          )}
        </section>
      </main>
      <div ref={order.ghostRef} className="drag-ghost" aria-hidden="true" />
    </div>
  )
}
