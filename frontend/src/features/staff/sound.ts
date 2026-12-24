import { useEffect, useState } from 'react'

let ctx: AudioContext | null = null

function audio(): AudioContext | null {
  try {
    ctx ??= new AudioContext()
    return ctx
  } catch (e) {
    console.warn('Звук недоступен', e)
    return null
  }
}

/** Браузер даёт играть звук только после жеста пользователя: до этого AudioContext не `running`. */
export function audioRunning(): boolean {
  return audio()?.state === 'running'
}

/** Разбудить звук жестом пользователя. */
export function unlockAudio(): Promise<boolean> {
  const context = audio()
  if (!context) return Promise.resolve(false)
  return context.resume().then(
    () => context.state === 'running',
    () => false,
  )
}

/** Короткий сигнал через WebAudio (файл не нужен) и вибрация на телефоне. */
export function beep(): void {
  const context = audio()
  if (context) {
    void context.resume()
    const osc = context.createOscillator()
    const gain = context.createGain()
    osc.frequency.value = 880
    gain.gain.value = 0.25
    osc.connect(gain).connect(context.destination)
    osc.start()
    osc.stop(context.currentTime + 0.35)
  }
  navigator.vibrate?.(200)
}

function read(key: string): boolean {
  try {
    return localStorage.getItem(key) === 'on'
  } catch {
    return false // приватный режим — звук по умолчанию выключен
  }
}

/**
 * Звук вкл/выкл, запоминается на устройстве. После перезагрузки сохранённое «вкл» ещё не звучит (нет жеста):
 * `locked` = true, пока первое касание экрана (или кнопка баннера) не разбудит звук.
 */
export function useSound(storageKey: string): [boolean, (on: boolean) => void, boolean, () => void] {
  const [on, setOn] = useState(() => read(storageKey))
  const [locked, setLocked] = useState(() => on && !audioRunning())
  const unlock = () => void unlockAudio().then((ok) => ok && setLocked(false))

  useEffect(() => {
    if (!locked) return
    window.addEventListener('pointerdown', unlock, { once: true })
    return () => window.removeEventListener('pointerdown', unlock)
  })

  return [
    on,
    (next) => {
      setOn(next)
      setLocked(false)
      if (next) beep()
      try {
        localStorage.setItem(storageKey, next ? 'on' : 'off')
      } catch {
        // не сохранили — выбор живёт до перезагрузки
      }
    },
    locked,
    unlock,
  ]
}
