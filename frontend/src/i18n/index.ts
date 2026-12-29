import i18n from 'i18next'
import { initReactI18next } from 'react-i18next'
import kg from './kg.json'
import ru from './ru.json'

export type Lang = 'kg' | 'ru'
const STORAGE_KEY = 'fc-lang'

/** Выбранный язык, иначе язык браузера (ky → kg), иначе ru. */
export function initialLang(): Lang {
  try {
    const saved = localStorage.getItem(STORAGE_KEY)
    if (saved === 'kg' || saved === 'ru') return saved
  } catch {
    // localStorage недоступен (приватный режим) — берём язык браузера
  }
  return navigator.language.toLowerCase().startsWith('ky') ? 'kg' : 'ru'
}

export function setLang(lang: Lang): void {
  void i18n.changeLanguage(lang)
  try {
    localStorage.setItem(STORAGE_KEY, lang)
  } catch {
    // не сохранили — язык просто не запомнится
  }
}

void i18n.use(initReactI18next).init({
  resources: { kg: { translation: kg }, ru: { translation: ru } },
  lng: initialLang(),
  fallbackLng: 'ru',
  interpolation: { escapeValue: false },
})

// <html lang> по языку интерфейса (BCP 47: кыргызский — ky): скринридер читает KG кыргызским голосом, переносы и поиск — тоже
const syncHtmlLang = (lng: string) => { document.documentElement.lang = lng === 'kg' ? 'ky' : 'ru' }
syncHtmlLang(i18n.language)
i18n.on('languageChanged', syncHtmlLang)

export default i18n
