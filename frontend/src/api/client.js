const API = '/api/v1'
const ACCESS_TOKEN_KEY = 'infsys_access_token'
const PORTAL_TOKEN_KEY = 'infsys_portal_token'

let unauthorizedHandler = null
let refreshInFlight = null

export function setUnauthorizedHandler(handler) {
  unauthorizedHandler = handler
}

export function getStoredAccessToken() {
  try {
    return window.localStorage.getItem(ACCESS_TOKEN_KEY) || ''
  } catch {
    return ''
  }
}

export function setStoredAccessToken(token) {
  try {
    if (token) {
      window.localStorage.setItem(ACCESS_TOKEN_KEY, token)
    } else {
      window.localStorage.removeItem(ACCESS_TOKEN_KEY)
    }
  } catch {
    // localStorage может быть недоступен в изолированном окружении
  }
}

export function getStoredPortalToken() {
  try {
    return window.localStorage.getItem(PORTAL_TOKEN_KEY) || ''
  } catch {
    return ''
  }
}

export function setStoredPortalToken(token) {
  try {
    if (token) {
      window.localStorage.setItem(PORTAL_TOKEN_KEY, token)
    } else {
      window.localStorage.removeItem(PORTAL_TOKEN_KEY)
    }
  } catch {
    // игнорируем ошибку хранилища
  }
}

async function parseErrorResponse(response) {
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
  return error
}

async function refreshTutorSession() {
  if (!refreshInFlight) {
    refreshInFlight = fetch(`${API}/auth/refresh`, {
      method: 'POST',
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    })
      .then(async (res) => {
        if (!res.ok) {
          setStoredAccessToken('')
          return null
        }
        const data = await res.json()
        setStoredAccessToken(data?.accessToken || '')
        return data
      })
      .catch(() => null)
      .finally(() => {
        refreshInFlight = null
      })
  }
  return refreshInFlight
}

async function request(path, options = {}) {
  const { skipAuth = false, _retried = false, headers: customHeaders, ...restOptions } = options
  const headers = { Accept: 'application/json', ...(customHeaders || {}) }
  const isFormData = typeof FormData !== 'undefined' && restOptions.body instanceof FormData
  if (restOptions.body && !isFormData && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json'
  }
  if (!skipAuth && !headers.Authorization) {
    const token = getStoredAccessToken()
    if (token) {
      headers.Authorization = `Bearer ${token}`
    }
  }
  const response = await fetch(`${API}${path}`, {
    credentials: 'same-origin',
    ...restOptions,
    headers,
  })
  if (response.status === 401 && !skipAuth && !_retried) {
    const refreshed = await refreshTutorSession()
    if (refreshed?.accessToken) {
      return request(path, { ...options, _retried: true })
    }
    setStoredAccessToken('')
    unauthorizedHandler?.()
  }
  if (!response.ok) {
    throw await parseErrorResponse(response)
  }
  if (response.status === 204) {
    return null
  }
  const text = await response.text()
  return text ? JSON.parse(text) : null
}

// ---------- Аутентификация репетитора ----------

export function fetchCurrentTutor() {
  return request('/auth/me')
}

export async function loginTutor({ email, password }) {
  const data = await request('/auth/login', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ email, password }),
  })
  setStoredAccessToken(data?.accessToken || '')
  return data
}

export async function registerTutor({ email, password }) {
  const data = await request('/auth/register', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ email, password }),
  })
  setStoredAccessToken(data?.accessToken || '')
  return data
}

export async function logoutTutor() {
  try {
    await request('/auth/logout', { method: 'POST', skipAuth: true })
  } finally {
    setStoredAccessToken('')
  }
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

export function createLesson({ studentId, startAt, endAt, courseId = null, fillUpcomingEmpty = false }) {
  const payload = { studentId, startAt, endAt }
  if (courseId != null) {
    payload.courseId = courseId
    payload.fillUpcomingEmpty = Boolean(fillUpcomingEmpty)
  }
  return request('/lessons', {
    method: 'POST',
    body: JSON.stringify(payload),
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
    body: JSON.stringify({ classLessonId: classId }),
  })
}

export function pairCourseLessonsOnClass(courseId, lessonId, classId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/pair`, {
    method: 'POST',
    body: JSON.stringify({ classLessonId: classId }),
  })
}

export function assignLessonTopics(lessonId, lessonIds) {
  return request(`/lessons/${lessonId}/topics`, {
    method: 'PUT',
    body: JSON.stringify({ lessonIds }),
  })
}

export function syncCourseOrder(courseId) {
  return request(`/courses/${courseId}/sync-order`, {
    method: 'POST',
  })
}

export function distributeCourse(courseId, { rebalance = false } = {}) {
  const query = rebalance ? '?rebalance=true' : ''
  return request(`/courses/${courseId}/distribute${query}`, {
    method: 'POST',
  })
}

// ---------- Регулярное расписание ----------

export function fetchRecurringRules({ studentId } = {}) {
  const suffix = studentId != null ? `?studentId=${encodeURIComponent(studentId)}` : ''
  return request(`/recurring-rules${suffix}`)
}

export function createRecurringRule(payload) {
  return request('/recurring-rules', {
    method: 'POST',
    body: JSON.stringify({
      studentId: payload.studentId,
      courseId: payload.courseId ?? null,
      recurrenceType: payload.recurrenceType || 'WEEKLY',
      intervalValue: payload.intervalValue || 1,
      daysOfWeek: payload.daysOfWeek,
      dayOfWeek: payload.dayOfWeek,
      localTime: payload.localTime,
      timezone: payload.timezone || undefined,
      durationMinutes: payload.durationMinutes,
      startsOn: payload.startsOn,
      endsOn: payload.endsOn || null,
    }),
  })
}

export function createRecurringRulesBatch(rules) {
  return request('/recurring-rules/batch', {
    method: 'POST',
    body: JSON.stringify({
      rules: rules.map((payload) => ({
        studentId: payload.studentId,
        courseId: payload.courseId ?? null,
        recurrenceType: payload.recurrenceType || 'WEEKLY',
        intervalValue: payload.intervalValue || 1,
        daysOfWeek: payload.daysOfWeek,
        dayOfWeek: payload.dayOfWeek,
        localTime: payload.localTime,
        timezone: payload.timezone || undefined,
        durationMinutes: payload.durationMinutes,
        startsOn: payload.startsOn,
        endsOn: payload.endsOn || null,
      })),
    }),
  })
}

export function extendRecurringRule(ruleId) {
  return request(`/recurring-rules/${ruleId}/extend`, {
    method: 'POST',
  })
}

export function deleteRecurringRule(ruleId, { cancelFuture = false } = {}) {
  return request(`/recurring-rules/${ruleId}?cancelFuture=${Boolean(cancelFuture)}`, {
    method: 'DELETE',
  })
}

// ---------- Подготовка к занятиям ----------

export function fetchPreparation(date) {
  const suffix = date ? `?date=${encodeURIComponent(date)}` : ''
  return request(`/preparation${suffix}`)
}

export function updateLessonPreparation(
  lessonId,
  { version, homeworkChecked, materialsReady, linksAttached, homeworkFormulated },
) {
  return request(`/preparation/lessons/${lessonId}`, {
    method: 'PATCH',
    body: JSON.stringify({
      version,
      homeworkChecked,
      materialsReady,
      linksAttached,
      homeworkFormulated,
    }),
  })
}

// ---------- Материалы и квота ----------

export function fetchMaterials() {
  return request('/materials')
}

export function uploadMaterial({ file }) {
  const formData = new FormData()
  formData.append('file', file)
  return request('/materials', {
    method: 'POST',
    body: formData,
  })
}

export function deleteMaterial(materialId) {
  return request(`/materials/${materialId}`, {
    method: 'DELETE',
  })
}

export function attachTemplateMaterial(templateId, materialId) {
  return request(`/templates/${templateId}/materials/${materialId}`, { method: 'POST' })
}

export function detachTemplateMaterial(templateId, materialId) {
  return request(`/templates/${templateId}/materials/${materialId}`, { method: 'DELETE' })
}

export function attachTemplateLessonMaterial(templateId, lessonId, materialId) {
  return request(`/templates/${templateId}/lessons/${lessonId}/materials/${materialId}`, {
    method: 'POST',
  })
}

export function detachTemplateLessonMaterial(templateId, lessonId, materialId) {
  return request(`/templates/${templateId}/lessons/${lessonId}/materials/${materialId}`, {
    method: 'DELETE',
  })
}

export function attachCourseMaterial(courseId, materialId) {
  return request(`/courses/${courseId}/materials/${materialId}`, { method: 'POST' })
}

export function detachCourseMaterial(courseId, materialId) {
  return request(`/courses/${courseId}/materials/${materialId}`, { method: 'DELETE' })
}

export function attachCourseLessonMaterial(courseId, lessonId, materialId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/materials/${materialId}`, {
    method: 'POST',
  })
}

export function detachCourseLessonMaterial(courseId, lessonId, materialId) {
  return request(`/courses/${courseId}/lessons/${lessonId}/materials/${materialId}`, {
    method: 'DELETE',
  })
}

export function getMaterialFileUrl(materialId, download = false) {
  return `${API}/materials/${materialId}/file${download ? '?download=true' : ''}`
}

export async function fetchMaterialBlob(materialId) {
  const token = getStoredAccessToken()
  const headers = token ? { Authorization: `Bearer ${token}` } : {}
  const response = await fetch(getMaterialFileUrl(materialId, false), {
    credentials: 'same-origin',
    headers,
  })
  if (!response.ok) {
    throw await parseErrorResponse(response)
  }
  return response.blob()
}

// ---------- Ссылки ученика и объединённый портал ----------

export function generateStudentShareLink(studentId) {
  return request(`/students/${studentId}/share-link`, { method: 'POST' })
}

export function revokeStudentShareLink(studentId) {
  return request(`/students/${studentId}/share-link`, { method: 'DELETE' })
}

export async function attachToStudentPortal({ tokenOrUrl, portalToken, strictMerge = false }) {
  const existing = portalToken || getStoredPortalToken()
  const headers = existing ? { 'X-Portal-Token': existing } : {}
  const data = await request('/portal/attach', {
    method: 'POST',
    skipAuth: true,
    headers,
    body: JSON.stringify({
      tokenOrUrl,
      portalToken: existing || null,
      strictMerge: Boolean(strictMerge),
    }),
  })
  if (data?.portalToken) {
    setStoredPortalToken(data.portalToken)
  }
  return data
}

export async function fetchStudentPortal({ portalToken, from, to } = {}) {
  const effectiveToken = portalToken || getStoredPortalToken()
  const params = new URLSearchParams()
  if (effectiveToken) params.set('portalToken', effectiveToken)
  if (from) params.set('from', from)
  if (to) params.set('to', to)
  const suffix = params.toString() ? `?${params}` : ''
  const headers = effectiveToken ? { 'X-Portal-Token': effectiveToken } : {}
  const data = await request(`/portal${suffix}`, { skipAuth: true, headers })
  if (data?.portalToken) {
    setStoredPortalToken(data.portalToken)
  }
  return data
}

export async function detachPortalProfile(studentId, { portalToken } = {}) {
  const effectiveToken = portalToken || getStoredPortalToken()
  const query = effectiveToken ? `?portalToken=${encodeURIComponent(effectiveToken)}` : ''
  const headers = effectiveToken ? { 'X-Portal-Token': effectiveToken } : {}
  return request(`/portal/profiles/${studentId}${query}`, {
    method: 'DELETE',
    skipAuth: true,
    headers,
  })
}

export function getPortalMaterialFileUrl(materialId, portalToken, download = false) {
  const effectiveToken = portalToken || getStoredPortalToken()
  const params = new URLSearchParams()
  if (effectiveToken) params.set('portalToken', effectiveToken)
  if (download) params.set('download', 'true')
  const suffix = params.toString() ? `?${params}` : ''
  return `${API}/portal/materials/${materialId}/file${suffix}`
}

export async function fetchPortalMaterialBlob(materialId, portalToken) {
  const response = await fetch(getPortalMaterialFileUrl(materialId, portalToken, false), {
    credentials: 'same-origin',
  })
  if (!response.ok) {
    throw await parseErrorResponse(response)
  }
  return response.blob()
}

// ---------- MCP-доступ ----------

export function fetchMcpTools() {
  return request('/mcp/tools')
}

export function fetchMcpTokens() {
  return request('/mcp/tokens')
}

export function createMcpToken(payload) {
  return request('/mcp/tokens', {
    method: 'POST',
    body: JSON.stringify(payload),
  })
}

export function updateMcpToken(id, payload) {
  return request(`/mcp/tokens/${id}`, {
    method: 'PATCH',
    body: JSON.stringify(payload),
  })
}

export function deleteMcpToken(id) {
  return request(`/mcp/tokens/${id}`, {
    method: 'DELETE',
  })
}
