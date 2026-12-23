import type { InputHTMLAttributes, ReactNode } from 'react'

/** Поле формы с подписью (label оборачивает input — связь для скринридера без id). */
export function TextField({ label, value, onChange, ...rest }: { label: string; value: string | number; onChange: (v: string) => void } & Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'>) {
  return (
    <label className="font-medium">{label}
      <input value={value} onChange={(e) => onChange(e.target.value)} className="field mt-1" {...rest} />
    </label>
  )
}

export function CheckField({ label, checked, onChange }: { label: string; checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <label className="flex min-h-11 items-center gap-2 font-medium">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} className="h-5 w-5" />
      {label}
    </label>
  )
}

export function SelectField({ label, value, onChange, required, children }: { label: string; value: string | number; onChange: (v: string) => void; required?: boolean; children: ReactNode }) {
  return (
    <label className="font-medium">{label}
      <select value={value} onChange={(e) => onChange(e.target.value)} required={required} className="field mt-1">{children}</select>
    </label>
  )
}
