export type DashboardSummary = {
  totalServers: number
  onlineServers: number
  offlineServers: number
  activeAlerts: number
  criticalAlerts: number
  totalLogs: number
  errorLogs: number
  warningLogs: number
  infoLogs: number
  averageCpu: number | null
  averageMemory: number | null
  generatedAt: string
}

export type MetricPoint = {
  recordedAt: string
  cpuUsage: number
  memoryUsage: number
  diskUsage: number
}

export type AlertItem = {
  id: string
  title: string
  description: string | null
  severity: string
  status: string
  serverName: string | null
  hostname: string | null
  occurredAt: string
  ruleKey: string | null
  acknowledgedBy: string | null
  resolvedBy: string | null
  updatedAt: string
}

export type AlertRuleKey = 'CPU_USAGE' | 'MEMORY_USAGE' | 'DISK_USAGE' | 'SERVER_OFFLINE'
export type AlertSeverity = 'INFO' | 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'

export type AlertRuleSetting = {
  ruleKey: AlertRuleKey
  enabled: boolean
  thresholdValue: number
  severity: AlertSeverity
  updatedAt: string
}

export type AppSettings = {
  alertRules: AlertRuleSetting[]
  inAppNotificationsEnabled: boolean
  notificationMinimumSeverity: AlertSeverity
  updatedAt: string
}

export type AppSettingsUpdate = {
  alertRules: Omit<AlertRuleSetting, 'updatedAt'>[]
  inAppNotificationsEnabled: boolean
  notificationMinimumSeverity: AlertSeverity
}

export type WebhookProvider = 'DISCORD' | 'SLACK'
export type WebhookDeliveryStatus = 'PENDING' | 'DELIVERED' | 'FAILED' | 'SUPPRESSED'
export type WebhookSettings = {
  enabled: boolean
  provider: WebhookProvider | null
  configured: boolean
  encryptionKeyAvailable: boolean
  pendingDeliveries: number
  failedDeliveries: number
  latestDeliveryStatus: WebhookDeliveryStatus | null
  latestDeliveryError: string | null
  latestDeliveredAt: string | null
}

export type ServerItem = {
  id: string
  displayName: string | null
  hostname: string
  ipAddress: string | null
  operatingSystem: string | null
  status: string
  cpuUsage?: number
  memoryUsage?: number
  diskUsage?: number
  lastSeenAt: string | null
}

export type LogItem = {
  id: string
  timestamp: string
  level: string
  source: string | null
  hostname: string | null
  serviceName: string | null
  message: string
}

export type ProcessItem = {
  serverId: string
  hostname: string
  processId: number
  processName: string
  cpuUsage: number
  memoryBytes: number
  startedAt: string | null
  capturedAt: string
}

export type Page<T> = {
  content: T[]
  totalElements: number
  totalPages: number
  page: number
  size: number
}

export type SecurityEvent = {
  id: string
  occurredAt: string
  eventType: string
  description: string | null
  severity: string
  sourceIp: string | null
}

export type AuthUser = {
  id: string
  username: string
  displayName: string
  role: 'ADMIN' | 'VIEWER'
  enabled: boolean
  mfaEnabled: boolean
  createdAt: string
}

export type MfaChallenge = {
  mfaRequired: true
  enrollmentRequired: boolean
  secret?: string
  otpauthUri?: string
}

export type MfaLoginResult = {
  user: AuthUser
  recoveryCodes?: string[]
}

export type MfaStatus = {
  enabled: boolean
  required: boolean
}

const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL ?? '/api/v1').replace(/\/$/, '')

async function requestCsrfToken(): Promise<string> {
  const response = await fetch(`${apiBaseUrl}/auth/csrf`, {
    credentials: 'include',
    headers: { Accept: 'application/json' },
  })
  if (!response.ok) throw new Error(`CSRF token alınamadı (HTTP ${response.status}).`)
  const body = await response.json() as { token: string }
  return body.token
}

async function send<T>(path: string, method: 'POST' | 'PATCH' | 'PUT', body?: unknown): Promise<T> {
  let response: Response
  try {
    const token = await requestCsrfToken()
    response = await fetch(`${apiBaseUrl}${path}`, {
      method,
      credentials: 'include',
      headers: {
        Accept: 'application/json',
        'Content-Type': 'application/json',
        'X-XSRF-TOKEN': token,
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch (error) {
    if (error instanceof Error && error.message.startsWith('CSRF token')) throw error
    throw new Error('Backend servisine ulaşılamıyor.')
  }
  if (!response.ok) {
    if (response.status === 401 && !path.startsWith('/auth/login') && !path.startsWith('/auth/setup')) {
      window.dispatchEvent(new Event('noron:unauthorized'))
    }
    let detail = `HTTP ${response.status}`
    try {
      const errorBody = await response.json() as { message?: string; detail?: string }
      detail = errorBody.message ?? errorBody.detail ?? detail
    } catch {
      // Keep the HTTP status when the server does not return a JSON error body.
    }
    throw new Error(detail)
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

async function get<T>(path: string, params: Record<string, string | number | undefined>, signal?: AbortSignal): Promise<T> {
  const query = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== '') query.set(key, String(value))
  }
  const url = `${apiBaseUrl}${path}${query.size ? `?${query.toString()}` : ''}`
  let response: Response
  try {
    response = await fetch(url, { signal, credentials: 'include', headers: { Accept: 'application/json' } })
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') throw error
    throw new Error('Backend servisine ulaşılamıyor.')
  }
  if (!response.ok) {
    if (response.status === 401 && !path.startsWith('/auth/login') && !path.startsWith('/auth/setup')) {
      window.dispatchEvent(new Event('noron:unauthorized'))
    }
    let detail = `HTTP ${response.status}`
    try {
      const body = await response.json() as { message?: string; detail?: string }
      detail = body.message ?? body.detail ?? detail
    } catch {
      // Keep the HTTP status when the server does not return a JSON error body.
    }
    throw new Error(detail)
  }
  return response.json() as Promise<T>
}

export function getDashboardSummary(range: string, signal?: AbortSignal) {
  return get<DashboardSummary>('/dashboard/summary', { range }, signal)
}

export function getDashboardMetrics(range: string, signal?: AbortSignal) {
  return get<MetricPoint[]>('/dashboard/metrics', { range }, signal)
}

export function getAlerts(params: { limit?: number; status?: string }, signal?: AbortSignal) {
  return get<AlertItem[]>('/alerts', params, signal)
}

export function acknowledgeAlert(id: string) {
  return send<AlertItem>(`/alerts/${encodeURIComponent(id)}/acknowledge`, 'POST')
}

export function resolveAlert(id: string) {
  return send<AlertItem>(`/alerts/${encodeURIComponent(id)}/resolve`, 'POST')
}

export function getServers(params: { limit?: number; search?: string; status?: string }, signal?: AbortSignal) {
  return get<ServerItem[]>('/servers', params, signal)
}

export function getProcesses(signal?: AbortSignal) {
  return get<ProcessItem[]>('/processes', {}, signal)
}

export function getLogs(params: { size?: number; page?: number; level?: string; search?: string; from?: string }, signal?: AbortSignal) {
  return get<Page<LogItem>>('/logs', params, signal)
}

export function getSecurityEvents(params: { limit?: number; eventType?: string; severity?: string }, signal?: AbortSignal) {
  return get<SecurityEvent[]>('/security/events', params, signal)
}

export function getSettings(signal?: AbortSignal) {
  return get<AppSettings>('/settings', {}, signal)
}

export function updateSettings(input: AppSettingsUpdate) {
  return send<AppSettings>('/settings', 'PUT', input)
}

export function getWebhookSettings(signal?: AbortSignal) {
  return get<WebhookSettings>('/settings/webhook', {}, signal)
}

export function updateWebhookSettings(input: {
  enabled: boolean
  provider?: WebhookProvider
  webhookUrl?: string
  clearWebhookUrl?: boolean
}) {
  return send<WebhookSettings>('/settings/webhook', 'PUT', input)
}

export function testWebhook() {
  return send<{ success: boolean; message: string }>('/settings/webhook/test', 'POST')
}

export function retryFailedWebhooks() {
  return send<{ retriedCount: number; message: string }>('/settings/webhook/retry-failed', 'POST')
}

export function getSetupStatus() {
  return get<{ setupRequired: boolean }>('/auth/setup-status', {})
}

export function getCurrentUser() {
  return get<AuthUser>('/auth/me', {})
}

export function login(username: string, password: string) {
  return send<AuthUser | MfaChallenge>('/auth/login', 'POST', { username, password })
}

export function verifyMfa(code: string) {
  return send<MfaLoginResult>('/auth/mfa/totp/verify', 'POST', { code })
}

export function getMfaStatus(signal?: AbortSignal) {
  return get<MfaStatus>('/auth/mfa/totp/status', {}, signal)
}

export function regenerateMfaRecoveryCodes(code: string) {
  return send<string[]>('/auth/mfa/totp/recovery-codes', 'POST', { code })
}

export function changePassword(currentPassword: string, newPassword: string) {
  return send<void>('/auth/password', 'POST', { currentPassword, newPassword })
}

export function setupAdmin(username: string, displayName: string, password: string) {
  return send<AuthUser>('/auth/setup', 'POST', { username, displayName, password })
}

export function logout() {
  return send<void>('/auth/logout', 'POST')
}

export function getUsers(signal?: AbortSignal) {
  return get<AuthUser[]>('/users', {}, signal)
}

export function createUser(input: { username: string; displayName: string; password: string; role: AuthUser['role'] }) {
  return send<AuthUser>('/users', 'POST', input)
}

export function updateUserAccess(id: string, role: AuthUser['role'], enabled: boolean) {
  return send<AuthUser>(`/users/${encodeURIComponent(id)}`, 'PATCH', { role, enabled })
}

export function resetUserMfa(id: string) {
  return send<AuthUser>(`/users/${encodeURIComponent(id)}/mfa/reset`, 'POST')
}
