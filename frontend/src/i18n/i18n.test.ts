import { describe, expect, it } from 'vitest'
import kg from './kg.json'
import ru from './ru.json'

type Tree = { [key: string]: string | Tree }

function flat(tree: Tree, prefix = ''): Record<string, string> {
  return Object.entries(tree).reduce<Record<string, string>>((out, [key, value]) => {
    const path = prefix + key
    return typeof value === 'string' ? { ...out, [path]: value } : { ...out, ...flat(value, path + '.') }
  }, {})
}

const ruKeys = flat(ru as Tree)
const kgKeys = flat(kg as Tree)
// у кыргызского нет форм «несколько/много»: i18next берёт one/other, русские _few/_many ему не нужны
const russianPluralOnly = (key: string) => /_(few|many)$/.test(key)
const vars = (text: string) => [...text.matchAll(/\{\{\s*(\w+)\s*\}\}/g)].map((m) => m[1]).sort().join(',')

/** KG + RU полностью (ТЗ §3, AT-17): новый текст без перевода не попадёт в main незамеченным. */
describe('переводы KG/RU', () => {
  it('у каждого русского текста есть кыргызский', () => {
    expect(Object.keys(ruKeys).filter((key) => !russianPluralOnly(key) && !(key in kgKeys))).toEqual([])
  })

  it('в KG нет лишних ключей и пустых значений', () => {
    expect(Object.keys(kgKeys).filter((key) => !(key in ruKeys))).toEqual([])
    expect(Object.entries(kgKeys).filter(([, value]) => !value.trim()).map(([key]) => key)).toEqual([])
  })

  it('в KG нет заглушек «⚠ русский текст»: KG — основной язык гостя', () => {
    expect(Object.keys(kgKeys).filter((key) => kgKeys[key].includes('⚠') && !ruKeys[key]?.includes('⚠'))).toEqual([])
  })

  it('подстановки {{…}} в KG те же, что в RU', () => {
    expect(Object.keys(kgKeys).filter((key) => vars(kgKeys[key]) !== vars(ruKeys[key]))).toEqual([])
  })
})
