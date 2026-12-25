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

const MCP_URL = 'http://localhost:8080/mcp'

const TOOL_GROUPS = [
  {
    key: 'READ',
    title: 'Чтение',
    hint: 'Просмотр данных, скачивание файлов и получение действующих ссылок учеников. Выдавайте доступ только доверенным клиентам.',
  },
  {
    key: 'WRITE',
    title: 'Запись',
    hint: 'Изменение расписания, учебных планов, материалов и доступа учеников.',
  },
]

function readToolNames(tools) {
  return tools.filter((tool) => tool.group === 'READ').map((tool) => tool.name)
}

function toggleName(list, name) {
  return list.includes(name) ? list.filter((item) => item !== name) : [...list, name]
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
          url: MCP_URL,
          headers: { Authorization: `Bearer ${token}` },
        },
      },
    },
    null,
    2,
  )
}

function ToolPicker({ tools, selected, onToggle, onPreset, disabled }) {
  return (
    <div className="stack-sm">
      <div className="mcp-presets">
        <span className="card-hint">Пресеты:</span>
        <button
          type="button"
          className="ghost-button"
          onClick={() => onPreset('READ')}
          disabled={disabled}
        >
          Только чтение
        </button>
        <button
          type="button"
          className="ghost-button"
          onClick={() => onPreset('ALL')}
          disabled={disabled}
        >
          Полный доступ
        </button>
        <span className="mcp-selected-count">
          Выбрано: {selected.length} из {tools.length}
        </span>
      </div>

      <div className="mcp-tool-groups">
        {TOOL_GROUPS.map((group) => {
          const items = tools.filter((tool) => tool.group === group.key)
          if (items.length === 0) return null
          return (
            <div key={group.key} className="mcp-tool-group">
              <h3>{group.title}</h3>
              <p className="card-hint">{group.hint}</p>
              <ul className="mcp-tool-list">
                {items.map((tool) => (
                  <li key={tool.name}>
                    <label className="mcp-tool-item">
                      <input
                        type="checkbox"
                        checked={selected.includes(tool.name)}
                        onChange={() => onToggle(tool.name)}
                        disabled={disabled}
                      />
                      <span className="mcp-tool-body">
                        <span className="mcp-tool-title">
                          <strong>{tool.title}</strong>
                          <code className="mcp-tool-name">
                            {tool.action ? `${tool.toolName} · ${tool.action}` : tool.name}
                          </code>
                        </span>
                        <span className="mcp-tool-desc">{tool.description}</span>
                      </span>
                    </label>
                  </li>
                ))}
              </ul>
            </div>
          )
        })}
      </div>
    </div>
  )
}

export default function McpPage() {
  const [tools, setTools] = useState([])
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

  const toolTitles = tools.reduce((map, tool) => {
    map[tool.name] = tool.title
    return map
  }, {})

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const [toolsResponse, tokensResponse] = await Promise.all([fetchMcpTools(), fetchMcpTokens()])
      const loadedTools = toolsResponse.tools || []
      setTools(loadedTools)
      setTokens(tokensResponse.tokens || [])
      setSelectedTools((current) => (current.length > 0 ? current : readToolNames(loadedTools)))
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    load()
  }, [load])

  const applyPreset = (kind, setList) => {
    setList(kind === 'READ' ? readToolNames(tools) : tools.map((tool) => tool.name))
  }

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
      setSelectedTools(readToolNames(tools))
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
            Укажите имя и отметьте разрешённые действия. Один инструмент может объединять несколько действий,
            но каждое разрешается отдельно. По умолчанию выбраны только действия чтения.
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
            <ToolPicker
              tools={tools}
              selected={selectedTools}
              onToggle={(toolName) => setSelectedTools((current) => toggleName(current, toolName))}
              onPreset={(kind) => applyPreset(kind, setSelectedTools)}
              disabled={saving || loading}
            />
            <div className="modal-actions">
              <button type="submit" className="primary-button" disabled={saving || loading}>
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
                        <ToolPicker
                          tools={tools}
                          selected={editTools}
                          onToggle={(toolName) =>
                            setEditTools((current) => toggleName(current, toolName))
                          }
                          onPreset={(kind) => applyPreset(kind, setEditTools)}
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
                          {token.allowedTools.length === 0 ? (
                            <span className="empty-note">
                              Инструменты не выбраны — токен ничего не может.
                            </span>
                          ) : (
                            token.allowedTools.map((toolName) => (
                              <span key={toolName} className="meta-chip" title={toolName}>
                                {toolTitles[toolName] || toolName}
                              </span>
                            ))
                          )}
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
