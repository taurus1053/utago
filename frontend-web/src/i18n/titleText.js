import { useTranslation } from 'react-i18next'

// 칭호 이름/카테고리/단위는 서버(TitleCatalog)가 한국어로 내려준다. 코드(code)·카테고리
// 키는 언어와 무관한 고정값이라서, 화면에서는 이 키로 titles 네임스페이스의 번역을 찾아
// 쓴다. 번역이 없는 새 칭호가 추가되면 서버가 준 한국어 원문을 그대로 보여준다.
export function useTitleText() {
  const { t } = useTranslation('titles')
  return {
    name: (code, fallback) => (code ? t(`names.${code}`, { defaultValue: fallback ?? '' }) : fallback ?? ''),
    category: (category, fallback) =>
      category ? t(`categories.${category}`, { defaultValue: fallback ?? '' }) : fallback ?? '',
    unit: (unit) => (unit ? t(`units.${unit}`, { defaultValue: unit }) : ''),
  }
}
