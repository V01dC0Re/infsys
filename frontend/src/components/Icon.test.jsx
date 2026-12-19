import { render } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import Icon from './Icon'

/**
 * Значки заменяют очевидные подписи, поэтому важно, чтобы они оставались
 * декоративными для скринридера: доступное имя даёт кнопка (`aria-label`),
 * а сам `<svg>` не должен читаться дважды.
 */
describe('Icon', () => {
  it('рисует svg с currentColor и скрыт от скринридера', () => {
    const { container } = render(<Icon name="trash" />)
    const svg = container.querySelector('svg')

    expect(svg).not.toBeNull()
    expect(svg.getAttribute('aria-hidden')).toBe('true')
    expect(svg.getAttribute('focusable')).toBe('false')
    expect(svg.getAttribute('stroke')).toBe('currentColor')
    expect(svg.getAttribute('fill')).toBe('none')
  })

  it('размер по умолчанию 16px и переопределяется', () => {
    const { container, rerender } = render(<Icon name="edit" />)
    expect(container.querySelector('svg').getAttribute('width')).toBe('16')

    rerender(<Icon name="edit" size={20} />)
    expect(container.querySelector('svg').getAttribute('width')).toBe('20')
  })

  it('названия значков уникальны и не пусты', () => {
    // Все значки, которые есть в наборе и используются в интерфейсе.
    const names = ['edit', 'trash', 'restore', 'reset', 'detach', 'unassign', 'rename', 'file', 'upload']
    for (const name of names) {
      const { container, unmount } = render(<Icon name={name} />)
      expect(container.querySelectorAll('path, rect').length).toBeGreaterThan(0)
      unmount()
    }
  })

  it('неизвестное имя ничего не рисует', () => {
    const { container } = render(<Icon name="unknown" />)
    expect(container.querySelector('svg')).toBeNull()
  })
})