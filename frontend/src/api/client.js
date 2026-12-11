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

export function addTemplateTopic(templateId, payload) {
  return request(`/templates/${templateId}/topics`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateTemplateTopic(templateId, topicId, payload) {
  return request(`/templates/${templateId}/topics/${topicId}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

export function deleteTemplateTopic(templateId, topicId) {
  return request(`/templates/${templateId}/topics/${topicId}`, {
    method: 'DELETE',
  })
}

export function reorderTemplateTopics(templateId, topicIds) {
  return request(`/templates/${templateId}/topics/order`, {
    method: 'PUT',
    body: JSON.stringify({ topicIds }),
  })
}

// ---------- Индивидуальные учебные планы ----------

export function fetchStudentCurriculum(studentId) {
  return request(`/students/${studentId}/plans`)
}

export function createStudyPlan(studentId, payload) {
  return request(`/students/${studentId}/plans`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateStudyPlan(planId, title) {
  return request(`/plans/${planId}`, {
    method: 'PATCH',
    body: JSON.stringify({ title }),
  })
}

export function deleteStudyPlan(planId) {
  return request(`/plans/${planId}`, {
    method: 'DELETE',
  })
}

export function addPlanItem(planId, payload) {
  return request(`/plans/${planId}/items`, {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updatePlanItem(planId, itemId, payload) {
  return request(`/plans/${planId}/items/${itemId}`, {
    method: 'PUT',
    body: JSON.stringify(payload),
  })
}

export function deletePlanItem(planId, itemId) {
  return request(`/plans/${planId}/items/${itemId}`, {
    method: 'DELETE',
  })
}

export function reorderPlanItems(planId, itemIds) {
  return request(`/plans/${planId}/items/order`, {
    method: 'PUT',
    body: JSON.stringify({ itemIds }),
  })
}

export function assignPlanItemToLesson(planId, itemId, lessonId) {
  return request(`/plans/${planId}/items/${itemId}/assign`, {
    method: 'POST',
    body: JSON.stringify({ lessonId }),
  })
}

export function pairPlanItemsOnLesson(planId, itemId, lessonId) {
  return request(`/plans/${planId}/items/${itemId}/pair`, {
    method: 'POST',
    body: JSON.stringify({ lessonId }),
  })
}

export function assignLessonTopics(lessonId, itemIds) {
  return request(`/lessons/${lessonId}/topics`, {
    method: 'PUT',
    body: JSON.stringify({ itemIds }),
  })
}
