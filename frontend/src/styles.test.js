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
const css = readFileSync(resolve(process.cwd(), 'src/styles.css'), 'utf8').replace(/\r\n/g, '\n')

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

  it('место вставки — щель-заглушка, а не подсветка строки и не линия', () => {
    // Подсветка соседней строки и псевдоэлементы-линии убраны.
    expect(ruleBody('.curriculum-row-drop-target')).toBeNull()
    expect(ruleBody('.curriculum-drop-line')).toBeNull()
    expect(css).not.toContain('--drop-line')
    expect(css).not.toContain("data-drop-before")
    expect(css).not.toContain("data-drop-after")
  })

  it('щель-заглушка занимает место в потоке и видна', () => {
    const slot = ruleBody('.curriculum-slot')
    expect(slot).toContain('height: 46px')
    expect(slot).toContain('border: 2px dashed')
    expect(slot).toContain('pointer-events: none')
    // Никакого абсолютного позиционирования: щель раздвигает строки.
    expect(slot).not.toContain('position: absolute')
  })

  it('свой «призрак» перетаскивания уведён за пределы экрана', () => {
    const ghost = ruleBody('.drag-ghost')
    expect(ghost).toContain('position: fixed')
    expect(ghost).toContain('top: -1000px')
  })

  it('панель режима порядка оформлена', () => {
    expect(ruleBody('.order-mode-bar')).toContain('display: flex')
    expect(ruleBody('.order-mode-hint')).not.toBeNull()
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

  it('имя ученика занимает первую строку и не вылезает за карточку', () => {
    const name = ruleBody('.fc-lesson-name')
    expect(name).toContain('min-width: 0')
    expect(name).toContain('white-space: nowrap')
    expect(name).toContain('text-overflow: ellipsis')
  })

  it('на коротких событиях темы прячутся, имя остаётся', () => {
    expect(css).toContain('container-type: size')
    expect(css).toContain('@container (max-height: 26px)')
  })

  it('темы обрезаются по целым строкам, а не посреди букв', () => {
    // Первое вхождение .fc-lesson-text — внутри @container, базовое правило ниже.
    const start = css.indexOf('.fc-lesson-text {\n  flex:')
    expect(start).toBeGreaterThan(-1)
    const topics = css.slice(start, css.indexOf('}', start))
    expect(topics).toContain('max-height: 12px')
    expect(topics).toContain('line-height: 1.2')
    expect(topics).toContain('overflow: hidden')
    expect(css).toContain('@container (min-height: 40px)')
  })

  it('головной строки со временем и статусом больше нет', () => {
    expect(ruleBody('.fc-lesson-head')).toBeNull()
    expect(ruleBody('.fc-lesson-state')).toBeNull()
    expect(ruleBody('.fc-lesson-repeat')).toBeNull()
  })
})

describe('styles.css: MCP-доступ', () => {
  it('длинный токен и пример конфигурации переносятся, а не вылезают за карточку', () => {
    expect(ruleBody('.mcp-token-value')).toContain('overflow-wrap: anywhere')
    expect(ruleBody('.mcp-config-snippet')).toContain('overflow-wrap: anywhere')
    expect(ruleBody('.mcp-tool-desc')).toContain('overflow-wrap: anywhere')
  })
})
