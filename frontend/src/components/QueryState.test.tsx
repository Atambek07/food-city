import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { ApiError } from '../api/client'
import { QueryState } from './QueryState'

describe('QueryState', () => {
  it('404: вместо бесполезного «Повторить» — ссылка на главную', () => {
    render(<MemoryRouter><QueryState isLoading={false} error={new ApiError({ type: 'about:blank', status: 404, title: 'Not Found' })} onRetry={vi.fn()} /></MemoryRouter>)
    expect(screen.getByRole('link', { name: 'На главную' })).toHaveAttribute('href', '/')
    expect(screen.queryByRole('button', { name: 'Повторить' })).not.toBeInTheDocument()
  })

  it('другая ошибка: кнопка «Повторить»', () => {
    render(<MemoryRouter><QueryState isLoading={false} error={new ApiError({ type: 'about:blank', status: 503, title: 'Unavailable' })} onRetry={vi.fn()} /></MemoryRouter>)
    expect(screen.getByRole('button', { name: 'Повторить' })).toBeInTheDocument()
  })
})
