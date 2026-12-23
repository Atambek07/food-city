import { useState } from 'react'

let ctx: AudioContext | null = null

/**
 * Короткий сигнал через WebAudio (файл не нужен). Браузер разрешает звук только после жеста пользователя,
 * поэтому звук включается кнопкой — она же «будит» AudioContext.
 */
export function beep(): void {
  try {
    ctx ??= new AudioContext()
    void ctx.resume()
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.frequency.value = 880
    gain.gain.value = 0.25
    osc.connect(gain).connect(ctx.destination)
    osc.start()
    osc.stop(ctx.currentTime + 0.35)
  } catch (e) {
    console.warn('Звук недоступен', e)
  }
  navigator.vibrate?.(200)
}

/** Звук вкл/выкл, запоминается на устройстве. */
export function useSound(storageKey: string): [boolean, (on: boolean) => void] {
  const [on, setOn] = useState(() => {
    try {
      return localStorage.getItem(storageKey) === 'on'
    } catch {
      return false // приватный режим — звук по умолчанию выключен
    }
  })
  return [
    on,
    (next) => {
      setOn(next)
      if (next) beep()
      try {
        localStorage.setItem(storageKey, next ? 'on' : 'off')
      } catch {
        // не сохранили — выбор живёт до перезагрузки
      }
    },
  ]
}
