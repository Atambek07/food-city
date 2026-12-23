import { describe, expect, it } from 'vitest'
import i18n from '../i18n'
import { ApiError } from './client'
import { problemText } from './problem'

const t = i18n.getFixedT('ru')

describe('problemText', () => {
  it('detail сервера показывается как есть', () => {
    expect(problemText(new ApiError({ type: '/problems/conflict', title: 'Conflict', status: 409, detail: 'Кухня уже приняла заказ' }), t)).toBe('Кухня уже приняла заказ')
  })

  it('без detail — ошибки полей', () => {
    const e = new ApiError({ type: '/problems/validation', title: 'Bad Request', status: 400, errors: [{ field: 'phone', message: 'Телефон +996XXXXXXXXX' }, { field: 'items[0]', message: 'Нет в наличии' }] })
    expect(problemText(e, t)).toBe('Телефон +996XXXXXXXXX. Нет в наличии')
  })

  it('без detail и полей — текст по статусу, не английский title', () => {
    expect(problemText(new ApiError({ type: 'about:blank', title: 'Not Found', status: 404 }), t)).toBe(t('problem.notFound'))
    expect(problemText(new ApiError({ type: 'about:blank', title: 'Bad Gateway', status: 502 }), t)).toBe(t('problem.server'))
    expect(problemText(new ApiError({ type: 'about:blank', title: 'I am a teapot', status: 418 }), t)).toBe(t('problem.unknown'))
  })

  it('нет сети и прочие ошибки', () => {
    expect(problemText(new TypeError('Failed to fetch'), t)).toBe(t('problem.network'))
    expect(problemText(new Error('x'), t)).toBe(t('problem.unknown'))
  })
})
