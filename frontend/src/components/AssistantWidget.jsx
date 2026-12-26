import { useEffect, useRef, useState } from 'react'
import { sendAssistantMessage } from '../api/client'
import { useAuth } from '../context/AuthContext'
import { browserTimeZone } from '../utils/dateTime'
import Icon from './Icon'

const CONFIG_STORAGE_KEY = 'infsys_assistant_config'
const HISTORY_STORAGE_PREFIX = 'infsys_assistant_history_'
const MAX_STORED_MESSAGES = 50

const QUICK_PROMPTS = [
  'Какие уроки сегодня?',
  'Свободные окна завтра на 60 мин',
  'Список моих учеников',
]

const PARAM_LABELS = {
  lessonId: 'ID занятия',
  studentId: 'ID ученика',
  courseId: 'ID курса',
  templateId: 'ID шаблона',
  materialId: 'ID материала',
  ruleId: 'ID правила',
  version: 'Версия',
  cancelFuture: 'Отменить будущие занятия',
  confirmCompleted: 'Удалить пройденный урок',
}

function readJson(key, fallback) {
  try {
    const raw = window.localStorage.getItem(key)
    if (!raw) return fallback
    return JSON.parse(raw)
  } catch {
    return fallback
  }
}

function writeJson(key, value) {
  try {
    window.localStorage.setItem(key, JSON.stringify(value))
  } catch {
    // localStorage может быть недоступен в приватном режиме
  }
}

function removeKey(key) {
  try {
    window.localStorage.removeItem(key)
  } catch {
    // ignore
  }
}

function loadConfig() {
  const saved = readJson(CONFIG_STORAGE_KEY, null)
  return {
    baseUrl: typeof saved?.baseUrl === 'string' ? saved.baseUrl : '',
    apiKey: typeof saved?.apiKey === 'string' ? saved.apiKey : '',
    model: typeof saved?.model === 'string' ? saved.model : '',
  }
}

function isConfigured(config) {
  return Boolean(config?.baseUrl?.trim() && config?.model?.trim())
}

function loadHistory(userId) {
  if (!userId) return []
  const saved = readJson(`${HISTORY_STORAGE_PREFIX}${userId}`, [])
  if (!Array.isArray(saved)) return []
  return saved.filter(
    (msg) => msg && (msg.role === 'user' || msg.role === 'assistant') && typeof msg.content === 'string',
  )
}

function formatParamValue(value) {
  if (typeof value === 'boolean') return value ? 'Да' : 'Нет'
  if (Array.isArray(value)) return value.join(', ')
  if (value && typeof value === 'object') return JSON.stringify(value)
  return String(value ?? '')
}

function notifyDataChanged() {
  window.dispatchEvent(new CustomEvent('infsys:data-changed'))
}

function toApiHistory(messages) {
  return messages
    .filter((msg) => (msg.role === 'user' || msg.role === 'assistant') && msg.content.trim())
    .slice(-40)
    .map((msg) => ({ role: msg.role, content: msg.content }))
}

export default function AssistantWidget() {
  const { user } = useAuth()
  const userId = user?.id ?? null

  const [open, setOpen] = useState(false)
  const [config, setConfig] = useState(loadConfig)
  const [showSettings, setShowSettings] = useState(() => !isConfigured(loadConfig()))

  const [draftBaseUrl, setDraftBaseUrl] = useState(config.baseUrl)
  const [draftApiKey, setDraftApiKey] = useState(config.apiKey)
  const [draftModel, setDraftModel] = useState(config.model)
  const [showApiKey, setShowApiKey] = useState(false)
  const [settingsError, setSettingsError] = useState('')

  const [messages, setMessages] = useState(() => loadHistory(userId))
  const [input, setInput] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState('')
  const [pendingAction, setPendingAction] = useState(null)

  const messagesEndRef = useRef(null)

  useEffect(() => {
    setMessages(loadHistory(userId))
    setPendingAction(null)
    setError('')
  }, [userId])

  useEffect(() => {
    if (!userId) return
    writeJson(`${HISTORY_STORAGE_PREFIX}${userId}`, messages.slice(-MAX_STORED_MESSAGES))
  }, [userId, messages])

  useEffect(() => {
    if (open && !showSettings) {
      messagesEndRef.current?.scrollIntoView?.({ behavior: 'smooth' })
    }
  }, [open, showSettings, messages, pendingAction, sending])

  useEffect(() => {
    if (!open) return undefined
    const handleKey = (event) => {
      if (event.key === 'Escape') {
        setOpen(false)
      }
    }
    window.addEventListener('keydown', handleKey)
    return () => window.removeEventListener('keydown', handleKey)
  }, [open])

  const openSettings = () => {
    setDraftBaseUrl(config.baseUrl)
    setDraftApiKey(config.apiKey)
    setDraftModel(config.model)
    setSettingsError('')
    setShowSettings(true)
  }

  const handleSaveSettings = (event) => {
    event.preventDefault()
    const baseUrl = draftBaseUrl.trim()
    const apiKey = draftApiKey.trim()
    const model = draftModel.trim()

    if (!baseUrl) {
      setSettingsError('Укажите Base URL провайдера.')
      return
    }
    if (!/^https?:\/\/.+/i.test(baseUrl)) {
      setSettingsError('Base URL должен начинаться с http:// или https://')
      return
    }
    if (!model) {
      setSettingsError('Укажите название модели.')
      return
    }

    const next = { baseUrl, apiKey, model }
    setConfig(next)
    writeJson(CONFIG_STORAGE_KEY, next)
    setSettingsError('')
    setError('')
    setShowSettings(false)
  }

  const handleClearKey = () => {
    const next = { ...config, apiKey: '' }
    setConfig(next)
    setDraftApiKey('')
    writeJson(CONFIG_STORAGE_KEY, next)
  }

  const handleClearChat = () => {
    setMessages([])
    setPendingAction(null)
    setError('')
    if (userId) {
      removeKey(`${HISTORY_STORAGE_PREFIX}${userId}`)
    }
  }

  const sendText = async (rawText) => {
    const text = rawText.trim()
    if (!text || sending || pendingAction) return
    if (!isConfigured(config)) {
      openSettings()
      return
    }

    const userMsg = { id: `u-${Date.now()}`, role: 'user', content: text }
    const nextMessages = [...messages, userMsg]
    setMessages(nextMessages)
    setInput('')
    setError('')
    setSending(true)

    try {
      const response = await sendAssistantMessage({
        messages: toApiHistory(nextMessages),
        timezone: browserTimeZone(),
        llmConfig: config,
      })
      if (response?.dataChanged) {
        notifyDataChanged()
      }
      if (response?.pendingAction) {
        if (response.toolEvents?.length) {
          setMessages((prev) => [
            ...prev,
            {
              id: `a-prep-${Date.now()}`,
              role: 'assistant',
              content: 'Нужно ваше подтверждение перед выполнением действия.',
              toolEvents: response.toolEvents,
            },
          ])
        }
        setPendingAction(response.pendingAction)
      } else {
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: 'assistant',
            content: response?.reply || 'Готово.',
            toolEvents: response?.toolEvents || [],
          },
        ])
      }
    } catch (requestError) {
      setError(requestError.message || 'Не удалось связаться с помощником.')
    } finally {
      setSending(false)
    }
  }

  const handleDecision = async (approved) => {
    if (!pendingAction || sending) return
    const currentPending = pendingAction
    setSending(true)
    setError('')

    try {
      const response = await sendAssistantMessage({
        messages: [],
        timezone: browserTimeZone(),
        llmConfig: config,
        pendingDecision: {
          toolCallId: currentPending.toolCallId,
          name: currentPending.name,
          arguments: currentPending.arguments,
          approved,
          continuationMessages: currentPending.continuationMessages,
          remainingToolCalls: currentPending.remainingToolCalls || [],
        },
      })
      setPendingAction(null)
      if (response?.dataChanged) {
        notifyDataChanged()
      }
      if (response?.pendingAction) {
        if (response.toolEvents?.length) {
          setMessages((prev) => [
            ...prev,
            {
              id: `a-step-${Date.now()}`,
              role: 'assistant',
              content: 'Выполнено. Подтвердите следующее действие.',
              toolEvents: response.toolEvents,
            },
          ])
        }
        setPendingAction(response.pendingAction)
      } else {
        setMessages((prev) => [
          ...prev,
          {
            id: `a-${Date.now()}`,
            role: 'assistant',
            content: response?.reply || (approved ? 'Готово.' : 'Действие отменено.'),
            toolEvents: response?.toolEvents || [],
          },
        ])
      }
    } catch (requestError) {
      setError(requestError.message || 'Не удалось выполнить подтверждённое действие.')
    } finally {
      setSending(false)
    }
  }

  const handleSubmit = (event) => {
    event.preventDefault()
    sendText(input)
  }

  const handleTextareaKeyDown = (event) => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault()
      sendText(input)
    }
  }

  const pendingParams = pendingAction?.arguments
    ? Object.entries(pendingAction.arguments).filter(([key]) => key !== 'confirm')
    : []

  return (
    <div className="assistant-root">
      {!open && (
        <button
          type="button"
          className="assistant-fab"
          onClick={() => setOpen(true)}
          aria-label="Открыть помощника"
          title="Помощник"
        >
          <Icon name="chat" size={18} />
          <span>Помощник</span>
        </button>
      )}

      {open && (
        <div
          className="assistant-drawer"
          role="dialog"
          aria-label="Помощник"
        >
          <header className="assistant-header">
            <div className="assistant-header-title">
              <strong>Помощник</strong>
              {isConfigured(config) && (
                <span className="assistant-model-badge" title={config.baseUrl}>
                  {config.model}
                </span>
              )}
            </div>
            <div className="assistant-header-actions">
              <button
                type="button"
                className={`icon-button icon-button-compact ${showSettings ? 'assistant-icon-active' : ''}`}
                onClick={() => (showSettings && isConfigured(config) ? setShowSettings(false) : openSettings())}
                aria-label="Настройки помощника"
                title="Настройки"
              >
                <Icon name="settings" size={16} />
              </button>
              <button
                type="button"
                className="icon-button icon-button-compact"
                onClick={handleClearChat}
                aria-label="Очистить чат"
                title="Очистить чат"
                disabled={messages.length === 0 && !pendingAction}
              >
                <Icon name="trash" size={16} />
              </button>
              <button
                type="button"
                className="icon-button icon-button-compact assistant-close-btn"
                onClick={() => setOpen(false)}
                aria-label="Закрыть помощника"
                title="Закрыть"
              >
                ×
              </button>
            </div>
          </header>

          {showSettings ? (
            <form className="assistant-settings" onSubmit={handleSaveSettings} noValidate>
              <p className="assistant-settings-lead">
                Подключите любой OpenAI-совместимый API. Ключ и переписка сохраняются только в этом браузере.
              </p>

              <label className="field">
                <span>Base URL</span>
                <input
                  type="url"
                  value={draftBaseUrl}
                  onChange={(event) => setDraftBaseUrl(event.target.value)}
                  placeholder="https://api.openai.com/v1"
                  autoComplete="off"
                />
                <small className="assistant-field-hint">
                  Примеры: OpenAI (<code>api.openai.com/v1</code>), OpenRouter (<code>openrouter.ai/api/v1</code>),
                  Gemini (<code>generativelanguage.googleapis.com/v1beta/openai</code>), DeepSeek, Groq или
                  Ollama (<code>http://localhost:11434/v1</code>).
                </small>
              </label>

              <label className="field">
                <span>API-ключ</span>
                <div className="assistant-key-row">
                  <input
                    type={showApiKey ? 'text' : 'password'}
                    value={draftApiKey}
                    onChange={(event) => setDraftApiKey(event.target.value)}
                    placeholder="sk-..."
                    autoComplete="off"
                  />
                  <button
                    type="button"
                    className="ghost-button assistant-toggle-key"
                    onClick={() => setShowApiKey((prev) => !prev)}
                  >
                    {showApiKey ? 'Скрыть' : 'Показать'}
                  </button>
                </div>
                <small className="assistant-field-hint">
                  Хранится только в localStorage этого браузера. Для локальной Ollama можно оставить пустым.
                </small>
              </label>

              <label className="field">
                <span>Модель</span>
                <input
                  type="text"
                  value={draftModel}
                  onChange={(event) => setDraftModel(event.target.value)}
                  placeholder="gpt-4o-mini"
                  autoComplete="off"
                />
              </label>

              {settingsError && (
                <div className="assistant-error" role="alert">
                  {settingsError}
                </div>
              )}

              <div className="assistant-settings-actions">
                <button type="submit" className="primary-button">
                  Сохранить
                </button>
                {config.apiKey && (
                  <button type="button" className="ghost-button" onClick={handleClearKey}>
                    Удалить ключ
                  </button>
                )}
                {isConfigured(config) && (
                  <button
                    type="button"
                    className="ghost-button"
                    onClick={() => setShowSettings(false)}
                  >
                    К чату
                  </button>
                )}
              </div>
            </form>
          ) : (
            <>
              <div className="assistant-messages">
                {messages.length === 0 && !pendingAction && (
                  <div className="assistant-empty">
                    <p>
                      Спросите о расписании, учениках, свободных окнах или попросите поставить занятие.
                      Опасные действия я всегда уточню кнопкой подтверждения.
                    </p>
                    <div className="assistant-quick-prompts">
                      {QUICK_PROMPTS.map((prompt) => (
                        <button
                          key={prompt}
                          type="button"
                          className="assistant-chip-btn"
                          onClick={() => sendText(prompt)}
                          disabled={sending}
                        >
                          {prompt}
                        </button>
                      ))}
                    </div>
                  </div>
                )}

                {messages.map((msg) => (
                  <div
                    key={msg.id}
                    className={`assistant-msg assistant-msg-${msg.role}`}
                  >
                    <div className="assistant-bubble">{msg.content}</div>
                    {Array.isArray(msg.toolEvents) && msg.toolEvents.length > 0 && (
                      <div className="assistant-tool-events">
                        {msg.toolEvents.map((ev, index) => (
                          <span
                            key={`${msg.id}-${ev.name}-${index}`}
                            className={`assistant-tool-chip ${ev.ok ? 'assistant-tool-ok' : 'assistant-tool-fail'}`}
                          >
                            {ev.ok ? '✓' : '⚠'} {ev.title || ev.name}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>
                ))}

                {pendingAction && (
                  <div className="assistant-confirm-card" role="region" aria-label="Подтверждение действия">
                    <strong>Подтвердите действие</strong>
                    <p className="assistant-confirm-title">{pendingAction.title}</p>
                    {pendingParams.length > 0 && (
                      <dl className="assistant-confirm-params">
                        {pendingParams.map(([key, value]) => (
                          <div key={key} className="assistant-confirm-row">
                            <dt>{PARAM_LABELS[key] || key}</dt>
                            <dd>{formatParamValue(value)}</dd>
                          </div>
                        ))}
                      </dl>
                    )}
                    <div className="assistant-confirm-actions">
                      <button
                        type="button"
                        className="danger-button"
                        onClick={() => handleDecision(true)}
                        disabled={sending}
                      >
                        Подтвердить
                      </button>
                      <button
                        type="button"
                        className="ghost-button"
                        onClick={() => handleDecision(false)}
                        disabled={sending}
                      >
                        Отмена
                      </button>
                    </div>
                  </div>
                )}

                {sending && (
                  <div className="assistant-typing">Думаю…</div>
                )}

                {error && (
                  <div className="assistant-error" role="alert">
                    {error}
                  </div>
                )}

                <div ref={messagesEndRef} />
              </div>

              <form className="assistant-composer" onSubmit={handleSubmit}>
                <textarea
                  rows={2}
                  value={input}
                  onChange={(event) => setInput(event.target.value)}
                  onKeyDown={handleTextareaKeyDown}
                  placeholder={pendingAction ? 'Сначала подтвердите или отмените действие выше' : 'Напишите задачу… (Enter — отправить)'}
                  disabled={sending || Boolean(pendingAction)}
                />
                <button
                  type="submit"
                  className="primary-button assistant-send-btn"
                  disabled={sending || Boolean(pendingAction) || !input.trim()}
                >
                  Отправить
                </button>
              </form>
            </>
          )}
        </div>
      )}
    </div>
  )
}
