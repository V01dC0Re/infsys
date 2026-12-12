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
