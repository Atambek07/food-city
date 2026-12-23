import { describe, expect, it } from 'vitest'
import { screen } from '@testing-library/react'
import { renderWithProviders } from '../../test/staff'
import i18n from '../../i18n'
import { PrivacyPage } from './PrivacyPage'

describe('PrivacyPage', () => {
  it('заглушка с пометкой ⚠ про юриста, на обоих языках', async () => {
    renderWithProviders(<PrivacyPage />)
    expect(screen.getByRole('heading', { level: 1, name: 'Политика конфиденциальности' })).toBeInTheDocument()
    expect(screen.getByRole('note')).toHaveTextContent('⚠ Текст согласует юрист заведения')
    await i18n.changeLanguage('kg')
    expect(await screen.findByRole('heading', { level: 1, name: 'Купуялуулук саясаты' })).toBeInTheDocument()
    await i18n.changeLanguage('ru')
  })
})
