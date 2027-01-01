import { describe, expect, it } from 'vitest'
import { decimalInput, splitEqually, toCents } from './money'

describe('деньги на клиенте', () => {
  it('поровну — вверх до тыйына: после всех долей стол закрыт, а не должен 0.01', () => {
    expect(splitEqually('1000.00', 3)).toBe('333.34')
    expect(toCents(splitEqually('1000.00', 3)) * 3).toBeGreaterThanOrEqual(toCents('1000.00'))
    expect(splitEqually('350.00', 3)).toBe('116.67')
    expect(splitEqually('900.00', 3)).toBe('300.00')
  })

  it('запятая с русской раскладки телефона — точка', () => {
    expect(decimalInput('1500,50')).toBe('1500.50')
    expect(decimalInput('1500.50')).toBe('1500.50')
  })
})
