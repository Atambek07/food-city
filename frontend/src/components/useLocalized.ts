import { useTranslation } from 'react-i18next'

/** Текст на текущем языке из LocalizedText {kg, ru}; пустой kg → ru. */
export function useLocalized() {
  const { i18n } = useTranslation()
  return (text: { kg: string; ru: string } | null | undefined): string =>
    !text ? '' : i18n.language === 'kg' && text.kg ? text.kg : text.ru
}
