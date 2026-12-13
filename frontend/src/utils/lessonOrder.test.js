import { describe, expect, it } from 'vitest'
import { canMoveToGap, gapFromPointer, moveToGap } from './lessonOrder'

function lesson(id, extra = {}) {
  return { id, title: `Урок ${id}`, ...extra }
}

function ids(lessons) {
  return lessons.map((item) => item.id)
}

describe('gapFromPointer: половина строки определяет разрыв', () => {
  // Строка занимает 100..140, середина — 120.
  const rect = { top: 100, height: 40 }

  it('верхняя половина строки — разрыв перед ней', () => {
    expect(gapFromPointer(0, rect, 105)).toBe(0)
    expect(gapFromPointer(2, rect, 110)).toBe(2)
  })

  it('нижняя половина строки — разрыв после неё', () => {
    expect(gapFromPointer(0, rect, 135)).toBe(1)
    expect(gapFromPointer(2, rect, 139)).toBe(3)
  })

  it('ровно по середине — после строки', () => {
    expect(gapFromPointer(1, rect, 120)).toBe(2)
  })

  it('верхняя половина первой строки — начало списка', () => {
    expect(gapFromPointer(0, rect, 101)).toBe(0)
  })

  it('нижняя половина последней строки — конец списка', () => {
    expect(gapFromPointer(4, rect, 139)).toBe(5)
  })

  it('без раскладки (нулевая высота) считаем курсор в нижней половине', () => {
    expect(gapFromPointer(2, { top: 0, height: 0 }, 10)).toBe(3)
    expect(gapFromPointer(2, null, 10)).toBe(3)
    expect(gapFromPointer(2, rect, undefined)).toBe(3)
  })
})

describe('moveToGap: вставка в разрыв', () => {
  const lessons = [lesson(1), lesson(2), lesson(3), lesson(4)]

  it('вставляет в начало списка', () => {
    expect(ids(moveToGap(lessons, 3, 0))).toEqual([3, 1, 2, 4])
  })

  it('вставляет в конец списка', () => {
    expect(ids(moveToGap(lessons, 1, 4))).toEqual([2, 3, 4, 1])
  })

  it('вставляет в середину и сдвигает соседей, а не меняется местами', () => {
    // Разрыв 3 — между 3 и 4: урок 1 встаёт перед 4.
    expect(ids(moveToGap(lessons, 1, 3))).toEqual([2, 3, 1, 4])
    // Разрыв 1 — между 1 и 2: урок 4 встаёт туда.
    expect(ids(moveToGap(lessons, 4, 1))).toEqual([1, 4, 2, 3])
  })

  it('вставка на своё место ничего не меняет', () => {
    expect(moveToGap(lessons, 2, 1)).toBeNull()
    expect(moveToGap(lessons, 2, 2)).toBeNull()
  })

  it('исходный список не мутирует', () => {
    moveToGap(lessons, 1, 3)
    expect(ids(lessons)).toEqual([1, 2, 3, 4])
  })

  it('неизвестные id и разрывы вне списка не ломают порядок', () => {
    expect(moveToGap(lessons, 99, 1)).toBeNull()
    expect(moveToGap(lessons, 1, -1)).toBeNull()
    expect(moveToGap(lessons, 1, 5)).toBeNull()
    expect(canMoveToGap(lessons, 1, 1.5)).toBe(false)
  })
})

describe('moveToGap: пройденный урок — фиксированный разделитель', () => {
  // 2 — пройденный урок между сегментами [1] и [3, 4].
  const lessons = [lesson(1), lesson(2, { completed: true }), lesson(3), lesson(4)]
  const blockedIds = [2]

  it('вставка внутри сегмента допустима', () => {
    expect(ids(moveToGap(lessons, 3, 4, { blockedIds }))).toEqual([1, 2, 4, 3])
    expect(ids(moveToGap(lessons, 4, 2, { blockedIds }))).toEqual([1, 2, 4, 3])
  })

  it('через пройденный урок тащить нельзя — в том числе в разрыв сразу за ним', () => {
    expect(moveToGap(lessons, 1, 2, { blockedIds })).toBeNull()
    expect(moveToGap(lessons, 1, 3, { blockedIds })).toBeNull()
    expect(moveToGap(lessons, 1, 4, { blockedIds })).toBeNull()
    expect(moveToGap(lessons, 4, 1, { blockedIds })).toBeNull()
  })

  it('пройденный урок нельзя перетаскивать', () => {
    expect(canMoveToGap(lessons, 2, 0, { blockedIds })).toBe(false)
    expect(canMoveToGap(lessons, 2, 4, { blockedIds })).toBe(false)
  })
})

describe('moveToGap: скрытые уроки остаются на своих позициях', () => {
  // 2 скрыт в UI, поэтому видимые уроки стоят в слотах 0, 2, 3.
  const lessons = [lesson(1), lesson(2, { removedFromTemplate: true }), lesson(3), lesson(4)]
  const hiddenIds = [2]

  it('скрытый урок сохраняет свой индекс', () => {
    expect(ids(moveToGap(lessons, 4, 0, { hiddenIds }))).toEqual([4, 2, 1, 3])
    expect(ids(moveToGap(lessons, 1, 3, { hiddenIds }))).toEqual([3, 2, 4, 1])
  })

  it('скрытый урок нельзя ни тащить, ни пересекать', () => {
    expect(canMoveToGap(lessons, 2, 0, { hiddenIds })).toBe(false)
    // Вставка перед скрытым и после него идёт через него — запрещено.
    expect(moveToGap(lessons, 1, 1, { hiddenIds })).toBeNull()
  })

  it('разрывы считаются по видимому списку, а не по индексам полного', () => {
    // Видимые: [1, 3, 4]. Разрыв 2 — между 3 и 4.
    expect(ids(moveToGap(lessons, 1, 2, { hiddenIds }))).toEqual([3, 2, 1, 4])
  })

  it('скрытый урок остаётся на месте и внутри сегмента с пройденным уроком', () => {
    // 3 скрыт, 2 — пройденный разделитель. Видимые: [1, 4, 5, 6].
    const mixed = [
      lesson(1),
      lesson(3, { removedFromTemplate: true }),
      lesson(4),
      lesson(2, { completed: true }),
      lesson(5),
      lesson(6),
    ]
    const options = { blockedIds: [2], hiddenIds: [3] }

    expect(ids(moveToGap(mixed, 1, 2, options))).toEqual([4, 3, 1, 2, 5, 6])
    expect(ids(moveToGap(mixed, 6, 3, options))).toEqual([1, 3, 4, 2, 6, 5])
    // 5 и 1 в разных сегментах — вставка запрещена.
    expect(moveToGap(mixed, 5, 0, options)).toBeNull()
    expect(moveToGap(mixed, 5, 1, options)).toBeNull()
  })
})
