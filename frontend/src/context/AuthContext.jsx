import { createContext, useCallback, useContext, useEffect, useState } from 'react'
import {
  fetchCurrentTutor,
  loginTutor,
  logoutTutor,
  registerTutor,
  setUnauthorizedHandler,
} from '../api/client'

const AuthContext = createContext(null)

function isPublicPortalPath(pathname) {
  return pathname.startsWith('/s/') || pathname === '/portal' || pathname.startsWith('/portal/')
}

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(() => !isPublicPortalPath(window.location.pathname))

  useEffect(() => {
    setUnauthorizedHandler(() => {
      setUser(null)
    })
    return () => setUnauthorizedHandler(null)
  }, [])

  useEffect(() => {
    if (isPublicPortalPath(window.location.pathname)) {
      setLoading(false)
      return undefined
    }
    let active = true
    setLoading(true)
    fetchCurrentTutor()
      .then((tutor) => {
        if (active) setUser(tutor)
      })
      .catch(() => {
        if (active) setUser(null)
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => {
      active = false
    }
  }, [])

  const login = useCallback(async ({ email, password }) => {
    const data = await loginTutor({ email, password })
    setUser(data.user)
    return data.user
  }, [])

  const register = useCallback(async ({ email, password }) => {
    const data = await registerTutor({ email, password })
    setUser(data.user)
    return data.user
  }, [])

  const logout = useCallback(async () => {
    await logoutTutor()
    setUser(null)
  }, [])

  return (
    <AuthContext.Provider value={{ user, loading, login, register, logout }}>
      {children}
    </AuthContext.Provider>
  )
}

export function useAuth() {
  const context = useContext(AuthContext)
  if (!context) {
    throw new Error('useAuth должен вызываться внутри AuthProvider')
  }
  return context
}

export function useOptionalAuth() {
  return useContext(AuthContext)
}
