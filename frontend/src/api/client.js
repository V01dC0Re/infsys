const API = '/api/v1'

async function request(path, options = {}) {
  const response = await fetch(`${API}${path}`, {
    headers: { Accept: 'application/json', ...(options.headers || {}) },
    ...options,
  })
  if (!response.ok) {
    let message = `Ошибка ${response.status}`
    try {
      const body = await response.json()
      if (body?.message) message = body.message
    } catch {
      // тело не JSON — оставляем код ответа
    }
    throw new Error(message)
  }
  return response.json()
}

export function findSlots({ from, to, durationMinutes }) {
  const query = new URLSearchParams({ from, to, durationMinutes: String(durationMinutes) })
  return request(`/schedule/slots?${query}`)
}