import { useCallback, useEffect, useState } from 'react'
import AppHeader from '../components/AppHeader'
import Icon from '../components/Icon'
import {
  createMcpToken,
  deleteMcpToken,
  fetchMcpTokens,
  fetchMcpTools,
  updateMcpToken,
} from '../api/client'

const PERMISSION_GROUPS = [
  { key: 'READ', title: 'Чтение', hint: 'Просмотр расписания, учеников, курсов и материалов. Без доступа к ссылкам на кабинеты.' },
  { key: 'WRITE', title: 'Запись', hint: 'Создание и обычное редактирование занятий, учеников, курсов и материалов.' },
  { key: 'DANGEROUS', title: 'Опасные действия', hint: 'Удаление, отмена и завершение занятий, сброс правок и доступ к ссылкам на кабинеты учеников.' },
]

function groupTools(tools, group) {
  return tools.filter((tool) => tool.group === group).map((tool) => tool.name)
}

function groupState(names, allowed) {
  const count = names.filter((name) => allowed.includes(name)).length
  if (count === 0) return 'none'
  return count === names.length ? 'all' : 'partial'
}

function toggleGroup(names, allowed) {
  if (groupState(names, allowed) === 'all') return allowed.filter((name) => !names.includes(name))
  return [...new Set([...allowed, ...names])]
}

function formatMoment(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function configSnippet(token) {
  return JSON.stringify(
    {
      mcpServers: {
        'infsys-tutor': {
          url: new URL('/mcp', window.location.origin).href,
          headers: { Authorization: `Bearer ${token}` },
        },
      },
    },
    null,
    2,
  )
}

function PermissionPicker({ tools, selected, onChange, disabled }) {
  return (
    <ul className="mcp-tool-list" aria-label="Права доступа">
      {PERMISSION_GROUPS.map((group) => {
        const names = groupTools(tools, group.key)
        const state = groupState(names, selected)
        return (
          <li key={group.key}>
            <label className="mcp-tool-item">
              <input
                type="checkbox"
                ref={(input) => { if (input) input.indeterminate = state === 'partial' }}
                checked={state === 'all'}
                onChange={() => onChange(toggleGroup(names, selected))}
                disabled={disabled || names.length === 0}
                aria-label={group.title}
              />
              <span className="mcp-tool-body">
                <strong>{group.title}</strong>
                <span className="mcp-tool-desc">{group.hint}</span>
                {state === 'partial' && (
                  <span className="mcp-tool-desc">Разрешена часть действий. Включите группу, чтобы разрешить все.</span>
                )}
              </span>
            </label>
          </li>
        )
      })}
    </ul>
  )
}

function PermissionBadges({ tools, allowed }) {
  if (allowed.length === 0) return <span className="empty-note">Нет разрешений</span>
  return PERMISSION_GROUPS.map((group) => {
    const state = groupState(groupTools(tools, group.key), allowed)
    if (state === 'none') return null
    return <span key={group.key} className="meta-chip">{group.title}{state === 'partial' ? ' (частично)' : ''}</span>
  })
}

export default function McpPage() {
  const [tools, setTools] = useState([])
  const [catalogReady, setCatalogReady] = useState(false)
  const [tokens, setTokens] = useState([])
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [name, setName] = useState('')
  const [selectedTools, setSelectedTools] = useState([])
  const [createdToken, setCreatedToken] = useState(null)
  const [editingId, setEditingId] = useState(null)
  const [editName, setEditName] = useState('')
  const [editTools, setEditTools] = useState([])
  const [confirm, setConfirm] = useState(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const [toolsResponse, tokensResponse] = await Promise.all([fetchMcpTools(), fetchMcpTokens()])
      const loadedTools = toolsResponse.tools || []
      setTools(loadedTools)
      setTokens(tokensResponse.tokens || [])
      setSelectedTools(groupTools(loadedTools, 'READ'))
      setCatalogReady(true)
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  const copyValue = async (value, message) => {
    try {
      if (!navigator.clipboard?.writeText) {
        throw new Error('clipboard unavailable')
      }
      await navigator.clipboard.writeText(value)
      setError('')
      setNotice(message)
    } catch {
      setError('Не удалось скопировать в буфер обмена')
    }
  }

  const handleCreate = async (event) => {
    event.preventDefault()
    setError('')
    setNotice('')
    if (!name.trim()) {
      setError('Укажите название токена')
      return
    }
    setSaving(true)
    try {
      const created = await createMcpToken({ name: name.trim(), allowedTools: selectedTools })
      setCreatedToken(created)
      setName('')
      setSelectedTools(groupTools(tools, 'READ'))
      const refreshed = await fetchMcpTokens()
      setTokens(refreshed.tokens || [])
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSaving(false)
    }
  }

  const startEdit = (token) => {
    setEditingId(token.id)
    setEditName(token.name)
    setEditTools([...token.allowedTools])
    setConfirm(null)
    setError('')
    setNotice('')
  }

  const handleSaveEdit = async (event, tokenId) => {
    event.preventDefault()
    setError('')
    setNotice('')
    if (!editName.trim()) {
      setError('Укажите название токена')
      return
    }
    setSaving(true)
    try {
      const updated = await updateMcpToken(tokenId, {
        name: editName.trim(),
        allowedTools: editTools,
      })
      setTokens((current) => current.map((token) => (token.id === tokenId ? updated : token)))
      setEditingId(null)
      setNotice('Токен обновлён')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSaving(false)
    }
  }

  const handleRevoke = async (tokenId) => {
    setSaving(true)
    setError('')
    setNotice('')
    try {
      const updated = await updateMcpToken(tokenId, { revoked: true })
      setTokens((current) => current.map((token) => (token.id === tokenId ? updated : token)))
      setConfirm(null)
      setNotice('Токен отозван — доступ по нему закрыт')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSaving(false)
    }
  }

  const handleDelete = async (tokenId) => {
    setSaving(true)
    setError('')
    setNotice('')
    try {
      await deleteMcpToken(tokenId)
      setTokens((current) => current.filter((token) => token.id !== tokenId))
      setConfirm(null)
      setNotice('Токен удалён')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="app">
      <AppHeader />

      <main className="page-container">
        <div className="page-header-row">
          <div>
            <h1>MCP-доступ</h1>
            <p className="page-lead">
              Подключите внешний AI-клиент (Claude Desktop, Cursor и др.) к органайзеру. Доступ выдаётся
              bearer-токеном и не зависит от браузера; токен бессрочный — отзывайте его вручную.
            </p>
          </div>
        </div>

        {error && <p className="alert">{error}</p>}
        {notice && <p className="interval-preview">{notice}</p>}

        {createdToken && (
          <section className="card mcp-created" aria-label="Созданный токен">
            <h2>Токен создан</h2>
            <p className="card-hint">
              Скопируйте значение сейчас: после скрытия этого блока токен больше нигде не показывается.
            </p>
            <div className="mcp-token-line">
              <code className="mcp-token-value">{createdToken.token}</code>
              <button
                type="button"
                className="primary-button"
                onClick={() => copyValue(createdToken.token, 'Токен скопирован')}
              >
                Скопировать
              </button>
            </div>
            <div className="stack-sm">
              <span className="card-hint">Пример настройки клиента:</span>
              <pre className="mcp-config-snippet">{configSnippet(createdToken.token)}</pre>
              <div className="modal-actions">
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => copyValue(configSnippet(createdToken.token), 'Конфигурация скопирована')}
                >
                  Скопировать конфиг
                </button>
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => setCreatedToken(null)}
                >
                  Скрыть
                </button>
              </div>
            </div>
          </section>
        )}

        <section className="card">
          <h2>Новый токен</h2>
          <p className="card-hint">
            Выберите группы прав для токена. По умолчанию включено только чтение.
          </p>
          <form className="stack-md" onSubmit={handleCreate}>
            <label className="field">
              <span>Название токена</span>
              <input
                type="text"
                placeholder="Например, Claude Desktop — ноутбук"
                value={name}
                onChange={(event) => setName(event.target.value)}
                disabled={saving || loading}
              />
            </label>
            <PermissionPicker
              tools={tools}
              selected={selectedTools}
              onChange={setSelectedTools}
              disabled={saving || loading}
            />
            <div className="modal-actions">
              <button type="submit" className="primary-button" disabled={saving || loading || !catalogReady}>
                {saving ? 'Сохраняю…' : 'Создать токен'}
              </button>
            </div>
          </form>
        </section>

        <section className="card">
          <h2>Мои токены</h2>
          <p className="card-hint">
            Токен действует, пока не отозван. Отзыв закрывает доступ сразу, даже если клиент уже
            подключён.
          </p>
          {loading ? (
            <p className="empty-note">Загрузка…</p>
          ) : tokens.length === 0 ? (
            <p className="empty-note">Токенов пока нет — создайте первый в разделе выше.</p>
          ) : (
            <ul className="mcp-tokens-list">
              {tokens.map((token) => {
                const isEditing = editingId === token.id
                const confirming = confirm?.id === token.id ? confirm.kind : null
                return (
                  <li
                    key={token.id}
                    className={token.revoked ? 'mcp-token-card mcp-token-card-revoked' : 'mcp-token-card'}
                  >
                    {isEditing ? (
                      <form className="stack-sm" onSubmit={(event) => handleSaveEdit(event, token.id)}>
                        <label className="field">
                          <span>Название токена</span>
                          <input
                            type="text"
                            value={editName}
                            onChange={(event) => setEditName(event.target.value)}
                            disabled={saving}
                          />
                        </label>
                        <PermissionPicker
                          tools={tools}
                          selected={editTools}
                          onChange={setEditTools}
                          disabled={saving}
                        />
                        <div className="modal-actions">
                          <button
                            type="button"
                            className="ghost-button"
                            onClick={() => setEditingId(null)}
                            disabled={saving}
                          >
                            Отмена
                          </button>
                          <button type="submit" className="primary-button" disabled={saving}>
                            Сохранить
                          </button>
                        </div>
                      </form>
                    ) : (
                      <>
                        <div className="mcp-token-head">
                          <div className="mcp-token-title">
                            <strong>{token.name}</strong>
                            {token.revoked ? (
                              <span className="status-badge badge-cancelled">Отозван</span>
                            ) : (
                              <span className="status">Активен</span>
                            )}
                          </div>
                          <div className="mcp-token-actions">
                            {!token.revoked && (
                              <>
                                <button
                                  type="button"
                                  className="icon-button"
                                  onClick={() => startEdit(token)}
                                  disabled={saving}
                                  aria-label="Изменить токен"
                                  title="Изменить токен"
                                >
                                  <Icon name="edit" />
                                </button>
                                {confirming === 'revoke' ? (
                                  <span className="mcp-inline-confirm">
                                    Отозвать токен?
                                    <button
                                      type="button"
                                      className="danger-ghost-button"
                                      onClick={() => handleRevoke(token.id)}
                                      disabled={saving}
                                    >
                                      Отозвать
                                    </button>
                                    <button
                                      type="button"
                                      className="ghost-button"
                                      onClick={() => setConfirm(null)}
                                      disabled={saving}
                                    >
                                      Отмена
                                    </button>
                                  </span>
                                ) : (
                                  <button
                                    type="button"
                                    className="danger-ghost-button"
                                    onClick={() => setConfirm({ id: token.id, kind: 'revoke' })}
                                    disabled={saving}
                                  >
                                    Отозвать
                                  </button>
                                )}
                              </>
                            )}
                            {token.revoked &&
                              (confirming === 'delete' ? (
                                <span className="mcp-inline-confirm">
                                  Удалить токен?
                                  <button
                                    type="button"
                                    className="danger-ghost-button"
                                    onClick={() => handleDelete(token.id)}
                                    disabled={saving}
                                  >
                                    Удалить
                                  </button>
                                  <button
                                    type="button"
                                    className="ghost-button"
                                    onClick={() => setConfirm(null)}
                                    disabled={saving}
                                  >
                                    Отмена
                                  </button>
                                </span>
                              ) : (
                                <button
                                  type="button"
                                  className="icon-button icon-button-danger"
                                  onClick={() => setConfirm({ id: token.id, kind: 'delete' })}
                                  disabled={saving}
                                  aria-label="Удалить токен"
                                  title="Удалить токен"
                                >
                                  <Icon name="trash" />
                                </button>
                              ))}
                          </div>
                        </div>

                        <div className="mcp-token-meta">
                          <span>
                            Префикс: <code className="mcp-token-prefix">{token.tokenPrefix}…</code>
                          </span>
                          <span>Создан: {formatMoment(token.createdAt)}</span>
                          <span>
                            {token.lastUsedAt
                              ? `Последний вызов: ${formatMoment(token.lastUsedAt)}`
                              : 'Ещё не использовался'}
                          </span>
                        </div>

                        <div className="mcp-token-tools">
                          <PermissionBadges tools={tools} allowed={token.allowedTools} />
                        </div>
                      </>
                    )}
                  </li>
                )
              })}
            </ul>
          )}
        </section>
      </main>
    </div>
  )
}
