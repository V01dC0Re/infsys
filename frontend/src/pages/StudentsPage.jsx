import { useCallback, useEffect, useRef, useState } from 'react'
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
  markCourseLessonViewed,
  fetchStudentCurriculum,
  fetchStudents,
  fetchTemplates,
  pairCourseLessonsOnClass,
  reorderCourseLessons,
  resetCourseLesson,
  resetStudentCourse,
  updateCourseLesson,
  updateCourseLessonPriority,
  updateStudent,
  updateStudentCourse,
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
  const [newBoardUrl, setNewBoardUrl] = useState('')
  const [newNotes, setNewNotes] = useState('')

  // Редактирование ученика
  const [editingStudent, setEditingStudent] = useState(false)
  const [editFirstName, setEditFirstName] = useState('')
  const [editLastName, setEditLastName] = useState('')
  const [editBoardUrl, setEditBoardUrl] = useState('')
  const [editNotes, setEditNotes] = useState('')

  // Создание курса
  const [creatingCourse, setCreatingCourse] = useState(false)
  const [newCourseTemplateId, setNewCourseTemplateId] = useState('')
  const [newCourseTitle, setNewCourseTitle] = useState('')

  // Переименование курса (переопределение контента курса)
  const [renamingCourse, setRenamingCourse] = useState(false)
  const [editCourseTitle, setEditCourseTitle] = useState('')

  // Добавление и правка урока курса
  const [newLessonTitle, setNewLessonTitle] = useState('')
  const [newLessonPriority, setNewLessonPriority] = useState('STANDARD')
  const [newLessonDescription, setNewLessonDescription] = useState('')
  const [newLessonDuration, setNewLessonDuration] = useState('')

  const [editingLessonId, setEditingLessonId] = useState(null)
  const [editLessonTitle, setEditLessonTitle] = useState('')
  const [editLessonDescription, setEditLessonDescription] = useState('')
  const [editLessonDuration, setEditLessonDuration] = useState('')
  const [editLessonOriginal, setEditLessonOriginal] = useState(null)

  // Выбранное занятие для привязки у каждого урока (lessonId -> classId)
  const [classSelections, setClassSelections] = useState({})

  // Куда вставить новые уроки шаблона: пусто — в конец курса (§4.9)
  const [insertBeforeId, setInsertBeforeId] = useState('')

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
    loadCurriculum(selectedStudentId)
  }, [selectedStudentId, loadCurriculum])

  const selectedStudent = students.find((s) => s.id === selectedStudentId) || null
  const currentCurriculum = curriculumStudentId === selectedStudentId ? curriculum : null
  const activeCourse = currentCurriculum?.courses.find((c) => c.id === activeCourseId) || null

  const replaceCourseInState = (updatedCourse) => {
    setCurriculum((prev) => ({
      ...prev,
      courses: prev.courses.map((c) => (c.id === updatedCourse.id ? updatedCourse : c)),
    }))
  }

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
    })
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
    await run(async () => {
      const updated = await updateStudent(selectedStudent.id, {
        firstName: editFirstName.trim(),
        lastName: editLastName.trim() || null,
        boardUrl: editBoardUrl.trim() || null,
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
    const duration = newLessonDuration ? Number(newLessonDuration) : null
    await run(async () => {
      const updated = await addOwnCourseLesson(activeCourse.id, {
        title: newLessonTitle.trim(),
        description: newLessonDescription.trim() || null,
        durationMinutes: duration && duration > 0 ? duration : null,
        priority: newLessonPriority,
      })
      replaceCourseInState(updated)
      setNewLessonTitle('')
      setNewLessonDescription('')
      setNewLessonDuration('')
      setNewLessonPriority('STANDARD')
    })
  }

  const startEditLesson = (lesson) => {
    setEditingLessonId(lesson.id)
    setEditLessonTitle(lesson.title)
    setEditLessonDescription(lesson.description || '')
    setEditLessonDuration(lesson.durationMinutes ? String(lesson.durationMinutes) : '')
    // Запоминаем исходные значения: в запрос уходят только изменённые поля,
    // иначе любая правка замораживала бы весь контент урока.
    setEditLessonOriginal({
      title: lesson.title,
      description: lesson.description || '',
      duration: lesson.durationMinutes ? String(lesson.durationMinutes) : '',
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
    if (editLessonDuration !== (original.duration ?? '')) {
      const duration = editLessonDuration ? Number(editLessonDuration) : null
      payload.durationMinutes = duration && duration > 0 ? duration : null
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

  const handleMarkViewed = async (lessonId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await markCourseLessonViewed(activeCourse.id, lessonId)
      replaceCourseInState(updated)
    })
  }

  const handleResetLesson = async (lessonId) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await resetCourseLesson(activeCourse.id, lessonId)
      replaceCourseInState(updated)
    })
  }

  const handlePriority = async (lessonId, priority) => {
    if (!activeCourse) return
    await run(async () => {
      const updated = await updateCourseLessonPriority(activeCourse.id, lessonId, priority)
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

  const moveLesson = async (index, delta) => {
    if (!activeCourse) return
    const target = index + delta
    const list = [...activeCourse.lessons]
    if (target < 0 || target >= list.length) return
    const [moved] = list.splice(index, 1)
    list.splice(target, 0, moved)
    await run(async () => {
      const updated = await reorderCourseLessons(activeCourse.id, list.map((l) => l.id))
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

  const completedCount = activeCourse ? activeCourse.lessons.filter((l) => l.completed).length : 0

  return (
    <div className="app">
      <AppHeader subtitle="Профили учеников и их курсы" />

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
                                {!activeCourse.templateId && (
                                  <span className="meta-chip meta-chip-muted">свой курс</span>
                                )}
                                {activeCourse.titleOverridden && (
                                  <span className="meta-chip">своё название</span>
                                )}
                                {activeCourse.descriptionOverridden && (
                                  <span className="meta-chip">своё описание</span>
                                )}
                                {activeCourse.templateId &&
                                  !activeCourse.titleOverridden &&
                                  !activeCourse.descriptionOverridden && (
                                    <span className="meta-chip meta-chip-muted">из шаблона</span>
                                  )}
                              </div>
                              <div className="action-group">
                                <button
                                  type="button"
                                  className="ghost-button"
                                  onClick={() => {
                                    setEditCourseTitle(activeCourse.title)
                                    setRenamingCourse(true)
                                  }}
                                >
                                  Переименовать
                                </button>
                                {activeCourse.templateId &&
                                  (activeCourse.titleOverridden ||
                                    activeCourse.descriptionOverridden) && (
                                  <button
                                    type="button"
                                    className="ghost-button"
                                    onClick={handleResetCourse}
                                    disabled={saving}
                                    title="Вернуть название и описание из шаблона"
                                  >
                                    Сбросить к шаблону
                                  </button>
                                )}
                                <button
                                  type="button"
                                  className="danger-ghost-button"
                                  onClick={handleDeleteCourse}
                                  disabled={saving}
                                >
                                  Удалить курс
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
                              <button type="submit" className="primary-button" disabled={saving}>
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

                        {activeCourse.newTemplateLessons.length > 0 && (
                          <div className="assign-controls">
                            <span className="meta-chip">
                              В шаблоне есть новые уроки: {activeCourse.newTemplateLessons.length}
                            </span>
                            <select
                              value={insertBeforeId}
                              onChange={(e) => setInsertBeforeId(e.target.value)}
                              disabled={saving}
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
                              disabled={saving}
                            >
                              {insertBeforeId ? 'Добавить перед уроком' : 'Добавить в конец'}
                            </button>
                          </div>
                        )}

                        {activeCourse.lessons.length === 0 ? (
                          <p className="empty-note">В этом курсе пока нет уроков.</p>
                        ) : (
                          <ul className="curriculum-list">
                            {activeCourse.lessons.map((lesson, index) => {
                              const priorityMeta =
                                TOPIC_PRIORITY_META[lesson.priority] || TOPIC_PRIORITY_META.STANDARD
                              const hasNext = index + 1 < activeCourse.lessons.length
                              const selectedClass =
                                classSelections[lesson.id] ||
                                currentCurriculum.upcomingLessons[0]?.id ||
                                ''

                              return (
                                <li key={lesson.id} className="curriculum-row curriculum-row-col">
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
                                          <span>Длительность, мин</span>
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
                                            onClick={() => moveLesson(index, -1)}
                                            title="Выше"
                                          >
                                            ↑
                                          </button>
                                          <span className="topic-pos">#{index + 1}</span>
                                          <button
                                            type="button"
                                            className="mini-btn"
                                            disabled={index === activeCourse.lessons.length - 1 || saving}
                                            onClick={() => moveLesson(index, 1)}
                                            title="Ниже"
                                          >
                                            ↓
                                          </button>
                                        </div>

                                        <input
                                          type="checkbox"
                                          className="item-check"
                                          checked={lesson.completed}
                                          onChange={() => handleCompleteLesson(lesson)}
                                          disabled={saving || lesson.completed}
                                          aria-label={`Отметить урок ${lesson.title} пройденным`}
                                        />

                                        <div className="curriculum-body">
                                          <div className="curriculum-title-row">
                                            <strong className={lesson.completed ? 'topic-done' : ''}>
                                              {lesson.title}
                                            </strong>
                                            <span className={`priority-pill ${priorityMeta.badgeClass}`}>
                                              {priorityMeta.label}
                                            </span>
                                            {lesson.durationMinutes && (
                                              <span className="meta-chip">{lesson.durationMinutes} мин</span>
                                            )}
                                            {lesson.titleOverridden && (
                                              <span className="meta-chip">своё название</span>
                                            )}
                                            {lesson.descriptionOverridden && (
                                              <span className="meta-chip">своё описание</span>
                                            )}
                                            {lesson.durationOverridden && (
                                              <span className="meta-chip">своя длительность</span>
                                            )}
                                            {lesson.updatedByTemplate && (
                                              <span className="meta-chip">обновлено преподавателем</span>
                                            )}
                                            {lesson.updatedByTemplate && (
                                              <button
                                                type="button"
                                                className="text-button"
                                                onClick={() => handleMarkViewed(lesson.id)}
                                                disabled={saving}
                                                title="Отметить, что ученик видел текущую версию урока"
                                              >
                                                отметить просмотр
                                              </button>
                                            )}
                                            {lesson.removedFromTemplate && (
                                              <span className="meta-chip meta-chip-muted">
                                                удалён из шаблона
                                              </span>
                                            )}
                                            {lesson.completed && (
                                              <span className="meta-chip">заморожен</span>
                                            )}
                                          </div>
                                          {lesson.description && (
                                            <p className="curriculum-desc">{lesson.description}</p>
                                          )}
                                        </div>

                                        <div className="action-group">
                                          {!lesson.completed && (
                                            <>
                                              <button
                                                type="button"
                                                className="ghost-button"
                                                onClick={() => startEditLesson(lesson)}
                                                disabled={saving}
                                              >
                                                Изменить
                                              </button>
                                              <select
                                                value={lesson.priority}
                                                onChange={(e) => handlePriority(lesson.id, e.target.value)}
                                                disabled={saving}
                                                aria-label="Приоритет урока"
                                              >
                                                {PRIORITY_OPTIONS.map((opt) => (
                                                  <option key={opt.value} value={opt.value}>
                                                    {opt.label}
                                                  </option>
                                                ))}
                                              </select>
                                              {lesson.templateLessonId &&
                                                (lesson.titleOverridden ||
                                                  lesson.descriptionOverridden ||
                                                  lesson.durationOverridden) && (
                                                <button
                                                  type="button"
                                                  className="ghost-button"
                                                  onClick={() => handleResetLesson(lesson.id)}
                                                  disabled={saving}
                                                  title="Вернуть контент из шаблона"
                                                >
                                                  Сбросить к шаблону
                                                </button>
                                              )}
                                              {lesson.templateLessonId && lesson.removedFromTemplate && (
                                                <button
                                                  type="button"
                                                  className="ghost-button"
                                                  onClick={() => handleDetachLesson(lesson.id)}
                                                  disabled={saving}
                                                  title="Записать текущий контент в урок и отвязать от шаблона"
                                                >
                                                  Отвязать
                                                </button>
                                              )}
                                            </>
                                          )}
                                          <button
                                            type="button"
                                            className="danger-ghost-button"
                                            onClick={() => handleDeleteLesson(lesson)}
                                            disabled={saving}
                                          >
                                            Удалить
                                          </button>
                                        </div>
                                      </div>

                                      <div className="curriculum-assign">
                                        {lesson.assignedLesson ? (
                                          <div className="assigned-bar">
                                            <span className="assigned-badge">
                                              Занятие:{' '}
                                              {formatShortDateTime(
                                                lesson.assignedLesson.startAt,
                                                lesson.assignedLesson.endAt,
                                              )}
                                              {lesson.lessonPosition === 1 ? ' · слот 2 (спаренное)' : ''}
                                            </span>
                                            <button
                                              type="button"
                                              className="text-button"
                                              onClick={() => handleAssignClass(lesson.id, null)}
                                              disabled={saving}
                                            >
                                              Снять с занятия
                                            </button>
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
                                              onClick={() => handleAssignClass(lesson.id, Number(selectedClass))}
                                              disabled={saving || !selectedClass}
                                            >
                                              Назначить на занятие
                                            </button>
                                            {hasNext && (
                                              <button
                                                type="button"
                                                className="ghost-button"
                                                onClick={() => handlePairAdjacent(lesson.id)}
                                                disabled={saving || !selectedClass}
                                                title="Назначить этот и следующий уроки на выбранное занятие"
                                              >
                                                Спарить со следующим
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

                        <form className="add-box" onSubmit={handleAddLesson}>
                          <h3>Добавить свой урок в курс</h3>
                          <div className="field-row">
                            <label className="field">
                              <span>Название урока</span>
                              <input
                                type="text"
                                placeholder="Например, Индивидуальный разбор ошибок"
                                value={newLessonTitle}
                                onChange={(e) => setNewLessonTitle(e.target.value)}
                                disabled={saving}
                                required
                              />
                            </label>
                            <label className="field">
                              <span>Приоритет</span>
                              <select
                                value={newLessonPriority}
                                onChange={(e) => setNewLessonPriority(e.target.value)}
                                disabled={saving}
                              >
                                {PRIORITY_OPTIONS.map((opt) => (
                                  <option key={opt.value} value={opt.value}>
                                    {opt.label}
                                  </option>
                                ))}
                              </select>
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
                              value={newLessonDescription}
                              onChange={(e) => setNewLessonDescription(e.target.value)}
                              disabled={saving}
                            />
                          </label>
                          <div className="modal-actions">
                            <button type="submit" className="primary-button" disabled={saving}>
                              + Добавить урок в курс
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
