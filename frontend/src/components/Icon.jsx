/**
 * Набор линейных иконок (24×24, stroke = currentColor).
 *
 * Очевидные действия («Изменить», «Удалить», «Переименовать») показываются
 * значком; подпись живёт в `aria-label` и `title`, поэтому кнопка остаётся
 * доступной для скринридера и подсказки. Новых зависимостей нет.
 */
const PATHS = {
  edit: (
    <>
      <path d="M4 20h4l10.5-10.5a1.8 1.8 0 0 0 0-2.5l-1.5-1.5a1.8 1.8 0 0 0-2.5 0L4 16z" />
      <path d="M13.5 6.5l4 4" />
    </>
  ),
  trash: (
    <>
      <path d="M4 7h16" />
      <path d="M9.5 7V5h5v2" />
      <path d="M6.5 7l.8 12a1.5 1.5 0 0 0 1.5 1.4h6.4a1.5 1.5 0 0 0 1.5-1.4l.8-12" />
      <path d="M10.5 11v6" />
      <path d="M13.5 11v6" />
    </>
  ),
  restore: (
    <>
      <path d="M4 9a8 8 0 1 1-1 7" />
      <path d="M4 4v5h5" />
    </>
  ),
  reset: (
    <>
      <path d="M3.5 12a8.5 8.5 0 1 0 2.6-6.1" />
      <path d="M3.5 4.6v4.7h4.7" />
    </>
  ),
  detach: (
    <>
      <path d="M10.5 13.5l3-3" />
      <path d="M8.5 16.5l-1 1a3.5 3.5 0 0 1-5-5l2-2" />
      <path d="M15.5 7.5l1-1a3.5 3.5 0 0 1 5 5l-2 2" />
    </>
  ),
  unassign: (
    <>
      <rect x="3.5" y="5" width="17" height="15" rx="2.5" />
      <path d="M3.5 10h17" />
      <path d="M8 3v4" />
      <path d="M16 3v4" />
      <path d="M9.5 15h5" />
    </>
  ),
  rename: (
    <>
      <path d="M4 7V5h16v2" />
      <path d="M12 5v14" />
      <path d="M9.5 19h5" />
    </>
  ),
  board: (
    <>
      <rect x="3" y="4" width="18" height="13" rx="2" />
      <path d="M8 21l4-4 4 4" />
      <path d="M7.5 12.5l3.5-3.5 2.5 2.5 3-3.5" />
    </>
  ),
  file: (
    <>
      <path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z" />
      <path d="M14 3v5h5" />
    </>
  ),
  upload: (
    <>
      <path d="M12 16V4" />
      <path d="M7 9l5-5 5 5" />
      <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
    </>
  ),
  repeat: (
    <>
      <path d="M17 2l4 4-4 4" />
      <path d="M3 11V9a4 4 0 0 1 4-4h14" />
      <path d="M7 22l-4-4 4-4" />
      <path d="M21 13v2a4 4 0 0 1-4 4H3" />
    </>
  ),
  swap: (
    <>
      <path d="M7 10l-4-4 4-4" />
      <path d="M3 6h18" />
      <path d="M17 14l4 4-4 4" />
      <path d="M21 18H3" />
    </>
  ),
  copy: (
    <>
      <rect x="9" y="9" width="11" height="11" rx="2" />
      <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1" />
    </>
  ),
}

export default function Icon({ name, size = 16 }) {
  const paths = PATHS[name]
  if (!paths) {
    return null
  }
  return (
    <svg
      className="icon"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      {paths}
    </svg>
  )
}
