const API = '/api/v1'

async function request(path, options = {}) {
  const headers = { Accept: 'application/json', ...(options.headers || {}) }
  if (options.body && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(`${API}${path}`, {
    ...options,
    headers,
  })
  if (!response.ok) {
    let message = `Ошибка ${response.status}`
    let code = 'HTTP_ERROR'
    try {
      const body = await response.json()
      if (body?.code) code = body.code
      if (body?.message) message = body.message
      if (body?.fieldErrors && Object.keys(body.fieldErrors).length > 0) {
        const details = Object.values(body.fieldErrors).join('; ')
        message = `${message}: ${details}`
      }
    } catch {
      // тело не JSON — оставляем код ответа
    }
    const error = new Error(message)
    error.status = response.status
    error.code = code
    throw error
  }
  if (response.status === 204) {
    return null
  }
  const text = await response.text()
  return text ? JSON.parse(text) : null
}

// ---------- Расписание и свободные окна ----------

export function findSlots({ from, to, durationMinutes, excludeLessonId }) {
  const params = { from, to, durationMinutes: String(durationMinutes) }
  if (excludeLessonId != null) {
    params.excludeLessonId = String(excludeLessonId)
  }
  const query = new URLSearchParams(params)
  return request(`/schedule/slots?${query}`)
}

export function fetchLessons({ from, to, includeCancelled = false }) {
  const query = new URLSearchParams({
    from,
    to,
    includeCancelled: String(Boolean(includeCancelled)),
  })
  return request(`/lessons?${query}`)
}

export function createLesson({ studentId, startAt, endAt }) {
  return request('/lessons', {
    method: 'POST',
    body: JSON.stringify({ studentId, startAt, endAt }),
  })
}

export function rescheduleLesson(id, { version, startAt, endAt }) {
  return request(`/lessons/${id}/reschedule`, {
    method: 'POST',
    body: JSON.stringify({ version, startAt, endAt }),
  })
}

export function cancelLesson(id, { version }) {
  return request(`/lessons/${id}/cancel`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  })
}

export function completeLesson(id, { version }) {
  return request(`/lessons/${id}/complete`, {
    method: 'POST',
    body: JSON.stringify({ version }),
  })
}

// ---------- Ученики ----------

export function fetchStudents() {
  return request('/students')
}

export function createStudent(payload) {
  return request('/students', {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateStudent(id, payload) {
  return request(`/students/${id}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

export function deleteStudent(id) {
  return request(`/students/${id}`, {
    method: 'DELETE',
  })
}

// ---------- Шаблоны курсов ----------

export function fetchTemplates() {
  return request('/templates')
}

export function createTemplate(payload) {
  return request('/templates', {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateTemplate(id, payload) {
  return request(`/templates/${id}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

export function deleteTemplate(id) {
  return request(`/templates/${id}`, {
    method: 'DELETE',
  })
}

export function addTemplateLesson(templateId, payload) {
  return request(`/templates/${templateId}/lessons`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateTemplateLesson(templateId, lessonId, payload) {
  return request(`/templates/${templateId}/lessons/${lessonId}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

/** «Удаление» урока шаблона — архивация: у учеников он остаётся. */
export function archiveTemplateLesson(templateId, lessonId) {
  return request(`/templates/${templateId}/lessons/${lessonId}`, {
    method: 'DELETE',
  })
}

export function restoreTemplateLesson(templateId, lessonId) {
  return request(`/templates/${templateId}/lessons/${lessonId}/restore`, {
    method: 'POST',
  })
}

export function reorderTemplateLessons(templateId, lessonIds) {
  return request(`/templates/${templateId}/lessons/order`, {
    method: 'PUT',
    body: JSON.stringify({ lessonIds }),
  })
}

// ---------- Курсы учеников ----------

export function fetchStudentCurriculum(studentId) {
  return request(`/students/${studentId}/courses`)
}

export function createStudentCourse(studentId, payload) {
  return request(`/students/${studentId}/courses`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateStudentCourse(courseId, payload) {
  return request(`/courses/${courseId}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  })
}

export function resetStudentCourse(courseId) {
  return request(`/courses/${courseId}/reset`, {
    method: 'POST',
  })
}

export function deleteStudentCourse(courseId) {
  return request(`/courses/${courseId}`, {
    method: 'DELETE',
  })
}

export function addOwnCourseLesson(courseId, payload) {
  return request(`/courses/${courseId}/lessons`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateCourseLesson(courseId, lessonId, payload) {
  return request(`/courses/${courseId}/lessons/${lessonId}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

export function resetCourseLesson(courseId, lessonId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/reset`, {
    method: 'POST',
  })
}

export function updateCourseLessonPriority(courseId, lessonId, priority) {
  return request(`/courses/${courseId}/lessons/${lessonId}/priority`, {
    method: 'PATCH',
    body: JSON.stringify({ priority }),
  })
}

export function deleteCourseLesson(courseId, lessonId, { confirmCompleted = false } = {}) {
  const query = confirmCompleted ? '?confirmCompleted=true' : ''
  return request(`/courses/${courseId}/lessons/${lessonId}${query}`, {
    method: 'DELETE',
  })
}

export function reorderCourseLessons(courseId, lessonIds) {
  return request(`/courses/${courseId}/lessons/order`, {
    method: 'PUT',
    body: JSON.stringify({ lessonIds }),
  })
}

export function completeCourseLesson(courseId, lessonId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/complete`, {
    method: 'POST',
  })
}

export function markCourseLessonViewed(courseId, lessonId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/view`, {
    method: 'POST',
  })
}

export function detachCourseLesson(courseId, lessonId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/detach`, {
    method: 'POST',
  })
}

export function addTemplateLessonsToCourse(courseId, templateLessonIds, beforeLessonId = null) {
  return request(`/courses/${courseId}/lessons/from-template`, {
    method: 'POST',
    body: JSON.stringify({ templateLessonIds, beforeLessonId }),
  })
}

export function assignCourseLessonToClass(courseId, lessonId, classId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/assign`, {
    method: 'POST',
    body: JSON.stringify({ lessonId: classId }),
  })
}

export function pairCourseLessonsOnClass(courseId, lessonId, classId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/pair`, {
    method: 'POST',
    body: JSON.stringify({ lessonId: classId }),
  })
}

export function assignLessonTopics(lessonId, lessonIds) {
  return request(`/lessons/${lessonId}/topics`, {
    method: 'PUT',
    body: JSON.stringify({ lessonIds }),
  })
}
