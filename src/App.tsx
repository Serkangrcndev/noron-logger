import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { Link, NavLink, Route, Routes, useLocation, useNavigate } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { QRCodeSVG } from 'qrcode.react'
import {
  Activity, AlertTriangle, ArrowRight, Bell,
  CheckCircle2, ChevronDown, CircleHelp, Clock3, Cpu, Database, Download,
  FileBarChart2, FileText, Globe2, HardDrive, LayoutDashboard, List,
  LockKeyhole, LogOut, Menu, Monitor, Search, Server, Settings, Shield, ShieldAlert,
  UserPlus, Users, X,
} from 'lucide-react'
import {
  acknowledgeAlert, changePassword, createUser, getAlerts, getCurrentUser, getDashboardMetrics, getDashboardSummary, getLogs,
  getMfaStatus, regenerateMfaRecoveryCodes, resetUserMfa, verifyMfa,
  getSetupStatus, getUsers, login, logout, setupAdmin,
  getProcesses, getSecurityEvents, getServers, getSettings, getWebhookSettings, resolveAlert, retryFailedWebhooks, testWebhook, updateSettings, updateWebhookSettings,
  type AlertItem, type AlertRuleKey, type AlertSeverity, type AppSettings, type DashboardSummary,
  type AuthUser, type LogItem, type MetricPoint, type SecurityEvent, type ServerItem, type WebhookProvider,
  type MfaChallenge, type MfaLoginResult, updateUserAccess,
} from './lib/api'
import './App.css'

const PerformanceTrendChart = lazy(() => import('./components/ObservabilityCharts').then((module) => ({ default: module.PerformanceTrendChart })))
const LogDistributionChart = lazy(() => import('./components/ObservabilityCharts').then((module) => ({ default: module.LogDistributionChart })))
const ReportTrendChart = lazy(() => import('./components/ObservabilityCharts').then((module) => ({ default: module.ReportTrendChart })))

const LIVE_REFRESH_INTERVAL = 5_000

const navigation = [
  { label: 'Dashboard', path: '/', icon: LayoutDashboard },
  { label: 'Sunucular', path: '/servers', icon: Server },
  { label: 'Uygulamalar', path: '/processes', icon: Cpu },
  { label: 'Log Explorer', path: '/logs', icon: List },
  { label: 'Alarmlar', path: '/alerts', icon: Bell, badge: true },
  { label: 'Güvenlik', path: '/security', icon: Shield },
  { label: 'Raporlar', path: '/reports', icon: FileBarChart2 },
  { label: 'Kullanıcılar', path: '/users', icon: Users },
  { label: 'Ayarlar', path: '/settings', icon: Settings },
]

const rangeOptions = [
  { label: '1 saat', value: '1h' },
  { label: '24 saat', value: '24h' },
  { label: '7 gün', value: '7d' },
  { label: '30 gün', value: '30d' },
]

function BrandMark() {
  return (
    <span className="brand-mark" aria-hidden="true">
      <svg viewBox="0 0 40 40" focusable="false">
        <path className="brand-shield" d="M20 3 34 8v10.2c0 8.2-5.3 14.3-14 18.8-8.7-4.5-14-10.6-14-18.8V8z" />
        <path className="brand-links" d="M20 13.5v5.2m-5.4 2.8 3.2 1.8m7.6-1.8-3.2 1.8" />
        <circle className="brand-node" cx="20" cy="11" r="2.5" />
        <circle className="brand-node" cx="12.5" cy="20" r="2.5" />
        <circle className="brand-node" cx="27.5" cy="20" r="2.5" />
        <circle className="brand-hub" cx="20" cy="25" r="3.1" />
      </svg>
    </span>
  )
}

type AuthState =
  | { status: 'loading' }
  | { status: 'setup' }
  | { status: 'login' }
  | { status: 'authenticated'; user: AuthUser }
  | { status: 'error'; message: string }

function App() {
  const [auth, setAuth] = useState<AuthState>({ status: 'loading' })
  const queryClient = useQueryClient()

  useEffect(() => {
    let active = true
    const handleUnauthorized = () => {
      queryClient.clear()
      setAuth({ status: 'login' })
    }
    window.addEventListener('noron:unauthorized', handleUnauthorized)
    const loadSession = async () => {
      try {
        const setupStatus = await getSetupStatus()
        if (!active) return
        if (setupStatus.setupRequired) {
          setAuth({ status: 'setup' })
          return
        }
        try {
          const user = await getCurrentUser()
          if (active) setAuth({ status: 'authenticated', user })
        } catch (error) {
          if (!active) return
          if (error instanceof Error && /HTTP 401|oturum açmanız gerekiyor|unauthorized/i.test(error.message)) setAuth({ status: 'login' })
          else setAuth({ status: 'error', message: error instanceof Error ? error.message : 'Oturum bilgisi alınamadı.' })
        }
      } catch (error) {
        if (active) setAuth({ status: 'error', message: error instanceof Error ? error.message : 'Backend bağlantısı kurulamadı.' })
      }
    }
    void loadSession()
    return () => {
      active = false
      window.removeEventListener('noron:unauthorized', handleUnauthorized)
    }
  }, [queryClient])

  const authenticate = (user: AuthUser) => {
    queryClient.clear()
    setAuth({ status: 'authenticated', user })
  }
  const signedOut = () => {
    queryClient.clear()
    setAuth({ status: 'login' })
  }

  if (auth.status === 'loading') return <AuthLoading />
  if (auth.status === 'error') return <AuthUnavailable message={auth.message} onRetry={() => window.location.reload()} />
  if (auth.status === 'setup' || auth.status === 'login') {
    return <AuthScreen setup={auth.status === 'setup'} onAuthenticated={authenticate} />
  }
  return <AuthenticatedApp user={auth.user} onSignedOut={signedOut} />
}

function usePageTitle() {
  const { pathname } = useLocation()
  return navigation.find((item) => item.path === pathname)?.label ?? 'Nöron'
}

function AuthenticatedApp({ user, onSignedOut }: { user: AuthUser; onSignedOut: () => void }) {
  const location = useLocation()
  const [range, setRange] = useState('24h')
  const [live, setLive] = useState(true)
  const [search, setSearch] = useState('')
  const [mobileNavOpen, setMobileNavOpen] = useState(false)
  const [notificationsOpen, setNotificationsOpen] = useState(false)
  const [profileOpen, setProfileOpen] = useState(false)
  const searchRef = useRef<HTMLInputElement>(null)
  const navigate = useNavigate()
  const title = usePageTitle()
  const visibleNavigation = navigation.filter(({ path }) => path !== '/users' || user.role === 'ADMIN')
  const [logoutError, setLogoutError] = useState('')

  const handleLogout = async () => {
    try {
      await logout()
      onSignedOut()
    } catch (error) {
      setLogoutError(error instanceof Error ? error.message : 'Oturum kapatılamadı.')
    }
  }

  useEffect(() => {
    const handleShortcut = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        searchRef.current?.focus()
      }
      if (event.key === 'Escape') {
        setNotificationsOpen(false)
        setProfileOpen(false)
        setMobileNavOpen(false)
      }
    }
    window.addEventListener('keydown', handleShortcut)
    return () => window.removeEventListener('keydown', handleShortcut)
  }, [])

  const summaryQuery = useQuery({
    queryKey: ['dashboard-summary', range],
    queryFn: ({ signal }) => getDashboardSummary(range, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const alertsQuery = useQuery({
    queryKey: ['dashboard-alerts'],
    queryFn: ({ signal }) => getAlerts({ limit: 100 }, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const settingsQuery = useQuery({
    queryKey: ['settings'],
    queryFn: ({ signal }) => getSettings(signal),
    staleTime: 60_000,
  })

  const handleSearch = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    navigate(search.trim() ? `/logs?search=${encodeURIComponent(search.trim())}` : '/logs')
    setMobileNavOpen(false)
  }

  const activeAlertCount = summaryQuery.data?.activeAlerts
  const openAlerts = (alertsQuery.data ?? []).filter((alert) => alert.status !== 'RESOLVED')
  const notificationAlerts = openAlerts.filter((alert) =>
    (settingsQuery.data?.inAppNotificationsEnabled ?? true)
    && severityRank(alert.severity) >= severityRank(settingsQuery.data?.notificationMinimumSeverity ?? 'HIGH'))
  const notificationCount = notificationAlerts.length

  return (
    <div className="app-shell">
      {mobileNavOpen && <button className="mobile-backdrop" aria-label="Menüyü kapat" onClick={() => setMobileNavOpen(false)} />}
      <aside className={`sidebar ${mobileNavOpen ? 'sidebar-open' : ''}`}>
        <Link className="brand" to="/" aria-label="Nöron ana sayfa" onClick={() => setMobileNavOpen(false)}>
          <BrandMark />
          <span className="brand-copy"><strong>Nöron</strong><small>Altyapı İzleme Platformu</small></span>
        </Link>

        <nav className="side-nav" aria-label="Ana menü">
          {visibleNavigation.map(({ label, path, icon: Icon, badge }) => (
            <NavLink
              key={path}
              to={path}
              end={path === '/'}
              className={({ isActive }) => `nav-link ${isActive ? 'active' : ''}`}
              onClick={() => setMobileNavOpen(false)}
            >
              <Icon size={18} strokeWidth={2.2} />
              <span>{label}</span>
              {badge && activeAlertCount ? <span className="nav-badge">{activeAlertCount > 99 ? '99+' : activeAlertCount}</span> : null}
            </NavLink>
          ))}
        </nav>

        <div className="sidebar-bottom">
          <div className="system-health">
            <div className="health-heading"><span>Sistem durumu</span><span className="health-indicator" /></div>
            <strong><span className={`status-dot ${summaryQuery.isError || (summaryQuery.data && summaryQuery.data.offlineServers > 0) ? 'offline' : summaryQuery.data?.onlineServers ? 'online' : 'idle'}`} />{summaryQuery.isError ? 'API bağlantısı yok' : summaryQuery.data?.offlineServers ? 'İnceleme gerekiyor' : summaryQuery.data?.onlineServers ? 'İzleme aktif' : 'Veri bekleniyor'}</strong>
            <small>{summaryQuery.data ? `${summaryQuery.data.onlineServers} çevrimiçi · ${summaryQuery.data.offlineServers} çevrimdışı` : summaryQuery.isError ? 'Backend erişilemiyor' : 'API bağlantısı bekleniyor'}</small>
          </div>
          <div className="sidebar-meta"><span>Nöron v0.1.0</span><span>© 2026 Nöron</span></div>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <button className="icon-button mobile-menu-button" onClick={() => setMobileNavOpen(true)} aria-label="Menüyü aç"><Menu size={20} /></button>
          <div className="page-context"><span className="eyebrow">GÖZLEMLENEBİLİRLİK</span><h1>{title}</h1></div>
          <form className="global-search" role="search" onSubmit={handleSearch}>
            <Search size={17} />
            <input ref={searchRef} value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Loglarda ara... (örn: error, 192.168.1.1)" aria-label="Loglarda ara" />
            {search && <button type="button" className="clear-search" onClick={() => setSearch('')} aria-label="Aramayı temizle"><X size={14} /></button>}
            <kbd>Ctrl K</kbd>
          </form>
          <div className="top-actions">
            <div className="popover-anchor">
              <button className={`icon-button notification-button ${notificationsOpen ? 'selected' : ''}`} onClick={() => { setNotificationsOpen(!notificationsOpen); setProfileOpen(false) }} aria-label="Bildirimler" aria-expanded={notificationsOpen}>
                <Bell size={18} />
                {notificationCount ? <span className="notification-count">{notificationCount > 9 ? '9+' : notificationCount}</span> : null}
              </button>
              {notificationsOpen && <div className="popover notifications-popover"><div className="popover-title"><strong>Aktif alarmlar</strong><Link to="/alerts" onClick={() => setNotificationsOpen(false)}>Tümünü gör</Link></div>{settingsQuery.data?.inAppNotificationsEnabled === false ? <EmptyState title="Bildirimler kapalı" message="Uygulama içi alarm bildirimlerini Ayarlar bölümünden açabilirsiniz." compact /> : <AlertList alerts={notificationAlerts.slice(0, 5)} loading={alertsQuery.isLoading} error={alertsQuery.error} compact />}</div>}
            </div>
            <div className="popover-anchor profile-anchor">
              <button className="profile-button" onClick={() => { setProfileOpen(!profileOpen); setNotificationsOpen(false) }} aria-expanded={profileOpen}>
                <span className="avatar">{initials(user.displayName)}</span><span className="profile-copy"><strong>{user.displayName}</strong><small>{user.role === 'ADMIN' ? 'Yönetici' : 'Salt okunur'}</small></span><ChevronDown size={16} />
              </button>
              {profileOpen && <div className="popover profile-popover"><strong>{user.displayName}</strong><span>{user.username} · {user.role === 'ADMIN' ? 'Yönetici' : 'Salt okunur görüntüleyici'}</span>{user.role === 'ADMIN' && <Link to="/users" onClick={() => setProfileOpen(false)}>Kullanıcı yönetimi <ArrowRight size={14} /></Link>}{logoutError && <span className="form-error">{logoutError}</span>}<button className="profile-logout" onClick={() => void handleLogout()}><LogOut size={14} />Oturumu kapat</button></div>}
            </div>
          </div>
        </header>

        <Routes>
          <Route path="/" element={<Dashboard range={range} onRangeChange={setRange} live={live} onLiveChange={setLive} summary={summaryQuery.data} summaryLoading={summaryQuery.isLoading} summaryError={summaryQuery.error} alerts={openAlerts} alertsLoading={alertsQuery.isLoading} alertsError={alertsQuery.error} />} />
          <Route path="/servers" element={<ServersPage />} />
          <Route path="/processes" element={<ProcessesPage />} />
          <Route path="/logs" element={<LogsPage key={location.search} />} />
          <Route path="/alerts" element={<AlertsPage user={user} />} />
          <Route path="/security" element={<SecurityPage />} />
          <Route path="/reports" element={<ReportsPage range={range} onRangeChange={setRange} />} />
          <Route path="/users" element={user.role === 'ADMIN' ? <UsersPage currentUser={user} /> : <AccessDeniedPage />} />
          <Route path="/settings" element={<SettingsPage user={user} />} />
          <Route path="*" element={<ComingSoonPage title="Sayfa bulunamadı" icon={<CircleHelp size={20} />} description="Bu sayfa mevcut değil." />} />
        </Routes>
      </main>
    </div>
  )
}

function AuthLoading() {
  return <main className="auth-shell"><div className="auth-card auth-loading"><BrandMark /><strong>Nöron</strong><span>Güvenli oturum kontrol ediliyor…</span></div></main>
}

function AuthUnavailable({ message, onRetry }: { message: string; onRetry: () => void }) {
  return <main className="auth-shell"><div className="auth-card"><BrandMark /><p className="section-kicker">BACKEND BAĞLANTISI</p><h1>Oturum doğrulanamadı</h1><p className="auth-description">{message}</p><button className="auth-submit" onClick={onRetry}>Yeniden dene</button></div></main>
}

function AuthScreen({ setup, onAuthenticated }: { setup: boolean; onAuthenticated: (user: AuthUser) => void }) {
  const [setupComplete, setSetupComplete] = useState(false)
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [mfaChallenge, setMfaChallenge] = useState<MfaChallenge | null>(null)
  const [mfaCode, setMfaCode] = useState('')
  const [mfaCompletion, setMfaCompletion] = useState<MfaLoginResult | null>(null)

  const submit = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setError('')
    if (mfaCompletion) {
      onAuthenticated(mfaCompletion.user)
      return
    }
    const creatingAdmin = !mfaChallenge && setup && !setupComplete
    if (creatingAdmin && password !== confirmPassword) {
      setError('Parola doğrulaması eşleşmiyor.')
      return
    }
    if (creatingAdmin && password.length < 12) {
      setError('Parola en az 12 karakter olmalıdır.')
      return
    }
    if (creatingAdmin && passwordByteLength(password) > 72) {
      setError('Parola UTF-8 olarak en fazla 72 bayt olabilir.')
      return
    }
    setBusy(true)
    try {
      if (mfaChallenge) {
        const result = await verifyMfa(mfaCode)
        setMfaCode('')
        if (result.recoveryCodes?.length) setMfaCompletion(result)
        else onAuthenticated(result.user)
      } else {
        if (creatingAdmin) {
          await setupAdmin(username, displayName, password)
          setSetupComplete(true)
        }
        const result = await login(username, password)
        if ('mfaRequired' in result) {
          setMfaChallenge(result)
          setPassword('')
          setMfaCode('')
        } else {
          onAuthenticated(result)
        }
      }
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : 'İşlem tamamlanamadı.')
    } finally {
      setBusy(false)
    }
  }

  const cancelMfa = () => {
    setMfaChallenge(null)
    setMfaCode('')
    setPassword('')
    setError('')
  }

  return (
    <main className="auth-shell">
      <section className="auth-card">
        <Link className="brand auth-brand" to="/" aria-label="Nöron">
          <BrandMark />
          <span className="brand-copy"><strong>Nöron</strong><small>Altyapı İzleme Platformu</small></span>
        </Link>
        <p className="section-kicker">{mfaChallenge ? 'ÇOK FAKTÖRLÜ DOĞRULAMA' : setup && !setupComplete ? 'İLK KURULUM' : 'GÜVENLİ OTURUM'}</p>
        <h1>{mfaCompletion ? 'Kurtarma kodlarını saklayın' : mfaChallenge?.enrollmentRequired ? 'Authenticator kurulumunu tamamla' : mfaChallenge ? 'Giriş kodunu doğrula' : setup && !setupComplete ? 'Yönetici hesabını oluştur' : 'Tekrar hoş geldiniz'}</h1>
        <p className="auth-description">{mfaCompletion ? 'Her kod yalnızca bir kez kullanılabilir. Bu kodlar tekrar gösterilmeyecektir.' : mfaChallenge?.enrollmentRequired ? 'Hesap güvenliği için MFA zorunludur. QR kodunu authenticator uygulamanızla okutun ve üretilen 6 haneli kodu girin.' : mfaChallenge ? 'Authenticator uygulamanızdaki kodu veya daha önce sakladığınız tek kullanımlık kurtarma kodlarından birini girin.' : setup && !setupComplete ? 'Sistemi kullanmaya başlamak için ilk yönetici hesabınızı tanımlayın.' : setupComplete ? 'Yönetici hesabı oluşturuldu. Şimdi hesabınız için zorunlu MFA kurulumu tamamlanacak.' : 'Nöron panosuna erişmek için hesabınızla oturum açın.'}</p>
        {mfaCompletion?.recoveryCodes?.length ? <form className="auth-form" onSubmit={(event) => void submit(event)}>
          <div className="mfa-recovery-codes">{mfaCompletion.recoveryCodes.map((code) => <code key={code}>{code}</code>)}</div>
          <button className="auth-submit" type="submit">Kodları sakladım, devam et<ArrowRight size={16} /></button>
        </form> : mfaChallenge ? <form className="auth-form" onSubmit={(event) => void submit(event)}>
          {mfaChallenge.enrollmentRequired && <div className="mfa-setup-instructions">
            {mfaChallenge.otpauthUri ? <div className="mfa-setup-qr">
              <strong>Authenticator uygulamanızla QR kodunu okutun</strong>
              <div className="mfa-qr-image"><QRCodeSVG value={mfaChallenge.otpauthUri} size={192} level="M" title="Nöron MFA kurulum QR kodu" /></div>
              <small>QR kodu hesabınızın MFA sırrını içerir. Güvenli tutun ve başkalarıyla paylaşmayın.</small>
            </div> : <div className="form-error" role="alert">QR kodu oluşturulamadı. Kurulumu gizli anahtarla tamamlayın.</div>}
            {mfaChallenge.secret && <details className="mfa-setup-secret">
              <summary>{mfaChallenge.otpauthUri ? 'QR kodu okutulamıyorsa anahtarı elle girin' : 'Authenticator gizli anahtarı'}</summary>
              <code>{mfaChallenge.secret}</code>
              <small>Bu anahtar hesabınızın MFA faktörüdür; güvenli tutun ve paylaşmayın.</small>
            </details>}
          </div>}
          <label>{mfaChallenge.enrollmentRequired ? '6 haneli doğrulama kodu' : 'Authenticator veya kurtarma kodu'}<input required autoComplete="one-time-code" inputMode={mfaChallenge.enrollmentRequired ? 'numeric' : 'text'} maxLength={32} value={mfaCode} onChange={(event) => setMfaCode(event.target.value)} placeholder={mfaChallenge.enrollmentRequired ? '000000' : 'Kodunuzu girin'} /></label>
          {error && <div className="form-error" role="alert">{error}</div>}
          <button className="auth-submit" type="submit" disabled={busy}>{busy ? 'Doğrulanıyor…' : mfaChallenge.enrollmentRequired ? 'MFA kurulumunu tamamla' : 'Doğrulamayı tamamla'}<ArrowRight size={16} /></button>
          <button className="button-secondary mfa-cancel" type="button" onClick={cancelMfa} disabled={busy}>Giriş ekranına dön</button>
        </form> : <form className="auth-form" onSubmit={(event) => void submit(event)}>
          {setup && !setupComplete && <label>Görünen ad<input required maxLength={120} autoComplete="name" value={displayName} onChange={(event) => setDisplayName(event.target.value)} placeholder="Adınız" /></label>}
          <label>Kullanıcı adı<input required minLength={3} maxLength={64} pattern="[A-Za-z0-9._-]{3,64}" autoComplete="username" value={username} onChange={(event) => setUsername(event.target.value)} placeholder="ornek.kullanici" /></label>
          <label>Parola<input required minLength={setup && !setupComplete ? 12 : undefined} maxLength={72} type="password" autoComplete={setup && !setupComplete ? 'new-password' : 'current-password'} value={password} onChange={(event) => setPassword(event.target.value)} placeholder={setup && !setupComplete ? 'En az 12 karakter' : 'Parolanız'} /></label>
          {setup && !setupComplete && <label>Parolayı doğrula<input required minLength={12} maxLength={72} type="password" autoComplete="new-password" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} placeholder="Parolayı tekrar girin" /></label>}
          {error && <div className="form-error" role="alert">{error}</div>}
          <button className="auth-submit" type="submit" disabled={busy}>{busy ? 'İşleniyor…' : setup && !setupComplete ? 'Yönetici hesabını oluştur' : 'Oturum aç'}<ArrowRight size={16} /></button>
        </form>}
        {setup && !setupComplete && !mfaChallenge && !mfaCompletion && <p className="auth-footnote"><Shield size={14} /> En az 12 karakter; UTF-8 olarak en fazla 72 bayt. Parola özetlenerek saklanır.</p>}
      </section>
    </main>
  )
}

function UsersPage({ currentUser }: { currentUser: AuthUser }) {
  const queryClient = useQueryClient()
  const query = useQuery({ queryKey: ['auth-users'], queryFn: ({ signal }) => getUsers(signal) })
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [role, setRole] = useState<AuthUser['role']>('VIEWER')
  const [accessDrafts, setAccessDrafts] = useState<Record<string, { role: AuthUser['role']; enabled: boolean }>>({})
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)

  const addUser = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (passwordByteLength(password) > 72) {
      setError('Parola UTF-8 olarak en fazla 72 bayt olabilir.')
      return
    }
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await createUser({ username, displayName, password, role })
      setUsername('')
      setDisplayName('')
      setPassword('')
      setNotice('Kullanıcı hesabı oluşturuldu.')
      await queryClient.invalidateQueries({ queryKey: ['auth-users'] })
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : 'Kullanıcı oluşturulamadı.')
    } finally {
      setBusy(false)
    }
  }

  const saveAccess = async (user: AuthUser) => {
    const draft = accessDrafts[user.id] ?? { role: user.role, enabled: user.enabled }
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await updateUserAccess(user.id, draft.role, draft.enabled)
      setAccessDrafts((existing) => {
        const next = { ...existing }
        delete next[user.id]
        return next
      })
      setNotice(`${user.username} hesabı güncellendi.`)
      await queryClient.invalidateQueries({ queryKey: ['auth-users'] })
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : 'Kullanıcı güncellenemedi.')
    } finally {
      setBusy(false)
    }
  }

  const resetMfa = async (user: AuthUser) => {
    if (!window.confirm(`${user.username} MFA kaydı sıfırlanacak. Kullanıcı sonraki girişinde yeniden kurulum yapmalıdır. Devam edilsin mi?`)) return
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await resetUserMfa(user.id)
      setNotice(`${user.username} MFA kaydı sıfırlandı; sonraki girişte yeniden kurulum zorunlu.`)
      await queryClient.invalidateQueries({ queryKey: ['auth-users'] })
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : 'MFA kaydı sıfırlanamadı.')
    } finally {
      setBusy(false)
    }
  }

  const draftFor = (user: AuthUser) => accessDrafts[user.id] ?? { role: user.role, enabled: user.enabled }

  return (
    <div className="page-content resource-page">
      <div className="resource-intro"><div><p className="section-kicker">ERİŞİM DENETİMİ</p><p className="toolbar-caption">Yönetici ve salt okunur görüntüleyici hesaplarını yönetin</p></div></div>
      {(error || query.error) && <ApiErrorBanner error={error ? new Error(error) : query.error as Error} />}
      {notice && <div className="auth-notice" role="status">{notice}</div>}
      <Panel title="Kullanıcı oluştur" icon={<UserPlus size={17} />}>
        <form className="user-create-form" onSubmit={(event) => void addUser(event)}>
          <label>Kullanıcı adı<input required minLength={3} maxLength={64} pattern="[A-Za-z0-9._-]{3,64}" value={username} onChange={(event) => setUsername(event.target.value)} placeholder="ornek.kullanici" /></label>
          <label>Görünen ad<input required maxLength={120} value={displayName} onChange={(event) => setDisplayName(event.target.value)} placeholder="Ad Soyad" /></label>
          <label>İlk parola<input required minLength={12} maxLength={72} type="password" value={password} onChange={(event) => setPassword(event.target.value)} placeholder="En az 12 karakter" /></label>
          <label>Rol<select value={role} onChange={(event) => setRole(event.target.value as AuthUser['role'])}><option value="VIEWER">Görüntüleyici</option><option value="ADMIN">Yönetici</option></select></label>
          <button className="button-secondary" type="submit" disabled={busy}><UserPlus size={15} />Kullanıcı ekle</button>
        </form>
      </Panel>
      <Panel title={`Kullanıcılar${query.data ? ` · ${query.data.length}` : ''}`} icon={<Users size={17} />}>
        <div className="table-scroll"><table className="data-table users-table"><thead><tr><th>Hesap</th><th>Rol</th><th>MFA</th><th>Durum</th><th>İşlem</th></tr></thead><tbody>
          {query.isLoading ? <TableLoading columns={5} /> : query.data?.length ? query.data.map((user) => {
            const draft = draftFor(user)
            const isSelf = user.id === currentUser.id
            return <tr key={user.id}>
              <td><div className="table-primary"><Users size={16} /><span>{user.displayName}<small>{user.username} · oluşturulma {formatDateTime(user.createdAt)}</small></span></div></td>
              <td><select className="filter-select" aria-label={`${user.username} rolü`} value={draft.role} disabled={isSelf || busy} onChange={(event) => setAccessDrafts((existing) => ({ ...existing, [user.id]: { ...draft, role: event.target.value as AuthUser['role'] } }))}><option value="ADMIN">Yönetici</option><option value="VIEWER">Görüntüleyici</option></select></td>
              <td><span className={`mfa-status ${user.mfaEnabled ? 'enabled' : ''}`}>{user.mfaEnabled ? 'Etkin' : 'Kurulum bekliyor'}</span></td>
              <td><label className="user-enabled"><input type="checkbox" checked={draft.enabled} disabled={isSelf || busy} onChange={(event) => setAccessDrafts((existing) => ({ ...existing, [user.id]: { ...draft, enabled: event.target.checked } }))} />{draft.enabled ? 'Etkin' : 'Devre dışı'}</label></td>
              <td><div className="user-actions">{isSelf ? <span className="muted-cell">Oturum açık</span> : <button className="button-secondary" disabled={busy || (draft.role === user.role && draft.enabled === user.enabled)} onClick={() => void saveAccess(user)}>Kaydet</button>}{!isSelf && user.mfaEnabled && <button className="button-secondary" disabled={busy} onClick={() => void resetMfa(user)}>MFA sıfırla</button>}</div></td>
            </tr>
          }) : <EmptyTable columns={5} message="Kullanıcı hesabı bulunamadı." />}
        </tbody></table></div>
      </Panel>
    </div>
  )
}

function Dashboard({
  range, onRangeChange, live, onLiveChange, summary, summaryLoading, summaryError,
  alerts, alertsLoading, alertsError,
}: {
  range: string
  onRangeChange: (range: string) => void
  live: boolean
  onLiveChange: (live: boolean) => void
  summary?: DashboardSummary
  summaryLoading: boolean
  summaryError: Error | null
  alerts: AlertItem[]
  alertsLoading: boolean
  alertsError: Error | null
}) {
  const metricsQuery = useQuery({
    queryKey: ['dashboard-metrics', range],
    queryFn: ({ signal }) => getDashboardMetrics(range, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const serversQuery = useQuery({
    queryKey: ['dashboard-servers'],
    queryFn: ({ signal }) => getServers({ limit: 5 }, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const logsQuery = useQuery({
    queryKey: ['dashboard-logs'],
    queryFn: ({ signal }) => getLogs({ size: 20, from: '1h' }, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const securityQuery = useQuery({
    queryKey: ['dashboard-security'],
    queryFn: ({ signal }) => getSecurityEvents({ limit: 5 }, signal),
    refetchInterval: live ? LIVE_REFRESH_INTERVAL : false,
  })
  const apiError = [summaryError, metricsQuery.error, alertsError, serversQuery.error, logsQuery.error, securityQuery.error]
    .find((error): error is Error => error instanceof Error)

  const stats = [
    { title: 'Toplam sunucu', value: summary?.totalServers, detail: summary ? `${summary.onlineServers} çevrimiçi` : 'API verisi bekleniyor', icon: Server, tone: 'cyan' },
    { title: 'Çevrimiçi', value: summary?.onlineServers, detail: summary ? `${summary.offlineServers} çevrimdışı` : 'API verisi bekleniyor', icon: CheckCircle2, tone: 'green' },
    { title: 'Aktif alarm', value: summary?.activeAlerts, detail: summary?.criticalAlerts !== undefined ? `${summary.criticalAlerts} kritik` : 'Aktif durumdaki alarmlar', icon: AlertTriangle, tone: 'red' },
    { title: 'Toplam log', value: summary?.totalLogs, detail: summary?.errorLogs !== undefined ? `${formatNumber(summary.errorLogs)} hata kaydı` : 'Seçili zaman aralığı', icon: Database, tone: 'purple' },
  ]

  return (
    <div className="page-content dashboard-page">
      {apiError && <ApiErrorBanner error={apiError} />}
      <div className="dashboard-toolbar">
        <div><p className="section-kicker">SİSTEM GENEL BAKIŞI</p><p className="toolbar-caption">Altyapınızın anlık sağlık ve performans durumu</p></div>
        <div className="toolbar-controls">
          <label className="live-control"><span className={`live-dot ${live ? 'is-live' : ''}`} />Canlı güncelleme<input type="checkbox" checked={live} onChange={(event) => onLiveChange(event.target.checked)} /><span className="toggle-track" /></label>
          <label className="select-wrap"><Clock3 size={15} /><select value={range} onChange={(event) => onRangeChange(event.target.value)} aria-label="Zaman aralığı">{rangeOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}</select><ChevronDown size={14} /></label>
          <span className="updated-at">{summaryQueryDate(summary, summaryLoading)}</span>
        </div>
      </div>

      <section className="stats-grid" aria-label="Sistem metrikleri">
        {stats.map((stat) => <StatCard key={stat.title} {...stat} loading={summaryLoading} />)}
      </section>

      <div className="dashboard-grid primary-grid">
        <PerformanceCard points={metricsQuery.data ?? []} loading={metricsQuery.isLoading} error={metricsQuery.error} />
        <Panel className="alerts-panel" title="Kritik alarmlar" icon={<AlertTriangle size={17} />} iconTone="danger" action={<Link className="panel-link" to="/alerts">Tümünü gör <ArrowRight size={14} /></Link>}>
          <AlertList alerts={alerts} loading={alertsLoading} error={alertsError} />
        </Panel>
      </div>

      <div className="dashboard-grid secondary-grid">
        <LogAnalysisCard logs={logsQuery.data?.content ?? []} loading={logsQuery.isLoading} error={logsQuery.error} total={summary?.totalLogs} errorCount={summary?.errorLogs} warningCount={summary?.warningLogs} infoCount={summary?.infoLogs} />
        <Panel title="Sunucu durumu" icon={<Server size={17} />} action={<Link className="panel-link" to="/servers">Tüm sunucular <ArrowRight size={14} /></Link>}>
          <ServerList servers={serversQuery.data ?? []} loading={serversQuery.isLoading} error={serversQuery.error} />
        </Panel>
      </div>

      <div className="dashboard-grid bottom-grid">
        <Panel title="Güvenlik olayları" icon={<ShieldAlert size={17} />} iconTone="purple" action={<Link className="panel-link" to="/security">Tüm olaylar <ArrowRight size={14} /></Link>}>
          <SecurityList events={securityQuery.data ?? []} loading={securityQuery.isLoading} error={securityQuery.error} />
        </Panel>
        <Panel title="İzleme kapsamı" icon={<Globe2 size={17} />} iconTone="cyan">
          <CoveragePanel summary={summary} loading={summaryLoading} error={summaryError} />
        </Panel>
        <Panel title="Hızlı erişim" icon={<Activity size={17} />} iconTone="cyan">
          <QuickLinks />
        </Panel>
      </div>
    </div>
  )
}

function StatCard({ title, value, detail, icon: Icon, tone, loading }: {
  title: string; value?: number; detail: string; icon: typeof Server; tone: string; loading: boolean
}) {
  return (
    <article className={`stat-card tone-${tone}`}>
      <div className="stat-top"><span className="stat-icon"><Icon size={18} strokeWidth={2.2} /></span><span className="stat-title">{title}</span><span className="stat-menu" aria-hidden="true">···</span></div>
      <div className="stat-number">{loading && value === undefined ? <span className="loading-bar" /> : value === undefined ? '—' : formatNumber(value)}</div>
      <div className="stat-bottom"><span className="stat-detail">{detail}</span><span className="stat-spark" aria-hidden="true"><i /><i /><i /><i /><i /><i /><i /></span></div>
    </article>
  )
}

function Panel({ title, icon, iconTone = 'cyan', action, children, className = '' }: {
  title: string; icon: React.ReactNode; iconTone?: string; action?: React.ReactNode; children: React.ReactNode; className?: string
}) {
  return <section className={`panel ${className}`}><div className="panel-heading"><div className="panel-title"><span className={`panel-icon ${iconTone}`}>{icon}</span><h2>{title}</h2></div>{action}</div>{children}</section>
}

function PerformanceCard({ points, loading, error }: { points: MetricPoint[]; loading: boolean; error: Error | null }) {
  return (
    <Panel title="Sistem performansı" icon={<Activity size={17} />} className="performance-panel">
      <div className="performance-content">
        <div className="gauges">
          <GaugeItem label="CPU" value={average(points.map((point) => point.cpuUsage))} detail="Ortalama kullanım" tone="cyan" icon={<Cpu size={15} />} />
          <GaugeItem label="Bellek" value={average(points.map((point) => point.memoryUsage))} detail="Ortalama kullanım" tone="purple" icon={<Database size={15} />} />
          <GaugeItem label="Disk" value={average(points.map((point) => point.diskUsage))} detail="Ortalama kullanım" tone="green" icon={<HardDrive size={15} />} />
        </div>
        <div className="performance-chart-wrap">
          <div className="chart-legend"><span><i className="legend-dot cpu" />CPU</span><span><i className="legend-dot memory" />Bellek</span><span><i className="legend-dot disk" />Disk</span></div>
          {error ? <InlineError error={error} /> : loading ? <ChartLoading /> : points.length ? <Suspense fallback={<ChartLoading />}><PerformanceTrendChart points={points} /></Suspense> : <EmptyState title="Henüz metrik yok" message="Sunucular veri göndermeye başladığında performans grafiği burada görüntülenir." compact />}
        </div>
      </div>
    </Panel>
  )
}

function GaugeItem({ label, value, detail, tone, icon }: { label: string; value?: number; detail: string; tone: string; icon: React.ReactNode }) {
  const safeValue = value === undefined ? 0 : Math.min(Math.max(value, 0), 100)
  return (
    <div className={`gauge-item gauge-${tone}`}>
      <div className="gauge-ring" style={{ '--gauge-value': `${safeValue * 3.6}deg` } as React.CSSProperties}><span>{value === undefined ? '—' : `${Math.round(value)}%`}</span></div>
      <strong>{icon}{label}</strong><small>{value === undefined ? 'Veri bekleniyor' : detail}</small>
    </div>
  )
}

function AlertList({ alerts, loading, error, compact = false }: { alerts: AlertItem[]; loading: boolean; error?: Error | null; compact?: boolean }) {
  if (error) return <InlineError error={error} />
  if (loading) return <RowsLoading count={compact ? 3 : 3} />
  if (!alerts.length) return <EmptyState title="Aktif alarm yok" message="Yeni alarmlar oluştuğunda burada listelenecek." compact />
  return <div className={`alert-list ${compact ? 'compact-list' : ''}`}>{alerts.map((alert) => <div className="alert-row" key={alert.id}><span className={`severity-dot severity-${alert.severity.toLowerCase()}`} /><div className="alert-main"><div className="alert-line"><time>{formatTime(alert.occurredAt)}</time><strong>{alert.title}</strong><SeverityBadge value={alert.severity} /></div><small>{alert.serverName || alert.hostname || 'Kaynağı belirtilmemiş'}</small></div></div>)}</div>
}

function ServerList({ servers, loading, error }: { servers: ServerItem[]; loading: boolean; error?: Error | null }) {
  if (error) return <InlineError error={error} />
  if (loading) return <RowsLoading count={4} />
  if (!servers.length) return <EmptyState title="Kayıtlı sunucu yok" message="Collector bağlantısı kurulduğunda sunucu envanteri burada görünür." compact />
  return <div className="server-list">{servers.map((server) => <div className="server-row" key={server.id}><span className={`server-icon ${server.status.toLowerCase()}`}><Monitor size={15} /></span><div className="server-name"><strong>{server.displayName || server.hostname}</strong><small>{server.ipAddress || server.operatingSystem || 'IP bilgisi yok'}</small></div><StatusLabel status={server.status} /><div className="server-load"><span className={`load-track ${usageTone(server.cpuUsage)}`}><i style={{ width: `${server.cpuUsage ?? 0}%` }} /></span><small>{server.cpuUsage === undefined ? '—' : `${Math.round(server.cpuUsage)}%`}</small></div></div>)}</div>
}

function LogAnalysisCard({ logs, loading, error, total, errorCount, warningCount, infoCount }: { logs: LogItem[]; loading: boolean; error?: Error | null; total?: number; errorCount?: number; warningCount?: number; infoCount?: number }) {
  return (
    <Panel title="Log analizi" icon={<FileText size={17} />} action={<Link className="panel-link" to="/logs">Log Explorer <ArrowRight size={14} /></Link>}>
      <div className="log-analysis">
        <div className="log-stats"><strong className="log-total">{total === undefined ? '—' : formatNumber(total)}</strong><span>Toplam log</span><div className="log-levels"><LogLevel label="ERROR" value={errorCount} tone="red" /><LogLevel label="WARN" value={warningCount} tone="amber" /><LogLevel label="INFO" value={infoCount} tone="blue" /></div></div>
        <div className="log-chart">{error ? <InlineError error={error} /> : loading ? <ChartLoading /> : logs.length ? <Suspense fallback={<ChartLoading />}><LogDistributionChart logs={logs} /></Suspense> : <EmptyState title="Log verisi bulunamadı" message="Log alımı başladığında dağılım grafiği oluşturulur." compact />}</div>
      </div>
    </Panel>
  )
}

function LogLevel({ label, value, tone }: { label: string; value?: number; tone: string }) {
  return <div className={`log-level ${tone}`}><span className="level-dot" /><strong>{label}</strong><span>{value === undefined ? '—' : formatNumber(value)}</span></div>
}

function SecurityList({ events, loading, error }: { events: SecurityEvent[]; loading: boolean; error?: Error | null }) {
  if (error) return <InlineError error={error} />
  if (loading) return <RowsLoading count={4} />
  if (!events.length) return <EmptyState title="Güvenlik olayı yok" message="Algılanan olaylar geldikçe bu liste güncellenir." compact />
  return <div className="security-list">{events.slice(0, 5).map((event) => <div className="security-row" key={event.id}><span className={`severity-dot severity-${event.severity.toLowerCase()}`} /><time>{formatTime(event.occurredAt)}</time><strong>{event.description || event.eventType}</strong><span className="security-source">{event.sourceIp || '—'}</span><SeverityBadge value={event.severity} /></div>)}</div>
}

function CoveragePanel({ summary, loading, error }: { summary?: DashboardSummary; loading: boolean; error?: Error | null }) {
  const total = summary?.totalServers ?? 0
  const online = summary?.onlineServers ?? 0
  const percentage = total ? (online / total) * 100 : 0
  return <div className="coverage-panel"><div className="coverage-visual"><div className="coverage-orbit orbit-one" /><div className="coverage-orbit orbit-two" /><div className="coverage-center"><Globe2 size={28} /><span>{loading || error ? '—' : `${Math.round(percentage)}%`}</span></div><span className="coverage-node node-one" /><span className="coverage-node node-two" /><span className="coverage-node node-three" /></div><div className="coverage-detail"><div><span>İzlenen makineler</span><strong>{loading || error ? '—' : formatNumber(total)}</strong></div><div><span>Erişilebilir</span><strong className="green-text">{loading || error ? '—' : formatNumber(online)}</strong></div><div><span>Durum</span><strong className="coverage-status"><i className={`status-dot ${error ? 'offline' : total === online && total > 0 ? 'online' : 'idle'}`} />{error ? 'Veri alınamadı' : total === 0 ? 'Veri bekleniyor' : online === total ? 'Normal' : 'İnceleme gerekli'}</strong></div></div></div>
}

function QuickLinks() {
  return <div className="quick-links"><Link to="/logs"><span><FileText size={17} /></span><strong>Logları incele</strong><small>Filtrele ve ara</small><ArrowRight size={14} /></Link><Link to="/servers"><span><Server size={17} /></span><strong>Sunucular</strong><small>Envanteri görüntüle</small><ArrowRight size={14} /></Link><Link to="/alerts"><span><Bell size={17} /></span><strong>Alarm merkezi</strong><small>Olayları yönet</small><ArrowRight size={14} /></Link></div>
}

function ServersPage() {
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('ALL')
  const query = useQuery({ queryKey: ['servers', search, status], queryFn: ({ signal }) => getServers({ search, status: status === 'ALL' ? undefined : status, limit: 100 }, signal) })
  const filtered = (query.data ?? []).filter((server) => `${server.hostname} ${server.displayName ?? ''} ${server.ipAddress ?? ''}`.toLowerCase().includes(search.toLowerCase()))
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">ALTYAPI ENVANTERİ</p><p className="toolbar-caption">Kayıtlı sunucuların sağlık ve kaynak kullanımı</p></div><div className="resource-controls"><label className="table-search"><Search size={15} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Sunucu ara..." /></label><select className="filter-select" value={status} onChange={(event) => setStatus(event.target.value)} aria-label="Sunucu durumu"><option value="ALL">Tüm durumlar</option><option value="ONLINE">Çevrimiçi</option><option value="OFFLINE">Çevrimdışı</option></select></div></div>{query.error && <ApiErrorBanner error={query.error} />}<Panel title={`Sunucular${query.data ? ` · ${filtered.length}` : ''}`} icon={<Server size={17} />}><div className="table-scroll"><table className="data-table"><thead><tr><th>Sunucu</th><th>IP adresi</th><th>İşletim sistemi</th><th>Durum</th><th>CPU</th><th>Bellek</th><th>Son iletişim</th></tr></thead><tbody>{query.error ? <tr><td colSpan={7}><InlineError error={query.error} /></td></tr> : query.isLoading ? <TableLoading columns={7} /> : filtered.length ? filtered.map((server) => <tr key={server.id}><td><div className="table-primary"><Monitor size={16} /><span>{server.displayName || server.hostname}<small>{server.hostname}</small></span></div></td><td>{server.ipAddress || '—'}</td><td>{server.operatingSystem || '—'}</td><td><StatusLabel status={server.status} /></td><td>{formatPercent(server.cpuUsage)}</td><td>{formatPercent(server.memoryUsage)}</td><td>{formatDateTime(server.lastSeenAt)}</td></tr>) : <EmptyTable columns={7} message={query.data?.length ? 'Aramanızla eşleşen sunucu bulunamadı.' : 'Henüz sunucu kaydı yok. Collector agent bağlandığında makineler burada görünür.'} />}</tbody></table></div></Panel></div>
}

function ProcessesPage() {
  const [search, setSearch] = useState('')
  const query = useQuery({ queryKey: ['processes'], queryFn: ({ signal }) => getProcesses(signal) })
  const processes = (query.data ?? []).filter((process) =>
    `${process.processName} ${process.hostname} ${process.processId}`.toLowerCase().includes(search.toLowerCase()))
  return <div className="page-content resource-page">
    <div className="resource-intro">
      <div><p className="section-kicker">CANLI SÜREÇ GÖRÜNÜMÜ</p><p className="toolbar-caption">Çalışan uygulamalar ve anlık CPU/bellek kullanımı · kullanıcı alanı görünürlüğü</p></div>
      <div className="resource-controls"><label className="table-search"><Search size={15} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Uygulama veya sunucu ara..." /></label></div>
    </div>
    {query.error && <ApiErrorBanner error={query.error} />}
    <Panel title={`Çalışan uygulamalar${query.data ? ` · ${formatNumber(processes.length)}` : ''}`} icon={<Cpu size={17} />}>
      <div className="table-scroll"><table className="data-table"><thead><tr><th>Uygulama</th><th>Sunucu</th><th>PID</th><th>CPU</th><th>Bellek</th><th>Başlangıç</th><th>Anlık görüntü</th></tr></thead><tbody>
        {query.error ? <tr><td colSpan={7}><InlineError error={query.error} /></td></tr>
          : query.isLoading ? <TableLoading columns={7} />
            : processes.length ? processes.map((process) => <tr key={`${process.serverId}-${process.processId}`}>
              <td><div className="table-primary"><Cpu size={16} /><span>{process.processName}</span></div></td>
              <td>{process.hostname}</td><td>{process.processId}</td><td>{formatPercent(process.cpuUsage)}</td>
              <td>{formatBytes(process.memoryBytes)}</td><td>{formatDateTime(process.startedAt)}</td><td>{formatDateTime(process.capturedAt)}</td>
            </tr>)
              : <EmptyTable columns={7} message={query.data?.length ? 'Aramanızla eşleşen uygulama bulunamadı.' : 'Henüz süreç verisi yok. Windows Collector Agent bağlandığında çalışan uygulamalar burada görünür.'} />}
      </tbody></table></div>
    </Panel>
  </div>
}

function LogsPage() {
  const location = useLocation()
  const initialSearch = new URLSearchParams(location.search).get('search') ?? ''
  const [search, setSearch] = useState(initialSearch)
  const [level, setLevel] = useState('ALL')
  const [page, setPage] = useState(0)
  const query = useQuery({ queryKey: ['logs', search, level, page], queryFn: ({ signal }) => getLogs({ search, level: level === 'ALL' ? undefined : level, page, size: 25 }, signal) })
  const exportLogs = () => {
    const rows = query.data?.content ?? []
    if (!rows.length) return
    const csv = ['timestamp,level,source,hostname,service,message', ...rows.map((row) => [row.timestamp, row.level, row.source, row.hostname, row.serviceName, row.message].map(csvCell).join(','))].join('\r\n')
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
    const link = document.createElement('a')
    link.href = url
    link.download = 'noron-logs.csv'
    link.click()
    URL.revokeObjectURL(url)
  }
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">GÜNLÜK KAYITLAR</p><p className="toolbar-caption">Merkezi log arama ve filtreleme</p></div><div className="resource-controls"><label className="table-search wide"><Search size={15} /><input value={search} onChange={(event) => { setSearch(event.target.value); setPage(0) }} placeholder="Mesaj, kaynak, sunucu veya servis ara..." /></label><select className="filter-select" value={level} onChange={(event) => { setLevel(event.target.value); setPage(0) }} aria-label="Log seviyesi"><option value="ALL">Tüm seviyeler</option>{['FATAL', 'ERROR', 'WARN', 'INFO', 'DEBUG'].map((value) => <option key={value} value={value}>{value}</option>)}</select><button className="button-secondary" onClick={exportLogs} disabled={!query.data?.content.length}><Download size={15} />CSV dışa aktar</button></div></div>{query.error && <ApiErrorBanner error={query.error} />}<Panel title={`Log kayıtları${query.data ? ` · ${formatNumber(query.data.totalElements)} sonuç` : ''}`} icon={<FileText size={17} />}><div className="table-scroll"><table className="data-table logs-table"><thead><tr><th>Zaman</th><th>Seviye</th><th>Sunucu</th><th>Kaynak</th><th>Uygulama/servis</th><th>Mesaj</th></tr></thead><tbody>{query.error ? <tr><td colSpan={6}><InlineError error={query.error} /></td></tr> : query.isLoading ? <TableLoading columns={6} /> : query.data?.content.length ? query.data.content.map((log) => <tr key={log.id}><td>{formatDateTime(log.timestamp)}</td><td><SeverityBadge value={log.level} /></td><td>{log.hostname || '—'}</td><td>{log.source ? logSourceLabel(log.source) : '—'}</td><td>{log.serviceName || '—'}</td><td className="log-message-cell" title={log.message}>{log.message}</td></tr>) : <EmptyTable columns={6} message="Bu filtrelerle eşleşen log bulunamadı. Veri geldiğinde kayıtlar burada listelenir." />}</tbody></table></div><Pagination page={page} totalPages={query.data?.totalPages ?? 0} onChange={setPage} /></Panel></div>
}

function AlertsPage({ user }: { user: AuthUser }) {
  const [status, setStatus] = useState('ALL')
  const [busyAlert, setBusyAlert] = useState<string | null>(null)
  const [actionError, setActionError] = useState('')
  const queryClient = useQueryClient()
  const query = useQuery({ queryKey: ['alerts-page', status], queryFn: ({ signal }) => getAlerts({ status: status === 'ALL' ? undefined : status, limit: 100 }, signal) })
  const runAction = async (alert: AlertItem, action: 'acknowledge' | 'resolve') => {
    setBusyAlert(alert.id)
    setActionError('')
    try {
      if (action === 'acknowledge') await acknowledgeAlert(alert.id)
      else await resolveAlert(alert.id)
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['alerts-page'] }),
        queryClient.invalidateQueries({ queryKey: ['dashboard-alerts'] }),
        queryClient.invalidateQueries({ queryKey: ['dashboard-summary'] }),
      ])
    } catch (error) {
      setActionError(error instanceof Error ? error.message : 'Alarm güncellenemedi.')
    } finally {
      setBusyAlert(null)
    }
  }
  const columns = user.role === 'ADMIN' ? 6 : 5
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">OLAY YÖNETİMİ</p><p className="toolbar-caption">Aktif ve geçmiş alarm kayıtları</p></div><div className="resource-controls"><select className="filter-select" value={status} onChange={(event) => setStatus(event.target.value)} aria-label="Alarm durumu"><option value="ALL">Tüm durumlar</option><option value="ACTIVE">Aktif</option><option value="ACKNOWLEDGED">Onaylandı</option><option value="RESOLVED">Çözüldü</option></select></div></div>{query.error && <ApiErrorBanner error={query.error} />}{actionError && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{actionError}</span></div>}<Panel title={`Alarm merkezi${query.data ? ` · ${query.data.length}` : ''}`} icon={<AlertTriangle size={17} />}><div className="table-scroll"><table className="data-table"><thead><tr><th>Öncelik</th><th>Alarm</th><th>Kaynak</th><th>Oluşma zamanı</th><th>Durum</th>{user.role === 'ADMIN' && <th>Aksiyon</th>}</tr></thead><tbody>{query.error ? <tr><td colSpan={columns}><InlineError error={query.error} /></td></tr> : query.isLoading ? <TableLoading columns={columns} /> : query.data?.length ? query.data.map((alert) => <tr key={alert.id}><td><SeverityBadge value={alert.severity} /></td><td><div className="table-primary"><span>{alert.title}<small>{alert.description}</small></span></div></td><td>{alert.serverName || alert.hostname || '—'}</td><td>{formatDateTime(alert.occurredAt)}</td><td><StatusLabel status={alert.status} />{alert.acknowledgedBy && <small className="table-subtext">Onaylayan: {alert.acknowledgedBy}</small>}{alert.resolvedBy && <small className="table-subtext">Çözen: {alert.resolvedBy}</small>}</td>{user.role === 'ADMIN' && <td><div className="alert-actions">{alert.status === 'ACTIVE' && <button className="button-secondary" disabled={busyAlert === alert.id} onClick={() => void runAction(alert, 'acknowledge')}>{busyAlert === alert.id ? '...' : 'Onayla'}</button>}{alert.status !== 'RESOLVED' && <button className="button-secondary" disabled={busyAlert === alert.id} onClick={() => void runAction(alert, 'resolve')}>{busyAlert === alert.id ? '...' : 'Çöz'}</button>}</div></td>}</tr>) : <EmptyTable columns={columns} message="Görüntülenecek alarm yok." />}</tbody></table></div></Panel></div>
}

function SecurityPage() {
  const [eventType, setEventType] = useState('ALL')
  const [severity, setSeverity] = useState('ALL')
  const query = useQuery({ queryKey: ['security-page', eventType, severity], queryFn: ({ signal }) => getSecurityEvents({ limit: 100, eventType: eventType === 'ALL' ? undefined : eventType, severity: severity === 'ALL' ? undefined : severity }, signal) })
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">GÜVENLİK DENETİMİ</p><p className="toolbar-caption">Oturumlar, kullanıcı değişiklikleri, alarmlar ve ayar güncellemeleri</p></div><div className="resource-controls"><select className="filter-select" value={eventType} onChange={(event) => setEventType(event.target.value)} aria-label="Güvenlik olayı türü"><option value="ALL">Tüm olay türleri</option>{['LOGIN_FAILED', 'LOGIN_SUCCESS', 'LOGOUT', 'INITIAL_ADMIN_CREATED', 'USER_CREATED', 'USER_ACCESS_UPDATED', 'PASSWORD_CHANGED', 'MFA_ENABLED', 'MFA_RESET', 'MFA_VERIFICATION_FAILED', 'MFA_RECOVERY_CODE_USED', 'MFA_RECOVERY_CODES_REGENERATED', 'SETTINGS_UPDATED', 'ALERT_ACKNOWLEDGED', 'ALERT_RESOLVED', 'WEBHOOK_SETTINGS_UPDATED', 'WEBHOOK_TEST_SENT', 'WEBHOOK_TEST_FAILED', 'WEBHOOK_RETRIES_REQUESTED'].map((type) => <option key={type} value={type}>{type}</option>)}</select><select className="filter-select" value={severity} onChange={(event) => setSeverity(event.target.value)} aria-label="Güvenlik olayı önemi"><option value="ALL">Tüm önem seviyeleri</option>{['INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((level) => <option key={level} value={level}>{level}</option>)}</select></div></div>{query.error && <ApiErrorBanner error={query.error} />}<Panel title={`Güvenlik denetim izi${query.data ? ` · ${query.data.length}` : ''}`} icon={<ShieldAlert size={17} />} iconTone="purple"><div className="table-scroll"><table className="data-table"><thead><tr><th>Önem</th><th>Olay türü</th><th>Açıklama</th><th>Kaynak IP</th><th>Zaman</th></tr></thead><tbody>{query.error ? <tr><td colSpan={5}><InlineError error={query.error} /></td></tr> : query.isLoading ? <TableLoading columns={5} /> : query.data?.length ? query.data.map((event) => <tr key={event.id}><td><SeverityBadge value={event.severity} /></td><td>{event.eventType}</td><td>{event.description || '—'}</td><td>{event.sourceIp || '—'}</td><td>{formatDateTime(event.occurredAt)}</td></tr>) : <EmptyTable columns={5} message="Bu filtrelerle eşleşen güvenlik olayı yok." />}</tbody></table></div></Panel></div>
}

const rulePresentation: Record<AlertRuleKey, { title: string; description: string; unit: string }> = {
  CPU_USAGE: { title: 'CPU kullanımı', description: 'Sunucu işlemci kullanımı eşiği aştığında alarm üretir.', unit: '%' },
  MEMORY_USAGE: { title: 'Bellek kullanımı', description: 'Sunucu bellek kullanımı eşiği aştığında alarm üretir.', unit: '%' },
  DISK_USAGE: { title: 'Disk kullanımı', description: 'Sunucu disk kullanımı eşiği aştığında alarm üretir.', unit: '%' },
  SERVER_OFFLINE: { title: 'Sunucu çevrimdışı', description: 'Sunucu bu süre boyunca veri göndermezse alarm üretir.', unit: 'sn' },
}

function SettingsPage({ user }: { user: AuthUser }) {
  const queryClient = useQueryClient()
  const [editedSettings, setEditedSettings] = useState<AppSettings | null>(null)
  const [saved, setSaved] = useState(false)
  const query = useQuery({ queryKey: ['settings'], queryFn: ({ signal }) => getSettings(signal) })
  const draft = editedSettings ?? query.data ?? null
  const mutation = useMutation({
    mutationFn: updateSettings,
    onSuccess: (settings) => {
      queryClient.setQueryData(['settings'], settings)
      setEditedSettings(settings)
      setSaved(true)
    },
  })

  const updateRule = (ruleKey: AlertRuleKey, changes: { enabled?: boolean; thresholdValue?: number; severity?: AlertSeverity }) => {
    setSaved(false)
    setEditedSettings((current) => {
      const source = current ?? query.data
      return source ? {
        ...source,
        alertRules: source.alertRules.map((rule) => rule.ruleKey === ruleKey ? { ...rule, ...changes } : rule),
      } : current
    })
  }

  const updateNotification = (changes: { inAppNotificationsEnabled?: boolean; notificationMinimumSeverity?: AlertSeverity }) => {
    setSaved(false)
    setEditedSettings((current) => {
      const source = current ?? query.data
      return source ? { ...source, ...changes } : current
    })
  }

  const canEdit = user.role === 'ADMIN'
  const save = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!draft || !canEdit) return
    mutation.mutate({
      alertRules: draft.alertRules.map(({ ruleKey, enabled, thresholdValue, severity }) => ({ ruleKey, enabled, thresholdValue, severity })),
      inAppNotificationsEnabled: draft.inAppNotificationsEnabled,
      notificationMinimumSeverity: draft.notificationMinimumSeverity,
    })
  }

  return <div className="page-content resource-page">
    <div className="resource-intro"><div><p className="section-kicker">PLATFORM AYARLARI</p><p className="toolbar-caption">Alarm eşikleri ve bildirim kanalı tercihleri</p></div><span className={`settings-role ${canEdit ? 'admin' : ''}`}>{canEdit ? 'Yönetici düzenlemesi' : 'Salt okunur'}</span></div>
    {query.error && <ApiErrorBanner error={query.error} />}
    {mutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{mutation.error.message}</span></div>}
    {saved && <div className="auth-notice" role="status">Ayarlar kaydedildi.</div>}
    {query.isLoading ? <Panel title="Ayarlar yükleniyor" icon={<Settings size={17} />}><RowsLoading count={4} /></Panel> : draft && <form onSubmit={save} className="settings-form">
      <Panel title="Alarm kuralları" icon={<AlertTriangle size={17} />}>
        <div className="settings-rule-list">{draft.alertRules.map((rule) => {
          const presentation = rulePresentation[rule.ruleKey]
          const max = rule.ruleKey === 'SERVER_OFFLINE' ? 3600 : 100
          const min = rule.ruleKey === 'SERVER_OFFLINE' ? 15 : 1
          return <section className="settings-rule" key={rule.ruleKey}>
            <label className="settings-toggle"><input type="checkbox" checked={rule.enabled} disabled={!canEdit} onChange={(event) => updateRule(rule.ruleKey, { enabled: event.target.checked })} /><span><strong>{presentation.title}</strong><small>{presentation.description}</small></span></label>
            <label className="settings-field"><span>Eşik</span><div className="settings-input-wrap"><input type="number" min={min} max={max} value={rule.thresholdValue} disabled={!canEdit} onChange={(event) => updateRule(rule.ruleKey, { thresholdValue: Number(event.target.value) })} /><small>{presentation.unit}</small></div></label>
            <label className="settings-field"><span>Önem</span><select value={rule.severity} disabled={!canEdit} onChange={(event) => updateRule(rule.ruleKey, { severity: event.target.value as AlertSeverity })}>{['INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((value) => <option key={value} value={value}>{value}</option>)}</select></label>
          </section>
        })}</div>
      </Panel>
      <Panel title="Bildirim tercihleri" icon={<Bell size={17} />}>
        <div className="settings-notifications">
          <label className="settings-toggle"><input type="checkbox" checked={draft.inAppNotificationsEnabled} disabled={!canEdit} onChange={(event) => updateNotification({ inAppNotificationsEnabled: event.target.checked })} /><span><strong>Uygulama içi alarm bildirimleri</strong><small>Üst menüdeki zil ve aktif alarm bildirimlerini göster.</small></span></label>
          <label className="settings-field"><span>En düşük bildirim önemi</span><select value={draft.notificationMinimumSeverity} disabled={!canEdit} onChange={(event) => updateNotification({ notificationMinimumSeverity: event.target.value as AlertSeverity })}>{['INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((value) => <option key={value} value={value}>{value}</option>)}</select></label>
        </div>
      </Panel>
      {canEdit && <div className="settings-save-row"><span>Çevrimdışı eşiği 15–3600 saniye, metrik eşikleri %1–100 aralığında olmalıdır.</span><button className="auth-submit settings-save" type="submit" disabled={mutation.isPending}>{mutation.isPending ? 'Kaydediliyor...' : 'Ayarları kaydet'}</button></div>}
    </form>}
    <WebhookSettingsPanel user={user} />
    <PasswordChangePanel />
    <TotpSettingsPanel />
  </div>
}

function PasswordChangePanel() {
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const mutation = useMutation({
    mutationFn: () => changePassword(currentPassword, newPassword),
    onSuccess: () => {
      setCurrentPassword('')
      setNewPassword('')
      setConfirmation('')
    },
  })

  const submit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (newPassword !== confirmation) return
    mutation.mutate()
  }

  return <Panel title="Parola güvenliği" icon={<LockKeyhole size={17} />}>
    <form className="password-change-form" onSubmit={submit}>
      {mutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{mutation.error.message}</span></div>}
      {mutation.isSuccess && <div className="auth-notice" role="status">Parolanız güncellendi.</div>}
      {newPassword !== confirmation && confirmation && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>Yeni parola ve doğrulama eşleşmiyor.</span></div>}
      <div className="password-change-fields">
        <label className="settings-field">Mevcut parola<input type="password" autoComplete="current-password" maxLength={72} required value={currentPassword} onChange={(event) => { setCurrentPassword(event.target.value); mutation.reset() }} /></label>
        <label className="settings-field">Yeni parola<input type="password" autoComplete="new-password" minLength={12} maxLength={72} required value={newPassword} onChange={(event) => { setNewPassword(event.target.value); mutation.reset() }} /></label>
        <label className="settings-field">Yeni parola doğrulama<input type="password" autoComplete="new-password" minLength={12} maxLength={72} required value={confirmation} onChange={(event) => { setConfirmation(event.target.value); mutation.reset() }} /></label>
      </div>
      <div className="settings-save-row"><span>Parola en az 12 karakter olmalı; güvenlik için değişiklik denetim kaydına eklenir.</span><button className="auth-submit settings-save" type="submit" disabled={mutation.isPending || newPassword !== confirmation}>{mutation.isPending ? 'Güncelleniyor...' : 'Parolayı değiştir'}</button></div>
    </form>
  </Panel>
}

function TotpSettingsPanel() {
  const [code, setCode] = useState('')
  const [recoveryCodes, setRecoveryCodes] = useState<string[]>([])
  const status = useQuery({ queryKey: ['mfa-status'], queryFn: ({ signal }) => getMfaStatus(signal) })
  const mutation = useMutation({
    mutationFn: () => regenerateMfaRecoveryCodes(code),
    onSuccess: (codes) => {
      setRecoveryCodes(codes)
      setCode('')
    },
  })

  return <Panel title="Çok faktörlü kimlik doğrulama" icon={<Shield size={17} />}>
    <div className="totp-settings">
      {status.error && <ApiErrorBanner error={status.error} />}
      <p className="webhook-description">{status.data ? status.data.required ? 'TOTP MFA tüm dashboard kullanıcıları için zorunludur.' : 'TOTP MFA isteğe bağlıdır.' : 'MFA durumu yükleniyor.'} {status.data?.enabled ? 'Bu hesapta MFA etkin.' : ''}</p>
      {mutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{mutation.error.message}</span></div>}
      {recoveryCodes.length > 0 && <div className="mfa-recovery-codes">{recoveryCodes.map((item) => <code key={item}>{item}</code>)}</div>}
      <form className="totp-recovery-form" onSubmit={(event) => { event.preventDefault(); mutation.mutate() }}>
        <label className="settings-field">Kurtarma kodlarını yenilemek için authenticator veya kurtarma kodu<input required autoComplete="one-time-code" maxLength={32} value={code} onChange={(event) => { setCode(event.target.value); mutation.reset() }} /></label>
        <button className="button-secondary" type="submit" disabled={mutation.isPending || !status.data?.enabled}>{mutation.isPending ? 'Yenileniyor...' : 'Kurtarma kodlarını yenile'}</button>
      </form>
    </div>
  </Panel>
}

function WebhookSettingsPanel({ user }: { user: AuthUser }) {
  const queryClient = useQueryClient()
  const [providerOverride, setProviderOverride] = useState<WebhookProvider | null>(null)
  const [enabledOverride, setEnabledOverride] = useState<boolean | null>(null)
  const [webhookUrl, setWebhookUrl] = useState('')
  const [saved, setSaved] = useState(false)
  const [retryNotice, setRetryNotice] = useState('')
  const query = useQuery({
    queryKey: ['webhook-settings'],
    queryFn: ({ signal }) => getWebhookSettings(signal),
    refetchInterval: 10_000,
  })
  const canEdit = user.role === 'ADMIN'
  const provider = providerOverride ?? query.data?.provider ?? 'DISCORD'
  const enabled = enabledOverride ?? query.data?.enabled ?? false
  const mutation = useMutation({
    mutationFn: updateWebhookSettings,
    onSuccess: (settings) => {
      queryClient.setQueryData(['webhook-settings'], settings)
      setProviderOverride(settings.provider)
      setEnabledOverride(settings.enabled)
      setWebhookUrl('')
      setSaved(true)
    },
  })
  const testMutation = useMutation({ mutationFn: testWebhook })
  const retryMutation = useMutation({
    mutationFn: retryFailedWebhooks,
    onSuccess: (result) => {
      setRetryNotice(result.message)
      void queryClient.invalidateQueries({ queryKey: ['webhook-settings'] })
    },
  })

  const save = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setSaved(false)
    mutation.mutate({
      enabled,
      provider,
      webhookUrl: webhookUrl.trim() || undefined,
    })
  }
  const clearWebhook = () => {
    setSaved(false)
    mutation.mutate({ enabled: false, clearWebhookUrl: true })
  }
  const test = () => testMutation.mutate()
  const deliveryStatus = query.data?.latestDeliveryStatus ?? 'Henüz bildirim gönderilmedi'

  return <Panel title="Discord / Slack webhook bildirimleri" icon={<Globe2 size={17} />} iconTone="purple">
    <div className="webhook-settings">
      {query.error && <ApiErrorBanner error={query.error} />}
      {mutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{mutation.error.message}</span></div>}
      {testMutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{testMutation.error.message}</span></div>}
      {retryMutation.error && <div className="api-error" role="alert"><AlertTriangle size={17} /><span>{retryMutation.error.message}</span></div>}
      {saved && <div className="auth-notice" role="status">Webhook ayarları kaydedildi.</div>}
      {testMutation.data && <div className="auth-notice" role="status">{testMutation.data.message}</div>}
      {retryNotice && <div className="auth-notice" role="status">{retryNotice}</div>}
      {query.data && !query.data.encryptionKeyAvailable && <div className="api-error" role="alert"><LockKeyhole size={17} /><span>Webhook adresini güvenli saklamak için backend ortamında NORON_WEBHOOK_ENCRYPTION_KEY ayarlanmalı.</span></div>}
      <p className="webhook-description">Alarm açıldığında, onaylandığında veya çözüldüğünde seçtiğiniz kanala bildirim gönderilir. Gizli webhook adresi API yanıtlarında gösterilmez ve veritabanında şifreli saklanır.</p>
      {query.isLoading ? <RowsLoading count={2} /> : <form onSubmit={save} className="webhook-form">
        <label className="settings-toggle"><input type="checkbox" checked={enabled} disabled={!canEdit || !query.data?.encryptionKeyAvailable} onChange={(event) => { setEnabledOverride(event.target.checked); setSaved(false) }} /><span><strong>Harici alarm bildirimlerini etkinleştir</strong><small>Bildirimler başarısız olursa sistem sınırlı aralıklarla yeniden dener.</small></span></label>
        <div className="webhook-fields">
          <label className="settings-field"><span>Sağlayıcı</span><select value={provider} disabled={!canEdit || !query.data?.encryptionKeyAvailable} onChange={(event) => { setProviderOverride(event.target.value as WebhookProvider); setSaved(false) }}><option value="DISCORD">Discord</option><option value="SLACK">Slack</option></select></label>
          <label className="settings-field webhook-url-field"><span>Gizli webhook adresi</span><input type="password" autoComplete="new-password" value={webhookUrl} disabled={!canEdit || !query.data?.encryptionKeyAvailable} placeholder={query.data?.configured ? 'Kayıtlı adres gizlidir; boş bırakılırsa korunur' : 'HTTPS webhook adresini girin'} onChange={(event) => { setWebhookUrl(event.target.value); setSaved(false) }} /></label>
        </div>
        {query.data?.configured && <p className="webhook-configured"><CheckCircle2 size={14} /> Gizli adres kayıtlı · Sağlayıcı: {query.data.provider}</p>}
        {query.data && <p className="webhook-delivery-status">Teslimat: {deliveryStatus} · Bekleyen: {query.data.pendingDeliveries} · Başarısız: {query.data.failedDeliveries}{query.data.latestDeliveryError ? ` · Son hata: ${query.data.latestDeliveryError}` : ''}</p>}
        <div className="settings-save-row webhook-actions">
          <span>Yalnızca Discord ve Slack’in HTTPS webhook alan adları kabul edilir.</span>
          <div className="webhook-buttons">
            {canEdit && <button className="button-secondary" type="button" disabled={!query.data?.configured || !query.data?.encryptionKeyAvailable || testMutation.isPending} onClick={test}>{testMutation.isPending ? 'Test ediliyor...' : 'Test bildirimi gönder'}</button>}
            {canEdit && <button className="button-secondary" type="button" disabled={!query.data?.enabled || !query.data?.encryptionKeyAvailable || !query.data.failedDeliveries || retryMutation.isPending} onClick={() => retryMutation.mutate()}>{retryMutation.isPending ? 'Yeniden kuyruğa alınıyor...' : `Başarısızları yeniden dene${query.data?.failedDeliveries ? ` (${query.data.failedDeliveries})` : ''}`}</button>}
            {canEdit && query.data?.configured && <button className="button-secondary webhook-clear" type="button" disabled={mutation.isPending} onClick={clearWebhook}>Webhook adresini sil</button>}
            {canEdit && <button className="auth-submit settings-save" type="submit" disabled={mutation.isPending || !query.data?.encryptionKeyAvailable}>{mutation.isPending ? 'Kaydediliyor...' : 'Webhook ayarlarını kaydet'}</button>}
          </div>
        </div>
      </form>}
    </div>
  </Panel>
}

function ReportsPage({ range, onRangeChange }: { range: string; onRangeChange: (range: string) => void }) {
  const summary = useQuery({ queryKey: ['report-summary', range], queryFn: ({ signal }) => getDashboardSummary(range, signal) })
  const metrics = useQuery({ queryKey: ['report-metrics', range], queryFn: ({ signal }) => getDashboardMetrics(range, signal) })
  const report = summary.data
  const exportReport = () => {
    if (!report) return
    const header = [
      'record_type', 'timestamp', 'cpu_usage_percent', 'memory_usage_percent', 'disk_usage_percent',
      'total_servers', 'online_servers', 'offline_servers', 'active_alerts', 'critical_alerts',
      'total_logs', 'error_logs', 'warning_logs', 'info_logs', 'average_cpu_percent', 'average_memory_percent',
    ]
    const rows = [
      [
        'summary', report.generatedAt, '', '', '', report.totalServers, report.onlineServers, report.offlineServers,
        report.activeAlerts, report.criticalAlerts, report.totalLogs, report.errorLogs, report.warningLogs,
        report.infoLogs, report.averageCpu, report.averageMemory,
      ],
      ...(metrics.data ?? []).map((point) => [
        'metric', point.recordedAt, point.cpuUsage, point.memoryUsage, point.diskUsage,
        '', '', '', '', '', '', '', '', '', '', '',
      ]),
    ]
    const csv = `\uFEFF${[header, ...rows]
      .map((row) => row.map((value) => csvCell(value == null ? '' : String(value))).join(','))
      .join('\r\n')}`
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
    const link = document.createElement('a')
    link.href = url
    link.download = `noron-report-${range}-${new Date().toISOString().slice(0, 10)}.csv`
    link.click()
    URL.revokeObjectURL(url)
  }
  return (
    <div className="page-content resource-page">
      <div className="resource-intro">
        <div><p className="section-kicker">PERFORMANS RAPORLARI</p><p className="toolbar-caption">Seçili dönem için sistem özeti</p></div>
        <div className="resource-controls">
          <label className="select-wrap"><Clock3 size={15} /><select value={range} onChange={(event) => onRangeChange(event.target.value)} aria-label="Rapor dönemi">{rangeOptions.map((option) => <option key={option.value} value={option.value}>{option.label}</option>)}</select><ChevronDown size={14} /></label>
          <button className="button-secondary" onClick={exportReport} disabled={!report || summary.isLoading}><Download size={15} />CSV dışa aktar</button>
        </div>
      </div>
      {(summary.error || metrics.error) && <ApiErrorBanner error={summary.error ?? metrics.error ?? new Error('Rapor verisi alınamadı.')} />}
      <section className="stats-grid report-stats">
        <StatCard title="Toplam sunucu" value={report?.totalServers} detail="Kayıtlı altyapı" icon={Server} tone="cyan" loading={summary.isLoading} />
        <StatCard title="Çevrimiçi" value={report?.onlineServers} detail="Erişilebilir sunucular" icon={CheckCircle2} tone="green" loading={summary.isLoading} />
        <StatCard title="Log hacmi" value={report?.totalLogs} detail="Seçili dönem" icon={Database} tone="purple" loading={summary.isLoading} />
        <StatCard title="Kritik alarmlar" value={report?.criticalAlerts} detail="Aktif kritik durumlar" icon={AlertTriangle} tone="red" loading={summary.isLoading} />
      </section>
      <Panel title="Kaynak kullanımı eğilimi" icon={<FileBarChart2 size={17} />}>
        <div className="report-chart">
          {metrics.error ? <InlineError error={metrics.error} /> : metrics.isLoading ? <ChartLoading /> : metrics.data?.length ? <Suspense fallback={<ChartLoading />}><ReportTrendChart points={metrics.data} /></Suspense> : <EmptyState title="Rapor için yeterli veri yok" message="Metrik toplama başladığında eğilimler burada gösterilir." compact />}
        </div>
      </Panel>
    </div>
  )
}

function ComingSoonPage({ title, icon, description }: { title: string; icon: React.ReactNode; description: string }) {
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">Nöron PLATFORMU</p><p className="toolbar-caption">{title} modülü</p></div></div><Panel title={title} icon={icon}><div className="coming-soon"><span><LockKeyhole size={22} /></span><strong>Bu modül henüz etkin değil</strong><p>{description}</p><small>Bu ekran örnek veri göstermez; özellik ve API hazır olduğunda kullanılabilir olacaktır.</small></div></Panel></div>
}

function AccessDeniedPage() {
  return <div className="page-content resource-page"><div className="resource-intro"><div><p className="section-kicker">ERİŞİM DENETİMİ</p><p className="toolbar-caption">Yönetici yetkisi gereklidir</p></div></div><Panel title="Erişim kısıtlandı" icon={<LockKeyhole size={17} />}><div className="coming-soon"><span><Shield size={22} /></span><strong>Bu alan yalnızca yöneticilere açıktır</strong><p>Salt okunur görüntüleyici hesabınız kullanıcı yönetimine erişemez.</p></div></Panel></div>
}

function Pagination({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (page: number) => void }) {
  if (totalPages <= 1) return null
  return <div className="pagination"><span>Sayfa {page + 1} / {totalPages}</span><div><button disabled={page === 0} onClick={() => onChange(page - 1)}>Önceki</button><button disabled={page + 1 >= totalPages} onClick={() => onChange(page + 1)}>Sonraki</button></div></div>
}

function StatusLabel({ status }: { status: string }) {
  const normalized = status.toUpperCase()
  const isOnline = normalized === 'ONLINE' || normalized === 'RESOLVED' || normalized === 'ACKNOWLEDGED'
  return <span className={`status-label ${isOnline ? 'positive' : normalized === 'OFFLINE' || normalized === 'ACTIVE' ? 'negative' : 'neutral'}`}><i className={`status-dot ${isOnline ? 'online' : normalized === 'OFFLINE' ? 'offline' : 'idle'}`} />{statusLabel(status)}</span>
}

function SeverityBadge({ value }: { value: string }) {
  const normalized = value.toUpperCase()
  const tone = normalized === 'CRITICAL' || normalized === 'FATAL' || normalized === 'ERROR' ? 'critical' : normalized === 'HIGH' || normalized === 'WARN' || normalized === 'WARNING' ? 'high' : normalized === 'MEDIUM' ? 'medium' : 'info'
  return <span className={`severity-badge ${tone}`}>{severityLabel(normalized)}</span>
}

function ApiErrorBanner({ error }: { error: Error }) {
  return <div className="api-error" role="alert"><AlertTriangle size={17} /><span><strong>API verisi alınamadı.</strong> {error.message}</span><span className="api-error-hint">Backend bağlantısını kontrol edin.</span></div>
}

function InlineError({ error }: { error: Error }) {
  return <div className="inline-error"><AlertTriangle size={16} /><span>{error.message}</span></div>
}

function EmptyState({ title, message, compact = false }: { title: string; message: string; compact?: boolean }) {
  return <div className={`empty-state ${compact ? 'compact-empty' : ''}`}><span className="empty-icon"><Database size={17} /></span><strong>{title}</strong><p>{message}</p></div>
}

function RowsLoading({ count }: { count: number }) {
  return <div className="rows-loading" aria-label="Veriler yükleniyor">{Array.from({ length: count }, (_, index) => <span className="loading-row" key={index}><i /><i /><i /></span>)}</div>
}

function TableLoading({ columns }: { columns: number }) {
  return <tr><td colSpan={columns}><RowsLoading count={4} /></td></tr>
}

function EmptyTable({ columns, message }: { columns: number; message: string }) {
  return <tr><td colSpan={columns}><EmptyState title="Kayıt bulunamadı" message={message} compact /></td></tr>
}

function ChartLoading() {
  return <div className="chart-loading" aria-label="Grafik yükleniyor"><span /><span /><span /><span /><span /><span /><span /><span /><span /></div>
}

function formatNumber(value: number) { return new Intl.NumberFormat('tr-TR').format(value) }
function severityRank(value: string) { return ({ INFO: 0, LOW: 1, MEDIUM: 2, HIGH: 3, CRITICAL: 4 } as Record<string, number>)[value.toUpperCase()] ?? 0 }
function passwordByteLength(value: string) { return new TextEncoder().encode(value).length }
function initials(value: string) { return value.trim().split(/\s+/).slice(0, 2).map((part) => part[0]?.toUpperCase() ?? '').join('') || 'NX' }
function formatBytes(value: number) {
  if (!Number.isFinite(value) || value < 0) return '—'
  if (value < 1024) return `${formatNumber(value)} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let amount = value
  let unitIndex = -1
  do { amount /= 1024; unitIndex += 1 } while (amount >= 1024 && unitIndex < units.length - 1)
  return `${new Intl.NumberFormat('tr-TR', { maximumFractionDigits: 1 }).format(amount)} ${units[unitIndex]}`
}
function logSourceLabel(source: string) {
  const labels: Record<string, string> = { process: 'Süreç', network: 'Ağ', download: 'İndirme', application: 'Uygulama' }
  return labels[source.toLowerCase()] ?? source
}
function formatPercent(value?: number) { return value === undefined ? '—' : `${Math.round(value)}%` }
function average(values: number[]) { return values.length ? values.reduce((total, value) => total + value, 0) / values.length : undefined }
function usageTone(value?: number) { return value === undefined ? 'load-idle' : value >= 85 ? 'load-high' : value >= 65 ? 'load-medium' : 'load-normal' }
function formatTime(value?: string) { if (!value) return '—'; return new Intl.DateTimeFormat('tr-TR', { hour: '2-digit', minute: '2-digit' }).format(new Date(value)) }
function formatDateTime(value?: string | null) { if (!value) return '—'; const date = new Date(value); return Number.isNaN(date.getTime()) ? '—' : new Intl.DateTimeFormat('tr-TR', { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' }).format(date) }
function summaryQueryDate(summary?: DashboardSummary, loading?: boolean) { if (loading && !summary) return 'Güncelleniyor'; if (!summary?.generatedAt) return 'Henüz veri yok'; return `Güncelleme ${formatTime(summary.generatedAt)}` }
function severityLabel(value: string) { return ({ CRITICAL: 'KRİTİK', FATAL: 'FATAL', ERROR: 'HATA', HIGH: 'YÜKSEK', MEDIUM: 'ORTA', LOW: 'DÜŞÜK', INFO: 'BİLGİ', WARN: 'UYARI', WARNING: 'UYARI' } as Record<string, string>)[value] ?? value }
function statusLabel(value: string) { return ({ ONLINE: 'Çevrimiçi', OFFLINE: 'Çevrimdışı', ACTIVE: 'Aktif', ACKNOWLEDGED: 'Onaylandı', RESOLVED: 'Çözüldü' } as Record<string, string>)[value.toUpperCase()] ?? value }
function csvCell(value?: string | null) { return `"${(value ?? '').replaceAll('"', '""')}"` }

export default App
