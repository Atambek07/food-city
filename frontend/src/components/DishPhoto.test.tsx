import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import '../i18n'
import { fireEvent } from '@testing-library/react'
import { DishHero, DishThumb, photoSrc } from './DishPhoto'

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

describe('DishThumb', () => {
  it('у фото-примера берёт лёгкую миниатюру, а если её нет — полное фото', () => {
    render(<DishThumb url="/files/dishes/sample-12.webp" />)
    const img = document.querySelector('img')!
    expect(img.getAttribute('src')).toBe('/core/files/dishes/sample-12-t.webp')
    fireEvent.error(img)
    expect(img.getAttribute('src')).toBe('/core/files/dishes/sample-12.webp')
  })

  it('у настоящего фото просит уменьшенную копию, а если ошибка — полное фото', () => {
    render(<DishThumb url="/files/dishes/2f1c.jpg" />)
    const img = document.querySelector('img')!
    expect(img.getAttribute('src')).toBe('/core/files/dishes/2f1c.jpg?size=small')
    fireEvent.error(img)
    expect(img.getAttribute('src')).toBe('/core/files/dishes/2f1c.jpg')
  })

  it('внешнее фото показывает как есть', () => {
    render(<DishThumb url="https://cdn.example/x.jpg" />)
    expect(document.querySelector('img')!.getAttribute('src')).toBe('https://cdn.example/x.jpg')
  })
})
