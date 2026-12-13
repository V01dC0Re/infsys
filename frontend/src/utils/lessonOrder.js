/**
 * Перестановка уроков вставкой в разрыв между уроками.
 *
 * Урок не «меняется местами» с соседом: при перетаскивании подсвечивается
 * разрыв (линия между строками), и урок встаёт ровно в него, остальные
 * сдвигаются. Разрыв нумеруется по видимому списку: `0` — перед первым
 * уроком, `visible.length` — после последнего.
 *
 * Backend принимает `lessonIds` полным списком всех уроков (включая скрытые
 * в UI архивные уроки шаблона и уроки «удалён из шаблона»), поэтому результат
 * считается по полному массиву: скрытые уроки остаются на своих индексах,
 * а видимые переставляются в тех же слотах.
 *
 * `blockedIds` — уроки, которые нельзя ни двигать, ни пересекать: пройденный
 * урок служит фиксированным разделителем, вставка допустима только внутри
 * непрерывной группы непройденных уроков.
 */

function splitVisible(fullLessons, hiddenIds) {
  const hidden = new Set(hiddenIds)
  const slots = []
  const visible = []
  fullLessons.forEach((lesson, index) => {
    if (!hidden.has(lesson.id)) {
      slots.push(index)
      visible.push(lesson)
    }
  })
  return { slots, visible }
}

/**
 * Разрыв под курсором по строке с видимым индексом `index`: верхняя половина
 * строки — разрыв перед ней, нижняя — после. Поэтому верхняя половина первой
 * строки даёт начало списка, а нижняя половина последней — его конец.
 * `rect` — результат `getBoundingClientRect` этой строки.
 */
export function gapFromPointer(index, rect, clientY) {
  if (typeof clientY !== 'number' || Number.isNaN(clientY) || !rect || !(rect.height > 0)) {
    // Без раскладки (например, в тестах) считаем, что курсор в нижней половине.
    return index + 1
  }
  return clientY < rect.top + rect.height / 2 ? index : index + 1
}

/**
 * Допустима ли вставка `draggedId` в разрыв `gapIndex` видимого списка.
 * `false`, если урок нельзя тащить, разрыв за пределами списка, вставка
 * ничего не меняет или на пути стоит пройденный урок.
 */
export function canMoveToGap(fullLessons, draggedId, gapIndex, { blockedIds = [], hiddenIds = [] } = {}) {
  if (draggedId == null || gapIndex == null) {
    return false
  }
  const blocked = new Set(blockedIds)
  if (blocked.has(draggedId)) {
    return false
  }
  const { visible } = splitVisible(fullLessons, hiddenIds)
  const from = visible.findIndex((lesson) => lesson.id === draggedId)
  if (from < 0) {
    return false
  }
  if (!Number.isInteger(gapIndex) || gapIndex < 0 || gapIndex > visible.length) {
    return false
  }
  // Вставка сразу до или сразу после себя порядок не меняет.
  if (gapIndex === from || gapIndex === from + 1) {
    return false
  }
  const start = Math.min(from, gapIndex)
  const end = Math.max(from, gapIndex)
  for (let index = start; index < end; index += 1) {
    if (index !== from && blocked.has(visible[index].id)) {
      return false
    }
  }
  return true
}

/**
 * Новый полный порядок уроков или null, если вставка запрещена.
 * Скрытые уроки остаются на своих индексах полного массива.
 */
export function moveToGap(fullLessons, draggedId, gapIndex, options = {}) {
  if (!canMoveToGap(fullLessons, draggedId, gapIndex, options)) {
    return null
  }
  const { slots, visible } = splitVisible(fullLessons, options.hiddenIds)
  const from = visible.findIndex((lesson) => lesson.id === draggedId)
  const reordered = [...visible]
  const [moved] = reordered.splice(from, 1)
  // После извлечения элемента разрыв сдвигается на единицу.
  reordered.splice(gapIndex > from ? gapIndex - 1 : gapIndex, 0, moved)

  const next = [...fullLessons]
  slots.forEach((slot, index) => {
    next[slot] = reordered[index]
  })
  return next
}
