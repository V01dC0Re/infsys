import { describe, expect, it } from 'vitest'
import { canReorder, moveWithinFullOrder } from './lessonOrder'

function lesson(id, extra = {}) {
  return { id, title: `Урок ${id}`, ...extra }
}

function ids(lessons) {
  return lessons.map((item) => item.id)
}

describe('moveWithinFullOrder: перестановка внутри сегмента', () => {
  const lessons = [lesson(1), lesson(2), lesson(3), lesson(4)]

  it('двигает урок вниз на место цели', () => {
    expect(ids(moveWithinFullOrder(lessons, 1, 3))).toEqual([2, 3, 1, 4])
  })

  it('двигает урок вверх на место цели', () => {
    expect(ids(moveWithinFullOrder(lessons, 4, 2))).toEqual([1, 4, 2, 3])
  })

  it('исходный список не мутирует', () => {
    moveWithinFullOrder(lessons, 1, 3)
    expect(ids(lessons)).toEqual([1, 2, 3, 4])
  })

  it('перестановка на себя запрещена', () => {
    expect(moveWithinFullOrder(lessons, 2, 2)).toBeNull()
  })

  it('неизвестные id не ломают порядок', () => {
    expect(moveWithinFullOrder(lessons, 99, 1)).toBeNull()
    expect(moveWithinFullOrder(lessons, 1, 99)).toBeNull()
  })
})

describe('moveWithinFullOrder: пройденный урок — фиксированный разделитель', () => {
  // 2 — пройденный урок между двумя сегментами [1] и [3, 4].
  const lessons = [lesson(1), lesson(2, { completed: true }), lesson(3), lesson(4)]
  const blockedIds = [2]

  it('перестановка внутри сегмента после разделителя допустима', () => {
    expect(ids(moveWithinFullOrder(lessons, 3, 4, { blockedIds }))).toEqual([1, 2, 4, 3])
  })

  it('тащить сквозь пройденный урок нельзя', () => {
    expect(canReorder(lessons, 1, 3, { blockedIds })).toBe(false)
    expect(moveWithinFullOrder(lessons, 1, 3, { blockedIds })).toBeNull()
    expect(moveWithinFullOrder(lessons, 4, 1, { blockedIds })).toBeNull()
  })

  it('пройденный урок нельзя перетаскивать', () => {
    expect(canReorder(lessons, 2, 1, { blockedIds })).toBe(false)
    expect(canReorder(lessons, 1, 2, { blockedIds })).toBe(false)
  })
})

describe('moveWithinFullOrder: скрытые уроки остаются на местах', () => {
  // 2 скрыт в UI, поэтому видимые уроки переставляются в слотах 0, 2, 3.
  const lessons = [lesson(1), lesson(2, { removedFromTemplate: true }), lesson(3), lesson(4)]
  const hiddenIds = [2]

  it('скрытый урок сохраняет свой индекс', () => {
    expect(ids(moveWithinFullOrder(lessons, 4, 1, { hiddenIds }))).toEqual([4, 2, 1, 3])
    expect(ids(moveWithinFullOrder(lessons, 1, 4, { hiddenIds }))).toEqual([3, 2, 4, 1])
  })

  it('скрытый урок нельзя ни тащить, ни ронять на него', () => {
    expect(canReorder(lessons, 2, 1, { hiddenIds })).toBe(false)
    expect(canReorder(lessons, 1, 2, { hiddenIds })).toBe(false)
  })

  it('видимые уроки переставляются между собой, даже если скрытый стоит между ними', () => {
    expect(canReorder(lessons, 1, 3, { hiddenIds })).toBe(true)
  })

  it('скрытый урок остаётся на месте и внутри сегмента с пройденным уроком', () => {
    // 3 скрыт, 2 — пройденный разделитель.
    const mixed = [
      lesson(1),
      lesson(3, { removedFromTemplate: true }),
      lesson(4),
      lesson(2, { completed: true }),
      lesson(5),
      lesson(6),
    ]
    const options = { blockedIds: [2], hiddenIds: [3] }

    expect(ids(moveWithinFullOrder(mixed, 1, 4, options))).toEqual([4, 3, 1, 2, 5, 6])
    expect(ids(moveWithinFullOrder(mixed, 6, 5, options))).toEqual([1, 3, 4, 2, 6, 5])
    // 5 и 1 в разных сегментах — перестановка запрещена.
    expect(moveWithinFullOrder(mixed, 5, 1, options)).toBeNull()
  })
})
