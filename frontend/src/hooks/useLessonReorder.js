import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  canMoveToGap,
  gapFromSnapshot,
  moveToGap,
  orderChanged,
  snapshotRowMidpoints,
} from '../utils/lessonOrder'

/**
 * Режим изменения порядка уроков: drag&drop за ручку ⠿, локальный черновик
 * и явные «Сохранить» / «Сбросить» / «Отмена».
 *
 * Почему так:
 * - id перетаскиваемого урока живёт в `ref`, а не в state: `dragover` может
 *   прийти раньше, чем React закоммитит state после `dragstart`, и тогда
 *   обработчик отменял drag — перетаскивание работало «через раз»;
 * - перетаскивание только в режиме изменения: вне его ручки нет и строки
 *   не `draggable`;
 * - разрыв под курсором считается по снимку геометрии строк, снятому на
 *   `dragstart`: щель-заглушка сдвигает строки, и «живые» координаты давали
 *   бы дрожание на границе строк;
 * - на сервер ничего не уходит до нажатия «Сохранить».
 *
 * @param lessons   полный список уроков (как на сервере)
 * @param hiddenIds id уроков, скрытых в UI (остаются на своих индексах)
 * @param blockedIds id уроков-разделителей (их нельзя двигать и пересекать)
 * @param scopeKey  ключ области (id шаблона/курса): смена сбрасывает режим
 * @param onSave    async (orderedLessonIds) => boolean — true, если сохранилось
 */
export function useLessonReorder({ lessons, hiddenIds = [], blockedIds = [], scopeKey, onSave }) {
  const [editing, setEditing] = useState(false)
  const [draft, setDraft] = useState(null)
  const [draggingId, setDraggingId] = useState(null)
  const [dropGap, setDropGap] = useState(null)
  const [savingOrder, setSavingOrder] = useState(false)

  const draggingIdRef = useRef(null)
  const midpointsRef = useRef(null)
  const scrollRef = useRef(0)
  const ghostRef = useRef(null)

  const resetDrag = useCallback(() => {
    draggingIdRef.current = null
    midpointsRef.current = null
    setDraggingId(null)
    setDropGap(null)
  }, [])

  // Смена шаблона/курса — выходим из режима без сохранения.
  useEffect(() => {
    setEditing(false)
    setDraft(null)
    resetDrag()
  }, [scopeKey, resetDrag])

  const orderedLessons = editing && draft ? draft : lessons
  const hidden = useMemo(() => new Set(hiddenIds), [hiddenIds])
  const visibleLessons = useMemo(
    () => orderedLessons.filter((lesson) => !hidden.has(lesson.id)),
    [orderedLessons, hidden],
  )
  const changed = orderChanged(lessons, draft)

  const startEditing = useCallback(() => {
    setDraft([...lessons])
    setEditing(true)
    resetDrag()
  }, [lessons, resetDrag])

  const resetDraft = useCallback(() => {
    setDraft([...lessons])
    resetDrag()
  }, [lessons, resetDrag])

  const cancelEditing = useCallback(() => {
    setEditing(false)
    setDraft(null)
    resetDrag()
  }, [resetDrag])

  const saveOrder = useCallback(async () => {
    if (!draft) {
      return
    }
    setSavingOrder(true)
    try {
      const saved = await onSave(draft.map((lesson) => lesson.id))
      if (saved !== false) {
        setEditing(false)
        setDraft(null)
        resetDrag()
      }
    } finally {
      setSavingOrder(false)
    }
  }, [draft, onSave, resetDrag])

  const gapAt = useCallback((clientY) => {
    if (!midpointsRef.current) {
      return null
    }
    const delta = window.scrollY - scrollRef.current
    return gapFromSnapshot(midpointsRef.current, clientY + delta)
  }, [])

  const handleDragStart = useCallback(
    (event, lessonId) => {
      if (!editing) {
        return
      }
      const list = event.currentTarget.closest('.curriculum-list')
      const rows = list ? [...list.querySelectorAll('[data-lesson-row]')] : []
      midpointsRef.current =
        rows.length > 0
          ? snapshotRowMidpoints(rows.map((row) => row.getBoundingClientRect()))
          : null
      scrollRef.current = window.scrollY
      draggingIdRef.current = lessonId
      setDraggingId(lessonId)
      setDropGap(null)
      event.dataTransfer.effectAllowed = 'move'
      event.dataTransfer.setData('text/plain', String(lessonId))

      // Свой компактный «призрак»: системный снимок строки перекрывал бы
      // список и щель. Смещаем призрак влево-вверх от курсора.
      const ghost = ghostRef.current
      if (ghost && typeof event.dataTransfer.setDragImage === 'function') {
        const lesson = lessons.find((item) => item.id === lessonId)
        ghost.textContent = lesson ? lesson.title : ''
        const width = ghost.offsetWidth || 160
        event.dataTransfer.setDragImage(ghost, width + 16, 10)
      }
    },
    [editing, lessons],
  )

  const handleDragOver = useCallback(
    (event) => {
      const draggedId = draggingIdRef.current
      if (draggedId == null) {
        return
      }
      // drop разрешаем в любом месте списка: иначе курсор «запрета» над
      // собственным местом урока выглядел как сломанное перетаскивание.
      // Щель показываем только там, где вставка что-то меняет.
      event.preventDefault()
      event.dataTransfer.dropEffect = 'move'
      const gap = gapAt(event.clientY)
      const valid = gap != null && canMoveToGap(orderedLessons, draggedId, gap, { blockedIds, hiddenIds })
      setDropGap(valid ? gap : null)
    },
    [blockedIds, gapAt, hiddenIds, orderedLessons],
  )

  const handleDrop = useCallback(
    (event) => {
      const draggedId = draggingIdRef.current
      if (draggedId == null) {
        return
      }
      const gap = gapAt(event.clientY)
      resetDrag()
      if (gap == null || !draft) {
        return
      }
      const next = moveToGap(draft, draggedId, gap, { blockedIds, hiddenIds })
      if (next) {
        setDraft(next)
      }
    },
    [blockedIds, draft, gapAt, hiddenIds, resetDrag],
  )

  const handleDragEnd = useCallback(() => {
    resetDrag()
  }, [resetDrag])

  return {
    editing,
    orderedLessons,
    visibleLessons,
    draggingId,
    dropGap,
    changed,
    savingOrder,
    ghostRef,
    startEditing,
    resetDraft,
    cancelEditing,
    saveOrder,
    handleDragStart,
    handleDragOver,
    handleDrop,
    handleDragEnd,
  }
}
