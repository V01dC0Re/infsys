/**
 * Перестановка уроков по полному списку.
 *
 * Backend принимает `lessonIds` полным списком всех уроков (включая скрытые в UI
 * архивные уроки шаблона и уроки «удалён из шаблона»), поэтому переставлять
 * нужно по полному массиву: иначе позиции скрытых уроков разъедутся.
 *
 * `blockedIds` — уроки, которые нельзя ни двигать, ни пересекать: пройденный
 * урок служит фиксированным разделителем, перестановка допустима только внутри
 * непрерывной группы непройденных уроков.
 * `hiddenIds` — уроки, скрытые в UI: они остаются на своих индексах, а видимые
 * уроки переставляются между собой в тех же слотах полного списка.
 */

function indexOfLesson(lessons, id) {
  return lessons.findIndex((lesson) => lesson.id === id)
}

export function canReorder(fullLessons, draggedId, targetId, { blockedIds = [], hiddenIds = [] } = {}) {
  if (draggedId == null || targetId == null || draggedId === targetId) {
    return false
  }
  const from = indexOfLesson(fullLessons, draggedId)
  const to = indexOfLesson(fullLessons, targetId)
  if (from < 0 || to < 0) {
    return false
  }
  const blocked = new Set(blockedIds)
  const hidden = new Set(hiddenIds)
  if (blocked.has(draggedId) || blocked.has(targetId)) {
    return false
  }
  if (hidden.has(draggedId) || hidden.has(targetId)) {
    return false
  }
  const low = Math.min(from, to)
  const high = Math.max(from, to)
  for (let index = low + 1; index < high; index += 1) {
    if (blocked.has(fullLessons[index].id)) {
      return false
    }
  }
  return true
}

/**
 * Возвращает новый полный порядок уроков или null, если перестановка запрещена.
 * Перетаскиваемый урок встаёт на место цели; остальные сдвигаются.
 */
export function moveWithinFullOrder(fullLessons, draggedId, targetId, options = {}) {
  const { hiddenIds = [] } = options
  if (!canReorder(fullLessons, draggedId, targetId, options)) {
    return null
  }
  const hidden = new Set(hiddenIds)
  const visibleSlots = []
  const visibleLessons = []
  fullLessons.forEach((lesson, index) => {
    if (!hidden.has(lesson.id)) {
      visibleSlots.push(index)
      visibleLessons.push(lesson)
    }
  })

  const from = indexOfLesson(visibleLessons, draggedId)
  const to = indexOfLesson(visibleLessons, targetId)
  const reordered = [...visibleLessons]
  const [moved] = reordered.splice(from, 1)
  reordered.splice(to, 0, moved)

  const next = [...fullLessons]
  visibleSlots.forEach((slot, index) => {
    next[slot] = reordered[index]
  })
  return next
}
