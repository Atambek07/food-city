import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { Dialog } from './Dialog'

function Harness() {
  const [open, setOpen] = useState(false)
  return (
    <>
      <button type="button" onClick={() => setOpen(true)}>открыть</button>
      {open && (
        <Dialog title="Окно" onClose={() => setOpen(false)} error={new Error('409: уже оплачен')}>
          <button type="button">первая</button>
          <button type="button">последняя</button>
        </Dialog>
      )}
    </>
  )
}

describe('Dialog', () => {
  it('фокус внутрь, Tab по кругу, ошибка внутри, Esc возвращает фокус на кнопку', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.click(screen.getByRole('button', { name: 'открыть' }))
    expect(screen.getByRole('button', { name: 'первая' })).toHaveFocus()
    expect(screen.getByRole('dialog')).toContainElement(screen.getByRole('alert'))
    await user.tab()
    expect(screen.getByRole('button', { name: 'последняя' })).toHaveFocus()
    await user.tab()
    expect(screen.getByRole('button', { name: 'первая' })).toHaveFocus()
    await user.tab({ shift: true })
    expect(screen.getByRole('button', { name: 'последняя' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'открыть' })).toHaveFocus()
  })

  it('новый onClose на каждом рендере не сбрасывает фокус', () => {
    const { rerender } = render(<Dialog title="x" onClose={vi.fn()}><input aria-label="a" /><input aria-label="b" /></Dialog>)
    screen.getByLabelText('b').focus()
    rerender(<Dialog title="x" onClose={vi.fn()}><input aria-label="a" /><input aria-label="b" /></Dialog>)
    expect(screen.getByLabelText('b')).toHaveFocus()
  })
})
