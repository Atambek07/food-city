import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import '../i18n'
import { DishHero, photoSrc } from './DishPhoto'

describe('DishHero', () => {
  it('подписывает фото-пример, чтобы гость не принял его за снимок блюда', () => {
    render(<DishHero url="/files/dishes/sample-12.webp" />)
    expect(screen.getByText('Фото для примера, не снимок этого блюда')).toBeInTheDocument()
    expect(document.querySelector('img')!.getAttribute('src')).toBe('/core/files/dishes/sample-12.webp')
  })

  it('у настоящего фото подписи нет', () => {
    render(<DishHero url="/files/dishes/2f1c.jpg" />)
    expect(screen.queryByText(/Фото для примера/)).not.toBeInTheDocument()
  })

  it('без фото ничего не рисует', () => {
    const { container } = render(<DishHero url={null} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('внешний адрес не трогает', () => {
    expect(photoSrc('https://cdn.example/x.jpg')).toBe('https://cdn.example/x.jpg')
  })
})
