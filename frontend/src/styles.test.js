import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

/**
 * Регрессия на переполнение модалки урока длинным текстом.
 *
 * Flex-элемент без `min-width: 0` не сжимается меньше своего содержимого,
 * поэтому длинное слово вылезало за карточку и модалка становилась шире
 * экрана. Тест стережёт правило, а не конкретные значения пикселей.
 */
// process.cwd() — это корень frontend при запуске vitest из package.json.
const css = readFileSync(resolve(process.cwd(), 'src/styles.css'), 'utf8')

function ruleBody(selector) {
  const index = css.indexOf(`${selector} {`)
  if (index === -1) {
    return null
  }
  const end = css.indexOf('}', index)
  return css.slice(index, end)
}

describe('styles.css: перенос текста в модалке урока', () => {
  it('модалка не скроллится по горизонтали', () => {
    const modal = ruleBody('.modal')
    expect(modal).toContain('overflow-x: hidden')
  })

  it('название темы сжимается и переносится', () => {
    const title = ruleBody('.topic-title')
    expect(title).toContain('min-width: 0')
    expect(title).toContain('overflow-wrap: anywhere')
  })

  it('тело темы в выборе тем тоже сжимается', () => {
    const body = ruleBody('.picker-body')
    expect(body).toContain('min-width: 0')
    expect(body).toContain('overflow-wrap: anywhere')
  })

  it('описание темы переносится', () => {
    expect(ruleBody('.curriculum-desc')).toContain('overflow-wrap: anywhere')
  })
})

describe('styles.css: перестановка уроков drag&drop', () => {
  it('drag-handle показывает, что урок можно тащить', () => {
    const handle = ruleBody('.drag-handle')
    expect(handle).toContain('cursor: grab')
    expect(handle).toContain('user-select: none')
  })

  it('вместо подсветки строки рисуется линия вставки в разрыве', () => {
    // Подсветка соседней строки убрана: линия показывает место вставки.
    expect(ruleBody('.curriculum-row-drop-target')).toBeNull()
    expect(ruleBody('.curriculum-drop-line')).toBeNull()
  })

  it('линия вставки — псевдоэлемент строки, не влияющий на раскладку', () => {
    const start = css.indexOf('.curriculum-row::before,')
    expect(start).toBeGreaterThan(-1)
    const block = css.slice(start, css.indexOf('}', start))
    expect(block).toContain('position: absolute')
    expect(block).toContain('pointer-events: none')
    expect(block).toContain('transform: scaleX(0)')
  })

  it('линия затухает к концам и растёт из центра', () => {
    const line = ruleBody('.curriculum-row')
    expect(line).toContain('--drop-line')
    // Градиент: прозрачный край → сплошная середина → прозрачный край.
    expect(line).toMatch(/transparent 0%/)
    expect(line).toMatch(/transparent 100%/)
    expect(line).toContain('var(--accent) 24%')
    expect(line).toContain('var(--accent) 76%')

    const active = ruleBody(
      ".curriculum-row[data-drop-before='true']::before,\n.curriculum-row[data-drop-after='true']::after",
    )
    expect(active).toContain('transform: scaleX(1)')
    expect(active).toContain('opacity: 1')
  })

  it('линия есть и над строкой, и под строкой', () => {
    expect(css).toContain(".curriculum-row[data-drop-before='true']::before {")
    expect(css).toContain(".curriculum-row[data-drop-after='true']::after {")
  })

  it('стили удалённых управлений не возвращаются', () => {
    // Стрелки «выше/ниже» заменены drag&drop, приоритет и статистика календаря удалены.
    expect(ruleBody('.mini-btn')).toBeNull()
    expect(ruleBody('.priority-pill')).toBeNull()
    expect(ruleBody('.stat')).toBeNull()
  })
})

describe('styles.css: событие в календаре не выходит за блок', () => {
  it('контейнер события ограничивает высоту', () => {
    // Селектор составной: .fc-custom-lesson, .fc-custom-slot { ... }
    const start = css.indexOf('.fc-custom-lesson')
    expect(start).toBeGreaterThan(-1)
    const block = css.slice(start, css.indexOf('}', start))
    expect(block).toContain('height: 100%')
    expect(block).toContain('min-height: 0')
    expect(block).toContain('overflow: hidden')
  })

  it('содержимое FullCalendar обрезается по границе события', () => {
    expect(ruleBody('.calendar-shell .fc-event-main')).toContain('overflow: hidden')
  })

  it('имя ученика не вытесняет темы', () => {
    const name = ruleBody('.fc-lesson-name')
    expect(name).toContain('min-width: 0')
    expect(name).toContain('text-overflow: ellipsis')
  })

  it('статус скрывается на коротких событиях', () => {
    expect(css).toContain('@container (max-height: 60px)')
    expect(css).toContain('container-type: size')
  })
})
