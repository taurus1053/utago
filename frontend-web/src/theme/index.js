import { useCallback, useSyncExternalStore } from 'react'

// 화면 테마(라이트/다크). 선택은 localStorage에 저장하고, 저장된 게 없으면 OS 설정
// (prefers-color-scheme)을 따른다. <html data-theme="dark|light">에 반영하면
// styles/dark.css가 색을 덮어쓴다. 첫 화면이 깜빡이지 않도록 index.html의 인라인
// 스크립트가 같은 규칙으로 먼저 data-theme을 설정해둔다(키 이름을 맞춰둘 것).
export const THEME_STORAGE_KEY = 'utago_theme'

function readSaved() {
  try {
    const v = localStorage.getItem(THEME_STORAGE_KEY)
    return v === 'dark' || v === 'light' ? v : null
  } catch {
    return null
  }
}

function systemTheme() {
  return typeof window !== 'undefined' && window.matchMedia?.('(prefers-color-scheme: dark)').matches
    ? 'dark'
    : 'light'
}

let current = readSaved() ?? systemTheme()
const listeners = new Set()

function apply(theme) {
  if (typeof document !== 'undefined') document.documentElement.dataset.theme = theme
}
apply(current)

function emit() {
  listeners.forEach((l) => l())
}

export function setTheme(theme) {
  if (theme !== 'dark' && theme !== 'light') return
  current = theme
  try {
    localStorage.setItem(THEME_STORAGE_KEY, theme)
  } catch {
    // 저장을 못 해도 이번 방문 동안은 적용된다
  }
  apply(theme)
  emit()
}

// 사용자가 직접 고른 적이 없으면 OS 테마가 바뀔 때 같이 따라간다.
if (typeof window !== 'undefined' && window.matchMedia) {
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => {
    if (readSaved()) return
    current = systemTheme()
    apply(current)
    emit()
  })
}

function subscribe(cb) {
  listeners.add(cb)
  return () => listeners.delete(cb)
}

export function useTheme() {
  const theme = useSyncExternalStore(subscribe, () => current)
  const toggle = useCallback(() => setTheme(current === 'dark' ? 'light' : 'dark'), [])
  return [theme, toggle]
}
