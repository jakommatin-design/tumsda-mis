import { Component, Suspense, lazy, useCallback, useEffect, useMemo, useRef, useState, type ErrorInfo, type FormEvent, type ReactNode } from 'react';
import {
  Activity,
  ArrowRight,
  Bell,
  CalendarDays,
  Camera,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  CircleAlert,
  Clock3,
  Database,
  Eye,
  EyeOff,
  FileImage,
  HandCoins,
  Languages,
  LogOut,
  Monitor,
  Moon,
  Pencil,
  Plus,
  RefreshCw,
  Search,
  Server,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  Sun,
  Trash2,
  Upload,
  UsersRound,
  Wifi,
  WifiOff,
} from 'lucide-react';
import {
  applyStandardChurchTemplate,
  archiveMember,
  clearAuditEvents,
  createAdminUser,
  createContribution,
  createInitialAdmin,
  createMember,
  downloadDocument,
  forgotPassword,
  getAdminUsers,
  getApiBaseUrl,
  getApiHealth,
  getAuditEvents,
  getAuthStatus,
  getBackupStatus,
  getDocuments,
  getEvents,
  getMemberOrgRoles,
  getMembers,
  getMembersPage,
  getNotifications,
  getOperationsReport,
  getRoleDashboard,
  getSetupStatus,
  recordAttendance,
  refreshAuthSession,
  removeMemberPhoto,
  removeUserAvatar,
  resetPassword,
  revealMemberContact,
  saveApiBaseUrl,
  signIn,
  signOut,
  updateAdminUser,
  updateChurchCurrency,
  updateChurchProfile,
  updateMember,
  uploadMemberPhoto,
  uploadUserAvatar,
  type AdminUser,
  type AdminUserInput,
  type ApiHealth,
  type AuditEvent,
  type AuthSession,
  type AuthStatus,
  type BackupStatus,
  type DashboardResponse,
  type DashboardRole,
  type DocumentRecord,
  type EventRecord,
  type Member,
  type MemberInput,
  type NotificationItem,
  type MemberRoleSummary,
  type OperationsReport,
  type RevealedMemberContact,
  type SetupStatus,
} from './api';
import CommandPalette, { type PaletteEntry } from './components/CommandPalette';
import DataTable, { type DataColumn, type RowAction } from './components/DataTable';
import { ConfirmDialog, ErrorPanel, FormDrawer, PageHeader, StatusChip, useToast } from './components/ui';
import DialogCard from './DialogCard';
import { CHURCH_CURRENCY, formatAmount, formatDate, formatDateTime, humanizeLabel, maskIdNumber, maskPhone } from './format';
import { useI18n } from './i18n';
import { canAccessNavItem, navigationItems } from './navigation';
import { enqueueOutbox, listOutbox, removeOutbox, type OutboxItem } from './offlineStore';
import { getCachedQuery, getPersistentCachedQuery, invalidateQueryPrefix, setCachedQuery } from './queryCache';
import { type WorkspaceId } from './OperationsWorkspace';

const CommunicationsWorkspace = lazy(() => import('./CommunicationsWorkspace'));
const EventsWorkspace = lazy(() => import('./EventsWorkspace'));
const GivingWorkspace = lazy(() => import('./GivingWorkspace'));
const MemberImportDrawer = lazy(() => import('./MemberImportDrawer'));
const OperationsWorkspace = lazy(() => import('./OperationsWorkspace'));

type ConnectionState = 'checking' | 'online' | 'offline';

const CHURCH_LOGO = '/seventh-day-adventist-church.jpg';

const MODULE_PERMISSIONS: Record<string, string[]> = {
  membership: ['members.read'],
  giving: ['giving.read', 'giving.write'],
  finance: ['finance.read', 'finance.write', 'finance.post'],
  expenses: ['expenses.read', 'expenses.write', 'expenses.approve', 'expenses.pay'],
  attendance: ['attendance.read', 'attendance.write'],
  assets: ['assets.read', 'assets.write'],
  ministries: ['ministries.read', 'ministries.write'],
  events: ['events.read', 'events.write'],
  communications: ['ministries.read', 'members.read', 'users.manage'],
  reports: ['reports.read'],
  website: ['cms.read', 'cms.write', 'cms.publish'],
  documents: ['documents.read', 'documents.write'],
  audit: ['audit.read'],
  administration: ['users.manage'],
};

const OPERATIONS_MODULES = ['finance', 'expenses', 'attendance', 'assets', 'ministries', 'reports', 'website', 'documents'] as const;

function isOperationsModule(id: string): id is WorkspaceId {
  return (OPERATIONS_MODULES as readonly string[]).includes(id);
}

export default function App() {
  const { language, setLanguage, t } = useI18n();
  const [activeId, setActiveId] = useState('overview');
  const [filter, setFilter] = useState('');
  const [collapsed, setCollapsed] = useState(() => window.innerWidth < 1280);
  const [paletteOpen, setPaletteOpen] = useState(false);
  const [darkMode, setDarkMode] = useState(() => localStorage.getItem('tumsda-theme') === 'dark');
  const [density, setDensity] = useState<'comfortable' | 'compact'>(() =>
    localStorage.getItem('tumsda-density') === 'compact' ? 'compact' : 'comfortable',
  );
  const [connection, setConnection] = useState<ConnectionState>('checking');
  const [apiHealth, setApiHealth] = useState<ApiHealth | null>(null);
  const [lastChecked, setLastChecked] = useState<Date | null>(null);
  const [session, setSession] = useState<AuthSession | null>(null);
  const [authStatus, setAuthStatus] = useState<AuthStatus | null>(null);
  const [apiBaseUrl, setApiBaseUrl] = useState(() => getApiBaseUrl());
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [notificationsLoading, setNotificationsLoading] = useState(false);
  const [outboxItems, setOutboxItems] = useState<OutboxItem[]>([]);
  const [syncingOutbox, setSyncingOutbox] = useState(false);
  const sidebarSearchRef = useRef<HTMLInputElement>(null);
  const activeItem = navigationItems.find((item) => item.id === activeId) ?? navigationItems[0];

  const checkConnection = useCallback(async (silent = false) => {
    if (!silent) setConnection('checking');
    try {
      const health = await getApiHealth();
      setApiHealth(health);
      setConnection('online');
      if (health.databaseStatus === 'CONNECTED') {
        try {
          setAuthStatus(await getAuthStatus());
        } catch {
          setAuthStatus(null);
        }
      } else {
        setAuthStatus(null);
      }
    } catch {
      setApiHealth(null);
      setAuthStatus(null);
      setConnection('offline');
    } finally {
      setLastChecked(new Date());
    }
  }, []);

  const updateApiAddress = (value: string) => {
    const normalized = saveApiBaseUrl(value);
    setApiBaseUrl(normalized);
    void checkConnection();
    return normalized;
  };

  useEffect(() => {
    if (!session) {
      setNotifications([]);
      setNotificationsOpen(false);
      return;
    }
    const controller = new AbortController();
    setNotificationsLoading(true);
    getNotifications(session.accessToken, controller.signal)
      .then(setNotifications)
      .catch(() => { if (!controller.signal.aborted) setNotifications([]); })
      .finally(() => { if (!controller.signal.aborted) setNotificationsLoading(false); });
    return () => controller.abort();
  }, [session, activeId]);

  const refreshOutbox = useCallback(() => {
    void listOutbox().then(setOutboxItems);
  }, []);

  useEffect(() => {
    refreshOutbox();
    window.addEventListener('tumsda:outbox-changed', refreshOutbox);
    return () => window.removeEventListener('tumsda:outbox-changed', refreshOutbox);
  }, [refreshOutbox]);

  const syncOfflineOutbox = useCallback(async () => {
    if (!session || syncingOutbox || connection !== 'online') return;
    const pending = await listOutbox();
    if (pending.length === 0) return;
    setSyncingOutbox(true);
    let synced = 0;
    try {
      for (const item of pending) {
        if (item.kind === 'CREATE_MEMBER') {
          await createMember(session.accessToken, item.payload as MemberInput);
          await removeOutbox(item.id);
          synced++;
        } else if (item.kind === 'CREATE_CONTRIBUTION') {
          await createContribution(session.accessToken, item.payload as Parameters<typeof createContribution>[1]);
          await removeOutbox(item.id);
          synced++;
        } else if (item.kind === 'MARK_ATTENDANCE') {
          const p = item.payload as { sessionId: string; personId: string; status: 'PRESENT' | 'ABSENT' | 'EXCUSED' };
          await recordAttendance(session.accessToken, p.sessionId, { personId: p.personId, status: p.status });
          await removeOutbox(item.id);
          synced++;
        }
      }
      if (synced > 0) invalidateQueryPrefix('members:');
    } catch {
      // Stop on first error so remaining items stay safely queued for retry.
    } finally {
      setSyncingOutbox(false);
      refreshOutbox();
    }
  }, [session, syncingOutbox, connection, refreshOutbox]);

  useEffect(() => {
    if (connection === 'online' && session && outboxItems.length > 0 && !syncingOutbox) {
      void syncOfflineOutbox();
    }
  }, [connection, session, outboxItems.length, syncingOutbox, syncOfflineOutbox]);

  useEffect(() => {
    const onResize = () => {
      if (window.innerWidth < 1280) setCollapsed(true);
    };
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        setPaletteOpen((current) => !current);
      } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'n') {
        if (!session) return;
        event.preventDefault();
        window.dispatchEvent(new CustomEvent('tumsda:new-record'));
      } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'f') {
        event.preventDefault();
        const dispatched = window.dispatchEvent(new CustomEvent('tumsda:focus-search', { cancelable: true }));
        if (dispatched) sidebarSearchRef.current?.focus();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [session]);

  useEffect(() => {
    if (!session) return;
    const remaining = Math.max(0, new Date(session.expiresAt).getTime() - Date.now());
    let cancelled = false;
    let refreshTimer: number;
    const expiryTimer = window.setTimeout(() => setSession(null), remaining);
    const refresh = async () => {
      try {
        const renewed = await refreshAuthSession(session.refreshToken);
        if (!cancelled) {
          setSession((current) => current?.accessToken === session.accessToken ? renewed : current);
        }
      } catch {
        if (cancelled) return;
        const timeLeft = new Date(session.expiresAt).getTime() - Date.now();
        if (timeLeft <= 0) setSession((current) => current?.accessToken === session.accessToken ? null : current);
        else refreshTimer = window.setTimeout(() => void refresh(), Math.min(10_000, timeLeft));
      }
    };
    refreshTimer = window.setTimeout(() => void refresh(), Math.max(1_000, remaining - 60_000));
    return () => {
      cancelled = true;
      window.clearTimeout(refreshTimer);
      window.clearTimeout(expiryTimer);
    };
  }, [session]);

  useEffect(() => {
    void checkConnection();
    const interval = window.setInterval(() => void checkConnection(true), 30_000);
    return () => window.clearInterval(interval);
  }, [checkConnection]);

  useEffect(() => {
    localStorage.setItem('tumsda-theme', darkMode ? 'dark' : 'light');
  }, [darkMode]);

  useEffect(() => {
    localStorage.setItem('tumsda-density', density);
  }, [density]);

  const visibleItems = session
    ? navigationItems.filter((item) => canAccessNavItem(item, session.permissions))
    : navigationItems;
  const filteredItems = useMemo(() => {
    const query = filter.trim().toLocaleLowerCase();
    return visibleItems.filter((item) => {
      const label = t(item.labelKey, item.label).toLocaleLowerCase();
      return label.includes(query);
    });
  }, [filter, visibleItems, t]);

  const groups = [...new Set(filteredItems.map((item) => item.group))];
  const appVersion = window.tumsdaDesktop?.version ?? '0.1.0';

  const paletteEntries: PaletteEntry[] = useMemo(() => {
    const navEntries: PaletteEntry[] = visibleItems.map((item) => {
      const Icon = item.icon;
      return {
        id: `nav-${item.id}`,
        label: t(item.labelKey, item.label),
        group: t(`nav.group.${item.group}`, item.group),
        hint: item.description,
        icon: <Icon size={16} />,
        onSelect: () => setActiveId(item.id),
      };
    });
    const actionEntries: PaletteEntry[] = [
      {
        id: 'action-theme',
        label: darkMode ? 'Switch to light theme' : 'Switch to dark theme',
        group: 'Actions',
        hint: 'Display preference',
        icon: darkMode ? <Sun size={16} /> : <Moon size={16} />,
        onSelect: () => setDarkMode((current) => !current),
      },
      {
        id: 'action-lang',
        label: language === 'en' ? 'Switch language to Kiswahili' : 'Badili lugha kwenda Kiingereza',
        group: 'Actions',
        hint: 'Language (EN / SW)',
        icon: <Languages size={16} />,
        onSelect: () => setLanguage(language === 'en' ? 'sw' : 'en'),
      },
      {
        id: 'action-recheck',
        label: 'Check server connection',
        group: 'Actions',
        hint: 'Verify connectivity',
        icon: <RefreshCw size={16} />,
        onSelect: () => void checkConnection(),
      },
    ];
    return [...navEntries, ...actionEntries];
  }, [visibleItems, t, darkMode, language, setLanguage, checkConnection]);

  if (connection !== 'offline' && apiHealth?.databaseStatus === 'CONNECTED' && !session) {
    return (
      <AuthGate
        status={authStatus}
        apiBaseUrl={apiBaseUrl}
        onApiAddressSave={updateApiAddress}
        onAuthenticated={(authenticatedSession) => {
          setSession(authenticatedSession);
          void getAuthStatus().then(setAuthStatus).catch(() => setAuthStatus(null));
        }}
      />
    );
  }

  const handleSignOut = async () => {
    if (session) {
      try {
        await signOut(session.accessToken);
      } catch {
        // Clear credential even if server cannot be reached.
      } finally {
        setSession(null);
      }
    }
  };

  return (
    <div className={`app-shell${darkMode ? ' theme-dark' : ''}${density === 'compact' ? ' density-compact' : ''}`}>
      <aside className={`sidebar${collapsed ? ' sidebar-collapsed' : ''}`}>
        <div className="brand-row">
          <div className="brand-mark" aria-hidden="true"><img src={CHURCH_LOGO} alt="" /></div>
          {!collapsed && <div className="brand-copy"><strong>{t('app.title')}</strong><span>{t('app.subtitle')}</span></div>}
        </div>

        {!collapsed && (
          <label className="sidebar-search">
            <Search size={15} />
            <input
              ref={sidebarSearchRef}
              value={filter}
              onChange={(event) => setFilter(event.target.value)}
              placeholder={t('nav.search')}
              aria-label={t('nav.search')}
            />
          </label>
        )}

        <nav className="navigation" aria-label="Main navigation">
          {groups.map((group) => (
            <div className="navigation-group" key={group}>
              {!collapsed && <p className="group-label">{t(`nav.group.${group}`, group)}</p>}
              {filteredItems.filter((item) => item.group === group).map((item) => {
                const Icon = item.icon;
                const label = t(item.labelKey, item.label);
                return (
                  <button
                    type="button"
                    key={item.id}
                    className={`navigation-item${activeId === item.id ? ' navigation-item-active' : ''}`}
                    onClick={() => setActiveId(item.id)}
                    title={collapsed ? label : undefined}
                    aria-current={activeId === item.id ? 'page' : undefined}
                  >
                    <Icon size={18} strokeWidth={1.8} />
                    <span>{label}</span>
                  </button>
                );
              })}
            </div>
          ))}
          {filteredItems.length === 0 && !collapsed && <p className="no-results">No pages match "{filter}".</p>}
        </nav>

        <div className="sidebar-bottom">
          <span className="sidebar-version">{collapsed ? `v${appVersion}` : `v${appVersion}`}</span>
          <button
            type="button"
            className="icon-button sidebar-toggle"
            onClick={() => setCollapsed(!collapsed)}
            aria-label={collapsed ? 'Expand navigation' : 'Collapse navigation'}
            title={collapsed ? 'Expand navigation' : 'Collapse navigation'}
          >
            {collapsed ? <ChevronRight size={17} /> : <ChevronLeft size={17} />}
          </button>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <div className="breadcrumbs">
            <span>{t(`nav.group.${activeItem.group}`, activeItem.group)}</span>
            <ChevronRight size={14} />
            <strong>{t(activeItem.labelKey, activeItem.label)}</strong>
          </div>
          <div className="topbar-actions">
            <button type="button" className="topbar-palette-btn" onClick={() => setPaletteOpen(true)}>
              <Search size={13} />
              <span>{t('topbar.palette')}</span>
            </button>
            {outboxItems.length > 0 && (
              <button
                type="button"
                className="offline-sync-pill"
                disabled={syncingOutbox || connection !== 'online'}
                onClick={() => void syncOfflineOutbox()}
                title="Offline items queued in IndexedDB"
              >
                {syncingOutbox ? 'Syncing…' : `${outboxItems.length} pending offline`}
              </button>
            )}
            <div className={`connection-pill connection-${connection}`} title={lastChecked ? `Checked ${lastChecked.toLocaleTimeString()}` : 'Checking connection'}>
              {connection === 'online' ? <Wifi size={15} /> : connection === 'offline' ? <WifiOff size={15} /> : <RefreshCw className="spin" size={14} />}
              <span>{connection === 'online' ? t('topbar.connected') : connection === 'offline' ? t('topbar.offline') : t('topbar.checking')}</span>
            </div>
            <button type="button" className="icon-button refresh-button" onClick={() => void checkConnection()} aria-label={t('common.refresh')} title={t('common.refresh')}>
              <RefreshCw size={17} />
            </button>
            {session && (
              <div className="notification-anchor">
                <button
                  type="button"
                  className="icon-button notification-bell"
                  onClick={() => setNotificationsOpen((open) => !open)}
                  aria-label="Notifications"
                  aria-expanded={notificationsOpen}
                >
                  <Bell size={17} />
                  {notifications.length > 0 && <span className="notification-badge">{notifications.length > 9 ? '9+' : notifications.length}</span>}
                </button>
                {notificationsOpen && (
                  <div className="notification-popover" role="dialog" aria-label="Notification centre">
                    <div className="notification-popover-head">
                      <strong>Notifications</strong>
                      <span>{notificationsLoading ? 'Updating…' : `${notifications.length} active`}</span>
                    </div>
                    {notifications.length === 0 ? (
                      <p className="notification-empty">Everything is up to date.</p>
                    ) : (
                      <div className="notification-list">
                        {notifications.map((item) => (
                          <button
                            type="button"
                            key={item.id}
                            className={`notification-item notification-item-${item.severity.toLowerCase()}`}
                            onClick={() => {
                              setNotificationsOpen(false);
                              setActiveId(item.targetModule);
                            }}
                          >
                            <strong>{item.title}</strong>
                            <span>{item.detail}</span>
                          </button>
                        ))}
                      </div>
                    )}
                  </div>
                )}
              </div>
            )}
            <span className="topbar-divider" />
            <button
              type="button"
              className="theme-button"
              onClick={() => setDarkMode(!darkMode)}
              aria-label={`Switch to ${darkMode ? 'light' : 'dark'} theme`}
              title={`Switch to ${darkMode ? 'light' : 'dark'} theme`}
            >
              {darkMode ? <Sun size={17} /> : <Moon size={17} />}
            </button>
            {session && (
              <>
                <div className="user-state">
                  <div className="user-state-avatar">
                    {session.avatarUrl ? <img src={session.avatarUrl} alt={session.displayName} /> : session.displayName.slice(0, 1).toUpperCase()}
                  </div>
                  <div><strong>{session.displayName}</strong><span>{session.username}</span></div>
                </div>
                <button type="button" className="icon-button" onClick={() => void handleSignOut()} aria-label={t('topbar.signout')} title={t('topbar.signout')}>
                  <LogOut size={17} />
                </button>
              </>
            )}
          </div>
        </header>

        <div className="page-scroll">
          <div className="page-content">
            {activeId === 'overview' ? (
              <Overview connection={connection} apiHealth={apiHealth} onRetry={() => void checkConnection()} session={session} onNavigate={setActiveId} />
            ) : activeId === 'membership' && session?.permissions.includes('members.read') ? (
              <MembershipErrorBoundary>
                <MembersWorkspace
                  token={session.accessToken}
                  canWrite={session.permissions.includes('members.write')}
                  canReadDocuments={session.permissions.includes('documents.read')}
                  isOffline={connection === 'offline'}
                />
              </MembershipErrorBoundary>
            ) : activeId === 'membership' && session ? (
              <PermissionDeniedState />
            ) : activeId === 'giving' && session?.permissions.some((p) => p === 'giving.read' || p === 'giving.write') ? (
              <Suspense fallback={<div className="surface" style={{ padding: 24 }}>Loading giving workspace…</div>}>
                <GivingWorkspace
                  token={session.accessToken}
                  canRead={session.permissions.includes('giving.read')}
                  canWrite={session.permissions.includes('giving.write')}
                  canReverse={session.permissions.includes('giving.reverse')}
                  canConfigureFinance={session.permissions.includes('finance.write')}
                  canReadMembers={session.permissions.includes('members.read')}
                  canReadMinistries={session.permissions.includes('ministries.read')}
                  onNavigate={setActiveId}
                />
              </Suspense>
            ) : activeId === 'giving' && session ? (
              <PermissionDeniedState permission="giving.read or giving.write" />
            ) : activeId === 'events' && session?.permissions.some((p) => p === 'events.read' || p === 'events.write') ? (
              <Suspense fallback={<div className="surface" style={{ padding: 24 }}>Loading events…</div>}>
                <EventsWorkspace
                  token={session.accessToken}
                  canRead={session.permissions.includes('events.read')}
                  canWrite={session.permissions.includes('events.write')}
                  canReadMinistries={session.permissions.includes('ministries.read')}
                />
              </Suspense>
            ) : activeId === 'events' && session ? (
              <PermissionDeniedState permission="events.read or events.write" />
            ) : activeId === 'communications' && session && session.permissions.some((p) => MODULE_PERMISSIONS.communications.includes(p)) ? (
              <Suspense fallback={<div className="surface" style={{ padding: 24 }}>Loading communications…</div>}>
                <CommunicationsWorkspace token={session.accessToken} permissions={session.permissions} />
              </Suspense>
            ) : activeId === 'communications' && session ? (
              <PermissionDeniedState permission="ministries.read or members.read" />
            ) : activeId === 'audit' && session?.permissions.includes('audit.read') ? (
              <AuditWorkspace token={session.accessToken} canClear={session.permissions.includes('users.manage')} />
            ) : activeId === 'audit' && session ? (
              <PermissionDeniedState permission="audit.read" />
            ) : isOperationsModule(activeId) && session && canAccessNavItem(activeItem, session.permissions) ? (
              <Suspense fallback={<div className="surface" style={{ padding: 24 }}>Loading workspace…</div>}>
                <OperationsWorkspace moduleId={activeId} token={session.accessToken} permissions={session.permissions} onNavigate={setActiveId} />
              </Suspense>
            ) : isOperationsModule(activeId) && session ? (
              <PermissionDeniedState permission={MODULE_PERMISSIONS[activeId].join(' or ')} />
            ) : activeId === 'administration' && session?.permissions.includes('users.manage') ? (
              <UserAdministrationWorkspace token={session.accessToken} currentUserId={session.userId} />
            ) : activeId === 'administration' && session ? (
              <PermissionDeniedState permission="users.manage" />
            ) : activeId === 'settings' ? (
              <SettingsWorkspace
                darkMode={darkMode}
                onDarkModeChange={setDarkMode}
                connection={connection}
                apiHealth={apiHealth}
                apiBaseUrl={apiBaseUrl}
                onApiAddressSave={updateApiAddress}
                session={session}
                appVersion={appVersion}
                density={density}
                onDensityChange={setDensity}
                onCheckConnection={() => void checkConnection()}
                lastChecked={lastChecked}
                onAvatarChanged={(avatarUrl) => setSession((cur) => cur ? { ...cur, avatarUrl } : cur)}
              />
            ) : (
              <ModuleEmptyState item={activeItem} />
            )}

            <footer className="page-footer">
              <span>TUMSDA Church Management</span>
              <span>{connection === 'online' ? 'Connected to church server' : 'Server offline'}</span>
            </footer>
          </div>
        </div>
      </main>

      <CommandPalette open={paletteOpen} entries={paletteEntries} onClose={() => setPaletteOpen(false)} />
    </div>
  );
}

function AuthGate({
  status,
  apiBaseUrl,
  onApiAddressSave,
  onAuthenticated,
}: {
  status: AuthStatus | null;
  apiBaseUrl: string;
  onApiAddressSave: (value: string) => string;
  onAuthenticated: (session: AuthSession) => void;
}) {
  const [mode, setMode] = useState<'login' | 'setup' | 'forgot' | 'reset'>(status?.setupRequired ? 'setup' : 'login');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [resetNotice, setResetNotice] = useState('');
  const [resetIdentifier, setResetIdentifier] = useState('');
  const [addressDraft, setAddressDraft] = useState(apiBaseUrl);
  const [addressError, setAddressError] = useState('');
  const [addressNotice, setAddressNotice] = useState('');

  useEffect(() => {
    if (status && !status.setupRequired) setMode('login');
  }, [status]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    setResetNotice('');
    try {
      if (mode === 'forgot') {
        const identifier = String(form.get('identifier') ?? '').trim();
        const res = await forgotPassword(identifier);
        setResetIdentifier(identifier);
        setResetNotice(res.message);
        setMode('reset');
        return;
      }
      if (mode === 'reset') {
        const res = await resetPassword({
          identifier: String(form.get('identifier') ?? resetIdentifier).trim(),
          code: String(form.get('code') ?? '').trim(),
          newPassword: String(form.get('newPassword') ?? ''),
        });
        setResetNotice(res.message);
        setMode('login');
        return;
      }
      const authenticated = mode === 'setup'
        ? await createInitialAdmin({
            setupToken: String(form.get('setupToken')),
            churchCode: String(form.get('churchCode')),
            churchName: String(form.get('churchName')),
            username: String(form.get('username')),
            displayName: String(form.get('displayName')),
            password: String(form.get('password')),
          })
        : await signIn(String(form.get('username')), String(form.get('password')));
      onAuthenticated(authenticated);
    } catch (submitError) {
      setError(submitError instanceof Error ? submitError.message : 'Sign-in failed. Try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="auth-page">
      <section className="auth-card">
        <div className="auth-brand">
          <span className="brand-mark"><img src={CHURCH_LOGO} alt="Seventh-day Adventist Church emblem" /></span>
          <div><strong>TUMSDA MIS</strong><span>Church workspace</span></div>
        </div>
        <p className="eyebrow">ACCOUNT ACCESS</p>
        <h1>{mode === 'setup' ? 'Set up your workspace' : mode === 'forgot' ? 'Reset password' : mode === 'reset' ? 'Enter reset code' : 'Welcome back'}</h1>
        <p className="auth-description">
          {mode === 'setup'
            ? 'Create the first administrator account for this church database.'
            : mode === 'forgot'
              ? 'Enter your username or account email to receive a 6-digit reset code.'
              : mode === 'reset'
                ? 'Enter the 6-digit code sent to your email and choose a new password.'
                : 'Sign in with your account to access church records.'}
        </p>
        {status === null ? (
          <div className="form-message" role="status">Checking workspace setup…</div>
        ) : status.setupRequired && !status.setupEnabled ? (
          <div className="form-message form-message-error" role="alert">
            Initial setup is disabled. Contact your administrator to enable the one-time setup token.
          </div>
        ) : (
          <form className="auth-form" onSubmit={submit}>
            {mode === 'setup' && status.setupRequired && (
              <>
                <label>One-time setup token<input name="setupToken" type="password" autoComplete="off" required minLength={32} maxLength={256} /></label>
                <div className="form-two-column">
                  <label>Church code<input name="churchCode" required minLength={2} maxLength={40} pattern="[A-Za-z0-9_-]+" /></label>
                  <label>Church name<input name="churchName" required maxLength={200} /></label>
                </div>
              </>
            )}
            {mode === 'forgot' ? (
              <label>Username or email<input name="identifier" required maxLength={255} defaultValue={resetIdentifier} /></label>
            ) : mode === 'reset' ? (
              <>
                <label>Username or email<input name="identifier" required maxLength={255} defaultValue={resetIdentifier} /></label>
                <label>6-digit reset code<input name="code" required minLength={4} maxLength={32} autoComplete="one-time-code" /></label>
                <label>New password (12+ chars)<input name="newPassword" type="password" required minLength={12} maxLength={128} autoComplete="new-password" /></label>
              </>
            ) : (
              <>
                <label>Username<input name="username" autoComplete="username" required minLength={3} maxLength={120} pattern="[A-Za-z0-9][A-Za-z0-9._-]*" /></label>
                {mode === 'setup' && <label>Display name<input name="displayName" autoComplete="name" required maxLength={200} /></label>}
                <label>Password<input name="password" type="password" autoComplete={mode === 'setup' ? 'new-password' : 'current-password'} required minLength={mode === 'setup' ? 12 : 1} maxLength={128} /></label>
              </>
            )}
            {resetNotice && <div className="form-message" role="status">{resetNotice}</div>}
            {error && <div className="form-message form-message-error" role="alert">{error}</div>}
            <button className="primary-button auth-submit" type="submit" disabled={busy}>
              {busy ? 'Please wait…' : mode === 'setup' ? 'Create administrator' : mode === 'forgot' ? 'Send reset code' : mode === 'reset' ? 'Update password' : 'Sign in'}
            </button>
          </form>
        )}
        {(mode === 'login' || mode === 'forgot' || mode === 'reset') && (
          <button
            className="auth-switch"
            type="button"
            onClick={() => { setMode(mode === 'login' ? 'forgot' : 'login'); setError(''); setResetNotice(''); }}
          >
            {mode === 'login' ? 'Forgot password? Reset via email' : 'Back to sign in'}
          </button>
        )}
        {status?.setupRequired && status.setupEnabled && (
          <button className="auth-switch" type="button" onClick={() => { setMode(mode === 'setup' ? 'login' : 'setup'); setError(''); }}>
            {mode === 'setup' ? 'Already have an account? Sign in' : 'Create the first administrator'}
          </button>
        )}
        <form
          className="api-address-form"
          onSubmit={(event) => {
            event.preventDefault();
            setAddressError('');
            setAddressNotice('');
            try {
              const savedAddress = onApiAddressSave(addressDraft);
              setAddressDraft(savedAddress);
              setAddressNotice('Server address saved. Checking connection.');
            } catch (saveError) {
              setAddressError(saveError instanceof Error ? saveError.message : 'Could not save server address.');
            }
          }}
        >
          <label>Server address<input value={addressDraft} onChange={(event) => setAddressDraft(event.target.value)} aria-describedby="api-address-help" /></label>
          <span id="api-address-help" className="api-address-help">Remote connections must use HTTPS.</span>
          {addressError && <span className="form-message form-message-error" role="alert">{addressError}</span>}
          {addressNotice && <span className="form-message" role="status">{addressNotice}</span>}
          <button className="secondary-button" type="submit">Save server address</button>
        </form>
        <p className="auth-security"><ShieldCheck size={15} /> Sessions stay in memory only and expire automatically after inactivity.</p>
      </section>
    </main>
  );
}

class MembershipErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError(): { failed: boolean } { return { failed: true }; }
  componentDidCatch(error: Error, errorInfo: ErrorInfo) {
    console.error('Membership workspace failed to render.', error, errorInfo);
  }
  render() {
    if (this.state.failed) {
      return (
        <section className="members-workspace surface" role="alert">
          <h2>Members could not be displayed</h2>
          <p>Reload the application and try again.</p>
          <button type="button" className="secondary-button" onClick={() => window.location.reload()}>Reload app</button>
        </section>
      );
    }
    return this.props.children;
  }
}

function MembersWorkspace({
  token,
  canWrite,
  canReadDocuments,
  isOffline = false,
}: {
  token: string;
  canWrite: boolean;
  canReadDocuments: boolean;
  isOffline?: boolean;
}) {
  const { pushToast } = useToast();
  const [members, setMembers] = useState<Member[]>([]);
  const [memberOffset, setMemberOffset] = useState(0);
  const [memberTotal, setMemberTotal] = useState(0);
  const [hasMoreMembers, setHasMoreMembers] = useState(false);
  const [selectedMember, setSelectedMember] = useState<Member | null>(null);
  const [selectedMemberDocuments, setSelectedMemberDocuments] = useState<DocumentRecord[]>([]);
  const [selectedMemberRoles, setSelectedMemberRoles] = useState<MemberRoleSummary[]>([]);
  const [memberDetailsLoading, setMemberDetailsLoading] = useState(false);
  const [memberDetailsError, setMemberDetailsError] = useState('');
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [formOpen, setFormOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [revealedMap, setRevealedMap] = useState<Record<string, RevealedMemberContact>>({});
  const [versionConflict, setVersionConflict] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editingMember, setEditingMember] = useState<Member | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<Member | null>(null);
  const [photoFile, setPhotoFile] = useState<File | null>(null);
  const [cameraOpen, setCameraOpen] = useState(false);
  const [cameraBusy, setCameraBusy] = useState(false);
  const videoRef = useRef<HTMLVideoElement>(null);
  const cameraStream = useRef<MediaStream | null>(null);
  const searchInputRef = useRef<HTMLInputElement>(null);
  const [memberDocuments, setMemberDocuments] = useState<DocumentRecord[]>([]);
  const [documentsLoading, setDocumentsLoading] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const [draft, setDraft] = useState<MemberInput>({ firstName: '', lastName: '', baptismStatus: 'UNCONFIRMED' });

  useEffect(() => {
    const onNew = () => { if (canWrite) startCreate(); };
    const onSearch = () => searchInputRef.current?.focus();
    window.addEventListener('tumsda:new-record', onNew);
    window.addEventListener('tumsda:focus-search', onSearch);
    return () => {
      window.removeEventListener('tumsda:new-record', onNew);
      window.removeEventListener('tumsda:focus-search', onSearch);
    };
  }, [canWrite]);

  useEffect(() => {
    setMemberOffset(0);
  }, [search]);

  useEffect(() => {
    const cacheKey = `members:${search}:${memberOffset}`;
    const cached = getCachedQuery<{ members: Member[]; totalCount: number; hasMore: boolean }>(cacheKey, 25_000);
    if (cached) {
      setMembers(cached.data.members);
      setMemberTotal(cached.data.totalCount);
      setHasMoreMembers(cached.data.hasMore);
      if (!cached.isStale && refreshKey === 0) {
        setLoading(false);
        return;
      }
    }
    const controller = new AbortController();
    if (!cached) setLoading(true);
    setError('');
    const timer = window.setTimeout(() => {
      void getMembersPage(token, { search, offset: memberOffset, limit: 50 }, controller.signal)
        .then((page) => {
          setMembers(page.members);
          setMemberTotal(page.totalCount);
          setHasMoreMembers(page.hasMore);
          setCachedQuery(cacheKey, { members: page.members, totalCount: page.totalCount, hasMore: page.hasMore });
        })
        .catch(async (loadError: unknown) => {
          if (controller.signal.aborted) return;
          const offlineCached = await getPersistentCachedQuery<{ members: Member[]; totalCount: number; hasMore: boolean }>(cacheKey);
          if (offlineCached) {
            setMembers(offlineCached.members);
            setMemberTotal(offlineCached.totalCount);
            setHasMoreMembers(offlineCached.hasMore);
          } else {
            setError(loadError instanceof Error ? loadError.message : 'Could not load member records.');
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) setLoading(false);
        });
    }, search ? 240 : 0);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [token, search, memberOffset, refreshKey]);

  useEffect(() => {
    if (!selectedMember) {
      setSelectedMemberDocuments([]);
      setSelectedMemberRoles([]);
      setMemberDetailsLoading(false);
      return;
    }
    const controller = new AbortController();
    getMemberOrgRoles(token, selectedMember.id, controller.signal)
      .then(setSelectedMemberRoles)
      .catch(() => { if (!controller.signal.aborted) setSelectedMemberRoles([]); });
    if (!canReadDocuments) {
      setSelectedMemberDocuments([]);
      setMemberDetailsLoading(false);
      return () => controller.abort();
    }
    setMemberDetailsLoading(true);
    setMemberDetailsError('');
    void getDocuments(token, { memberId: selectedMember.id }, controller.signal)
      .then(setSelectedMemberDocuments)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setMemberDetailsError(failure instanceof Error ? failure.message : 'Could not load linked member documents.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setMemberDetailsLoading(false);
      });
    return () => controller.abort();
  }, [token, selectedMember?.id, canReadDocuments]);

  useEffect(() => () => {
    cameraStream.current?.getTracks().forEach((track) => track.stop());
  }, []);

  useEffect(() => {
    if (cameraOpen && videoRef.current && cameraStream.current) videoRef.current.srcObject = cameraStream.current;
  }, [cameraOpen]);

  const stopCamera = () => {
    cameraStream.current?.getTracks().forEach((track) => track.stop());
    cameraStream.current = null;
    setCameraOpen(false);
  };

  const startCamera = async () => {
    setDrawerError('');
    if (!navigator.mediaDevices?.getUserMedia) {
      setDrawerError('Camera capture is unavailable here. Choose an image file instead.');
      return;
    }
    setCameraBusy(true);
    try {
      cameraStream.current = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: 'user', width: { ideal: 1280 }, height: { ideal: 1280 } },
        audio: false,
      });
      setCameraOpen(true);
    } catch {
      setDrawerError('Camera access was denied or no camera was detected.');
    } finally {
      setCameraBusy(false);
    }
  };

  const capturePhoto = () => {
    const video = videoRef.current;
    if (!video || video.readyState < HTMLMediaElement.HAVE_CURRENT_DATA) {
      setDrawerError('Wait for the camera preview before capturing.');
      return;
    }
    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
    const context = canvas.getContext('2d');
    if (!context) { setDrawerError('Could not access image canvas.'); return; }
    context.drawImage(video, 0, 0, canvas.width, canvas.height);
    canvas.toBlob((blob) => {
      if (!blob) { setDrawerError('Could not capture photo.'); return; }
      setPhotoFile(new File([blob], `member-profile-${Date.now()}.jpg`, { type: 'image/jpeg' }));
      setDrawerError('');
      stopCamera();
    }, 'image/jpeg', 0.9);
  };

  const closeForm = () => {
    stopCamera();
    setFormOpen(false);
  };

  const startCreate = () => {
    setEditingId(null);
    setEditingMember(null);
    setPhotoFile(null);
    setMemberDocuments([]);
    setDraft({ firstName: '', lastName: '', baptismStatus: 'UNCONFIRMED' });
    setDrawerError('');
    setFormOpen(true);
  };

  const startEdit = (member: Member) => {
    setEditingId(member.id);
    setEditingMember(member);
    setPhotoFile(null);
    setMemberDocuments([]);
    if (canReadDocuments) {
      setDocumentsLoading(true);
      void getDocuments(token, { memberId: member.id })
        .then(setMemberDocuments)
        .catch((failure: unknown) => setDrawerError(failure instanceof Error ? failure.message : 'Could not load member documents.'))
        .finally(() => setDocumentsLoading(false));
    }
    setDraft({
      firstName: member.firstName,
      middleName: member.middleName ?? '',
      lastName: member.lastName,
      preferredName: member.preferredName ?? '',
      phone: member.phone ?? '',
      email: member.email ?? '',
      address: member.address ?? '',
      membershipNumber: member.membershipNumber ?? '',
      membershipDate: member.membershipDate ?? '',
      baptismStatus: member.baptismStatus,
      baptismDate: member.baptismDate ?? '',
      birthDate: member.birthDate ?? '',
      graduationDate: member.graduationDate ?? '',
    });
    setDrawerError('');
    setVersionConflict(false);
    setFormOpen(true);
  };

  const revealMember = async (member: Member) => {
    if (revealedMap[member.id]) {
      setRevealedMap((curr) => {
        const next = { ...curr };
        delete next[member.id];
        return next;
      });
      return;
    }
    try {
      const contact = await revealMemberContact(token, member.id);
      setRevealedMap((curr) => ({ ...curr, [member.id]: contact }));
    } catch (failure: unknown) {
      pushToast({ message: failure instanceof Error ? failure.message : 'Could not reveal contact details.', tone: 'error' });
    }
  };

  const reloadEditingMember = async () => {
    if (!editingId) return;
    setSaving(true);
    try {
      const freshList = await getMembers(token, editingMember?.firstName ?? '');
      const fresh = freshList.find((m) => m.id === editingId);
      if (fresh) {
        startEdit(fresh);
        setRefreshKey((k) => k + 1);
      }
    } catch {
      setDrawerError('Could not reload the latest record.');
    } finally {
      setSaving(false);
    }
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setDrawerError('');
    setVersionConflict(false);
    const payload = Object.fromEntries(Object.entries(draft).filter(([, value]) => value !== '')) as MemberInput;
    if (editingId && editingMember?.version !== undefined) {
      payload.expectedVersion = editingMember.version;
    }
    if (!editingId && (isOffline || (typeof navigator !== 'undefined' && !navigator.onLine))) {
      await enqueueOutbox('CREATE_MEMBER', `New member: ${payload.firstName} ${payload.lastName}`, payload);
      closeForm();
      pushToast({ message: 'Saved offline. Will upload automatically when internet returns.', tone: 'info' });
      setSaving(false);
      return;
    }
    try {
      let savedMember = editingId
        ? await updateMember(token, editingId, payload)
        : await createMember(token, payload);
      setEditingId(savedMember.id);
      setEditingMember(savedMember);
      if (photoFile) {
        try {
          savedMember = await uploadMemberPhoto(token, savedMember.id, photoFile);
          setEditingMember(savedMember);
          setPhotoFile(null);
        } catch (failure) {
          setDrawerError(`Member saved, but photo upload failed: ${failure instanceof Error ? failure.message : 'Upload failed.'}`);
          setRefreshKey((key) => key + 1);
          setSaving(false);
          return;
        }
      }
      closeForm();
      invalidateQueryPrefix('members:');
      pushToast({ message: editingId ? 'Member details updated.' : 'Member registered.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (saveError) {
      const msg = saveError instanceof Error ? saveError.message : 'Could not save this member.';
      if (msg.toLowerCase().includes('changed by another user')) {
        setVersionConflict(true);
      }
      setDrawerError(msg);
    } finally {
      setSaving(false);
    }
  };

  const clearMemberPhoto = async () => {
    if (!editingMember) return;
    setSaving(true);
    setDrawerError('');
    try {
      const updated = await removeMemberPhoto(token, editingMember.id);
      setEditingMember(updated);
      pushToast({ message: 'Profile photo removed.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not remove the profile photo.');
    } finally {
      setSaving(false);
    }
  };

  const confirmArchive = async () => {
    if (!archiveTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await archiveMember(token, archiveTarget.id);
      setArchiveTarget(null);
      invalidateQueryPrefix('members:');
      pushToast({ message: `${archiveTarget.firstName} ${archiveTarget.lastName} archived.`, tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (archiveError) {
      setDrawerError(archiveError instanceof Error ? archiveError.message : 'Could not archive this member.');
    } finally {
      setSaving(false);
    }
  };

  const columns: DataColumn<Member>[] = useMemo(() => [
    {
      key: 'name',
      header: 'Member',
      sortValue: (m) => `${m.lastName} ${m.firstName}`,
      render: (member) => (
        <div className="member-name-cell">
          <span className="member-list-avatar">
            {member.profilePhotoUrl ? <img src={member.profilePhotoUrl} alt="" /> : `${member.firstName.slice(0, 1)}${member.lastName.slice(0, 1)}`}
          </span>
          <span>
            <strong>{[member.firstName, member.middleName, member.lastName].filter(Boolean).join(' ')}</strong>
            <small>{member.preferredName || 'View profile'}</small>
          </span>
        </div>
      ),
    },
    {
      key: 'membershipNumber',
      header: 'Membership no.',
      sortValue: (m) => m.membershipNumber ?? '',
      render: (m) => {
        const revealed = revealedMap[m.id];
        return revealed
          ? (revealed.membershipNumber || '—')
          : (m.membershipNumber ? maskIdNumber(m.membershipNumber) : '—');
      },
    },
    {
      key: 'contact',
      header: 'Contact',
      sortValue: (m) => m.phone ?? m.email ?? '',
      render: (m) => {
        const revealed = revealedMap[m.id];
        return (
          <div className="masked-contact-cell">
            <div>
              <strong>{revealed ? (revealed.phone || 'No phone') : (m.phone ? maskPhone(m.phone) : 'No phone')}</strong>
              <span>{m.email || 'No email'}</span>
            </div>
            {(m.phone || m.membershipNumber) && (
              <button
                type="button"
                className="icon-button"
                title={revealed ? 'Hide details' : 'Reveal contact & ID (audited)'}
                aria-label={revealed ? 'Hide details' : 'Reveal contact & ID'}
                onClick={(e) => { e.stopPropagation(); void revealMember(m); }}
              >
                {revealed ? <EyeOff size={14} /> : <Eye size={14} />}
              </button>
            )}
          </div>
        );
      },
    },
    {
      key: 'baptism',
      header: 'Baptism',
      sortValue: (m) => m.baptismStatus,
      render: (m) => (
        <StatusChip
          label={humanizeLabel(m.baptismStatus)}
          tone={m.baptismStatus === 'BAPTIZED' ? 'success' : m.baptismStatus === 'NOT_BAPTIZED' ? 'warning' : 'neutral'}
        />
      ),
    },
    {
      key: 'status',
      header: 'Status',
      sortValue: (m) => m.status ?? '',
      render: (m) => <StatusChip label={humanizeLabel(m.status, 'Active')} tone="info" />,
    },
  ], [revealedMap]);

  const rowActions: RowAction<Member>[] = useMemo(() => [
    { label: 'View profile', icon: <UsersRound size={14} />, onClick: (m) => { setSelectedMember(m); setMemberDetailsError(''); } },
    ...(canWrite
      ? [
          { label: 'Edit member', icon: <Pencil size={14} />, onClick: startEdit },
          { label: 'Archive member', icon: <Trash2 size={14} />, danger: true, onClick: (m: Member) => { setDrawerError(''); setArchiveTarget(m); } },
        ]
      : []),
  ], [canWrite]);

  return (
    <section className="members-workspace surface">
      <PageHeader
        eyebrow="PEOPLE"
        title="Members"
        description="Search and manage church member profiles, membership details and photos."
        actions={
          <div className="giving-toolbar-actions">
            <button type="button" className="secondary-button" onClick={() => setRefreshKey((k) => k + 1)} disabled={loading}>
              <RefreshCw size={14} /> Refresh
            </button>
            {canWrite && (
              <>
                <button type="button" className="secondary-button" onClick={() => setImportOpen(true)}>
                  <Upload size={15} /> Import CSV / Excel
                </button>
                <button type="button" className="primary-button" onClick={startCreate}>
                  <Plus size={16} /> Add member
                </button>
              </>
            )}
          </div>
        }
      />

      <label className="member-search">
        <Search size={16} />
        <input
          ref={searchInputRef}
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          placeholder="Search name, phone or email"
          aria-label="Search member records"
        />
      </label>

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      <FormDrawer
        open={formOpen}
        wide
        eyebrow="MEMBER PROFILE"
        title={editingId ? 'Edit member' : 'Add member'}
        description="Contact details, church membership and baptism status."
        error={drawerError}
        onClose={closeForm}
      >
        <form className="member-form" onSubmit={submit}>
          {versionConflict && (
            <div className="mpesa-warning-banner danger" role="alert">
              <span>This member was updated elsewhere.</span>
              <button type="button" className="secondary-button step-action-btn" onClick={() => void reloadEditingMember()}>
                Reload latest record
              </button>
            </div>
          )}
          <div className="member-profile-banner">
            <div className="member-photo-preview">
              {editingMember?.profilePhotoUrl ? (
                <img src={editingMember.profilePhotoUrl} alt="Member profile" />
              ) : (
                <span>{draft.firstName?.slice(0, 1) || 'M'}{draft.lastName?.slice(0, 1) || ''}</span>
              )}
            </div>
            <div>
              <strong>Profile photo</strong>
              <span>Camera or JPEG/PNG file up to 5 MB.</span>
              {photoFile && <small>Selected: {photoFile.name}</small>}
            </div>
            {canWrite && (
              <div className="member-photo-tools">
                <button type="button" className="secondary-button" onClick={() => void startCamera()} disabled={cameraBusy}>
                  <Camera size={14} /> {cameraBusy ? 'Opening…' : 'Take photo'}
                </button>
                <label className="secondary-button member-photo-action">
                  <FileImage size={14} /> Choose image
                  <input type="file" accept="image/jpeg,image/png" capture="user" onChange={(event) => setPhotoFile(event.target.files?.[0] ?? null)} />
                </label>
              </div>
            )}
            {editingMember?.profilePhotoUrl && canWrite && (
              <button type="button" className="text-action" onClick={() => void clearMemberPhoto()} disabled={saving}>Remove photo</button>
            )}
          </div>

          {cameraOpen && (
            <div className="camera-capture-panel">
              <video ref={videoRef} autoPlay muted playsInline aria-label="Live member photo preview" />
              <div>
                <span>Camera preview</span>
                <button type="button" className="primary-button" onClick={capturePhoto}>Capture</button>
                <button type="button" className="secondary-button" onClick={stopCamera}>Cancel</button>
              </div>
            </div>
          )}

          <div className="member-form-grid">
            <label>First name *<input required maxLength={100} value={draft.firstName} onChange={(event) => setDraft({ ...draft, firstName: event.target.value })} /></label>
            <label>Middle name<input maxLength={100} value={draft.middleName ?? ''} onChange={(event) => setDraft({ ...draft, middleName: event.target.value })} /></label>
            <label>Last name *<input required maxLength={100} value={draft.lastName} onChange={(event) => setDraft({ ...draft, lastName: event.target.value })} /></label>
            <label>Preferred name<input maxLength={100} value={draft.preferredName ?? ''} onChange={(event) => setDraft({ ...draft, preferredName: event.target.value })} /></label>
            <label>Phone<input maxLength={50} value={draft.phone ?? ''} onChange={(event) => setDraft({ ...draft, phone: event.target.value })} /></label>
            <label>Email<input type="email" maxLength={255} value={draft.email ?? ''} onChange={(event) => setDraft({ ...draft, email: event.target.value })} /></label>
            <label>Membership number<input maxLength={80} value={draft.membershipNumber ?? ''} onChange={(event) => setDraft({ ...draft, membershipNumber: event.target.value })} /></label>
            <label>Membership date<input type="date" value={draft.membershipDate ?? ''} onChange={(event) => setDraft({ ...draft, membershipDate: event.target.value })} /></label>
            <label>Baptism status
              <select
                value={draft.baptismStatus ?? 'UNCONFIRMED'}
                onChange={(event) => {
                  const baptismStatus = event.target.value as MemberInput['baptismStatus'];
                  setDraft({ ...draft, baptismStatus, baptismDate: baptismStatus === 'BAPTIZED' ? draft.baptismDate : '' });
                }}
              >
                <option value="UNCONFIRMED">Unconfirmed</option>
                <option value="BAPTIZED">Baptized</option>
                <option value="NOT_BAPTIZED">Not baptized</option>
              </select>
            </label>
            {draft.baptismStatus === 'BAPTIZED' && (
              <label>Baptism date<input type="date" max={new Date().toISOString().slice(0, 10)} value={draft.baptismDate ?? ''} onChange={(event) => setDraft({ ...draft, baptismDate: event.target.value })} /></label>
            )}
            <label>Birth date<input type="date" max={new Date().toISOString().slice(0, 10)} value={draft.birthDate ?? ''} onChange={(event) => setDraft({ ...draft, birthDate: event.target.value })} /></label>
            <label>Expected graduation date<input type="date" value={draft.graduationDate ?? ''} onChange={(event) => setDraft({ ...draft, graduationDate: event.target.value })} /></label>
            <label className="member-address">Address<textarea maxLength={1000} rows={2} value={draft.address ?? ''} onChange={(event) => setDraft({ ...draft, address: event.target.value })} /></label>
          </div>

          {editingMember && canReadDocuments && (
            <section className="member-documents-panel">
              <div><strong>Member documents</strong><span>{documentsLoading ? 'Loading…' : `${memberDocuments.length} linked file${memberDocuments.length === 1 ? '' : 's'}`}</span></div>
              {memberDocuments.map((document) => (
                <button type="button" className="member-document-link" key={document.id} onClick={() => void downloadDocument(token, document.id, document.filename).catch((failure: unknown) => setDrawerError(failure instanceof Error ? failure.message : 'Could not download file.'))}>
                  <FileImage size={14} />
                  <span>{document.title}<small>{humanizeLabel(document.category)} · {(document.fileSize / 1024).toFixed(0)} KB</small></span>
                  <span className="text-action">Download</span>
                </button>
              ))}
              {!documentsLoading && memberDocuments.length === 0 && <p>No linked documents yet.</p>}
            </section>
          )}

          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={closeForm}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : editingId ? 'Save changes' : 'Register member'}</button>
          </div>
        </form>
      </FormDrawer>

      {selectedMember && (
        <DialogCard
          eyebrow="MEMBER PROFILE"
          title={[selectedMember.firstName, selectedMember.middleName, selectedMember.lastName].filter(Boolean).join(' ')}
          description="Contact details, church membership and baptism record."
          onClose={() => setSelectedMember(null)}
          wide
        >
          <div className="member-detail-dialog">
            <div className="member-detail-hero">
              <span className="member-detail-avatar">
                {selectedMember.profilePhotoUrl
                  ? <img src={selectedMember.profilePhotoUrl} alt={`${selectedMember.firstName} ${selectedMember.lastName}`} />
                  : `${selectedMember.firstName.slice(0, 1)}${selectedMember.lastName.slice(0, 1)}`}
              </span>
              <div>
                <span className="section-overline">MEMBER</span>
                <strong>{selectedMember.preferredName || `${selectedMember.firstName} ${selectedMember.lastName}`}</strong>
                <small>{humanizeLabel(selectedMember.status, 'Active')}</small>
              </div>
              <StatusChip
                label={humanizeLabel(selectedMember.baptismStatus)}
                tone={selectedMember.baptismStatus === 'BAPTIZED' ? 'success' : selectedMember.baptismStatus === 'NOT_BAPTIZED' ? 'warning' : 'neutral'}
              />
            </div>
            <dl className="member-detail-grid">
              <MemberDetailField
                label="Membership number"
                value={revealedMap[selectedMember.id]
                  ? (revealedMap[selectedMember.id].membershipNumber || 'Not assigned')
                  : maskIdNumber(selectedMember.membershipNumber || selectedMember.membershipId)}
              />
              <MemberDetailField label="Membership date" value={formatDate(selectedMember.membershipDate)} />
              <MemberDetailField label="Baptism date" value={formatDate(selectedMember.baptismDate)} />
              <MemberDetailField
                label="Phone"
                value={revealedMap[selectedMember.id]
                  ? (revealedMap[selectedMember.id].phone || 'Not provided')
                  : maskPhone(selectedMember.phone)}
              />
              <MemberDetailField label="Email" value={selectedMember.email || 'Not provided'} />
              <MemberDetailField label="Preferred name" value={selectedMember.preferredName || 'Not specified'} />
              <MemberDetailField label="Address" value={selectedMember.address || 'Not provided'} wide />
            </dl>
            {(selectedMember.phone || selectedMember.membershipNumber) && (
              <div className="reveal-row">
                <button type="button" className="secondary-button" onClick={() => void revealMember(selectedMember)}>
                  {revealedMap[selectedMember.id] ? <><EyeOff size={14} /> Hide contact &amp; ID</> : <><Eye size={14} /> Reveal contact &amp; ID (audited)</>}
                </button>
              </div>
            )}
            <section className="member-detail-documents">
              <div><strong>Roles and ministries</strong><small>{selectedMemberRoles.length} assignment{selectedMemberRoles.length === 1 ? '' : 's'}</small></div>
              {selectedMemberRoles.length === 0 ? (
                <p>No active or past ministry leadership roles recorded.</p>
              ) : (
                <div className="member-roles-list">
                  {selectedMemberRoles.map((role) => (
                    <div key={role.assignmentId} className="import-batch-row">
                      <div className="import-batch-copy">
                        <strong>{role.positionTitle} · {role.unitName}</strong>
                        <span>{humanizeLabel(role.unitType)} · {formatDate(role.termStart)}{role.termEnd ? ` – ${formatDate(role.termEnd)}` : ''}</span>
                      </div>
                      <StatusChip label={humanizeLabel(role.status)} tone={role.status === 'ACTIVE' ? 'success' : role.status === 'NOMINATED' ? 'info' : 'neutral'} />
                    </div>
                  ))}
                </div>
              )}
            </section>
            {canReadDocuments && (
              <section className="member-detail-documents">
                <div><strong>Linked records</strong><small>{memberDetailsLoading ? 'Loading…' : `${selectedMemberDocuments.length} file${selectedMemberDocuments.length === 1 ? '' : 's'}`}</small></div>
                {memberDetailsError && <ErrorPanel message={memberDetailsError} />}
                {selectedMemberDocuments.map((document) => (
                  <button type="button" className="member-document-link" key={document.id} onClick={() => void downloadDocument(token, document.id, document.filename).catch((failure: unknown) => setMemberDetailsError(failure instanceof Error ? failure.message : 'Could not download file.'))}>
                    <FileImage size={14} />
                    <span>{document.title}<small>{humanizeLabel(document.category)} · {(document.fileSize / 1024).toFixed(0)} KB</small></span>
                    <span className="text-action">Download</span>
                  </button>
                ))}
                {!memberDetailsLoading && !memberDetailsError && selectedMemberDocuments.length === 0 && <p>No linked documents available.</p>}
              </section>
            )}
            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={() => setSelectedMember(null)}>Close</button>
              {canWrite && (
                <button type="button" className="primary-button" onClick={() => { const member = selectedMember; setSelectedMember(null); startEdit(member); }}>
                  <Pencil size={14} /> Edit member
                </button>
              )}
            </div>
          </div>
        </DialogCard>
      )}

      <ConfirmDialog
        open={Boolean(archiveTarget)}
        eyebrow="ARCHIVE MEMBER"
        title={`Archive ${archiveTarget?.firstName ?? ''} ${archiveTarget?.lastName ?? ''}?`}
        message="This removes the member from the active directory while keeping their record and audit history."
        confirmLabel="Archive member"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setArchiveTarget(null)}
        onConfirm={confirmArchive}
      />

      <DataTable
        rows={members}
        columns={columns}
        rowKey={(m) => m.id}
        loading={loading}
        emptyIcon={<UsersRound size={22} />}
        emptyTitle={search ? 'No matching members' : 'No members yet'}
        emptyMessage={search ? 'Try a different name, phone number or email.' : 'Add your first church member to build the directory.'}
        emptyAction={canWrite && !search ? <button type="button" className="primary-button" onClick={startCreate}><Plus size={15} /> Add member</button> : undefined}
        onRowClick={(member) => { setSelectedMember(member); setMemberDetailsError(''); }}
        rowActions={rowActions}
        minWidth={760}
      />
      <div className="pagination-bar">
        <p className="members-footnote">
          Showing {memberTotal === 0 ? 0 : memberOffset + 1}–{memberOffset + members.length} of {memberTotal} active member{memberTotal === 1 ? '' : 's'}. All changes are logged.
        </p>
        <div className="giving-toolbar-actions">
          <button type="button" className="secondary-button" disabled={loading || memberOffset === 0} onClick={() => setMemberOffset((o) => Math.max(0, o - 50))}>
            Previous
          </button>
          <button type="button" className="secondary-button" disabled={loading || !hasMoreMembers} onClick={() => setMemberOffset((o) => o + 50)}>
            Next
          </button>
        </div>
      </div>

      {importOpen && (
        <Suspense fallback={null}>
          <MemberImportDrawer
            open={importOpen}
            token={token}
            onClose={() => setImportOpen(false)}
            onImported={() => { invalidateQueryPrefix('members:'); setRefreshKey((k) => k + 1); }}
          />
        </Suspense>
      )}
    </section>
  );
}

function MemberDetailField({ label, value, wide = false }: { label: string; value: string; wide?: boolean }) {
  return <div className={wide ? 'member-detail-field member-detail-field-wide' : 'member-detail-field'}><dt>{label}</dt><dd>{value}</dd></div>;
}

function AuditWorkspace({ token, canClear }: { token: string; canClear: boolean }) {
  const { pushToast } = useToast();
  const [events, setEvents] = useState<AuditEvent[]>([]);
  const [action, setAction] = useState('');
  const [entityType, setEntityType] = useState('');
  const [actor, setActor] = useState('');
  const [entityId, setEntityId] = useState('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [appliedFilters, setAppliedFilters] = useState({ action: '', entityType: '', actor: '', entityId: '', from: '', to: '' });
  const [nextBeforeId, setNextBeforeId] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const [clearing, setClearing] = useState(false);
  const [clearDialogOpen, setClearDialogOpen] = useState(false);
  const requestGeneration = useRef(0);
  const filterRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onSearch = () => filterRef.current?.focus();
    window.addEventListener('tumsda:focus-search', onSearch);
    return () => window.removeEventListener('tumsda:focus-search', onSearch);
  }, []);

  useEffect(() => {
    const generation = ++requestGeneration.current;
    const controller = new AbortController();
    setLoading(true);
    setLoadingMore(false);
    setError('');
    void getAuditEvents(token, { ...appliedFilters, limit: 50 }, controller.signal)
      .then((page) => {
        if (requestGeneration.current !== generation) return;
        setEvents(page.events);
        setNextBeforeId(page.nextBeforeId);
      })
      .catch((loadError: unknown) => {
        if (!controller.signal.aborted && requestGeneration.current === generation) {
          setError(loadError instanceof Error ? loadError.message : 'Could not load activity log.');
        }
      })
      .finally(() => {
        if (requestGeneration.current === generation) setLoading(false);
      });
    return () => {
      controller.abort();
      if (requestGeneration.current === generation) requestGeneration.current += 1;
    };
  }, [token, appliedFilters, refreshKey]);

  const applyFilters = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setAppliedFilters({
      action: action.trim(),
      entityType: entityType.trim(),
      actor: actor.trim(),
      entityId: entityId.trim(),
      from: fromDate,
      to: toDate,
    });
  };

  const loadOlder = async () => {
    if (nextBeforeId === null || loadingMore) return;
    const generation = requestGeneration.current;
    setLoadingMore(true);
    setError('');
    try {
      const page = await getAuditEvents(token, { ...appliedFilters, beforeId: nextBeforeId, limit: 50 });
      if (requestGeneration.current !== generation) return;
      setEvents((current) => [...current, ...page.events]);
      setNextBeforeId(page.nextBeforeId);
    } catch (loadError) {
      if (requestGeneration.current === generation) {
        setError(loadError instanceof Error ? loadError.message : 'Could not load older activity.');
      }
    } finally {
      if (requestGeneration.current === generation) setLoadingMore(false);
    }
  };

  const confirmClear = async (reason?: string) => {
    setClearing(true);
    setDrawerError('');
    try {
      const result = await clearAuditEvents(token, reason ?? '');
      setAction('');
      setEntityType('');
      setActor('');
      setEntityId('');
      setFromDate('');
      setToDate('');
      setAppliedFilters({ action: '', entityType: '', actor: '', entityId: '', from: '', to: '' });
      setEvents([]);
      setNextBeforeId(null);
      setClearDialogOpen(false);
      pushToast({ message: `${result.deletedCount} earlier entries cleared.`, tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (clearError) {
      setDrawerError(clearError instanceof Error ? clearError.message : 'Could not clear activity log.');
    } finally {
      setClearing(false);
    }
  };

  const columns: DataColumn<AuditEvent>[] = useMemo(() => [
    { key: 'createdAt', header: 'When', sortValue: (r) => r.createdAt, render: (r) => formatDateTime(r.createdAt) },
    {
      key: 'action',
      header: 'Activity',
      sortValue: (r) => r.action,
      render: (r) => (
        <>
          <strong>{humanizeLabel(r.action)}</strong>
          <span>Entry #{r.id}</span>
        </>
      ),
    },
    {
      key: 'entity',
      header: 'Record',
      sortValue: (r) => r.entityType ?? '',
      render: (r) => (
        <>
          <strong>{humanizeLabel(r.entityType, '—')}</strong>
          <span>{r.entityId || 'No record ID'}</span>
        </>
      ),
    },
    { key: 'actor', header: 'User', sortValue: (r) => r.actorDisplayName ?? '', render: (r) => r.actorDisplayName || 'System' },
    {
      key: 'sensitiveAccess',
      header: 'Sensitivity',
      sortValue: (r) => (r.sensitiveAccess ? 'Sensitive' : 'Standard'),
      render: (r) => <StatusChip label={r.sensitiveAccess ? 'Sensitive' : 'Standard'} tone={r.sensitiveAccess ? 'warning' : 'neutral'} />,
    },
  ], []);

  return (
    <section className="members-workspace surface audit-workspace">
      <PageHeader
        eyebrow="SYSTEM"
        title="Activity Log"
        description="Church-scoped audit trail of changes and sensitive actions."
        actions={
          <div className="audit-toolbar-actions">
            {canClear && (
              <button type="button" className="text-action audit-clear-action" onClick={() => { setDrawerError(''); setClearDialogOpen(true); }} disabled={clearing || loading}>
                <Trash2 size={14} /> Clear history
              </button>
            )}
            <button type="button" className="secondary-button" onClick={() => setRefreshKey((key) => key + 1)} disabled={loading || clearing}>
              <RefreshCw size={15} /> Refresh
            </button>
          </div>
        }
      />

      <ConfirmDialog
        open={clearDialogOpen}
        eyebrow="SENSITIVE ACTION"
        title="Clear activity history"
        message="This permanently removes earlier activity entries for this church. A record of this clear action and reason will be kept."
        confirmLabel="Clear history"
        tone="danger"
        requireText="CLEAR"
        requireReason
        busy={clearing}
        error={drawerError}
        onCancel={() => setClearDialogOpen(false)}
        onConfirm={confirmClear}
      />

      <form className="audit-filter-form" onSubmit={applyFilters}>
        <label>Activity<input ref={filterRef} value={action} onChange={(event) => setAction(event.target.value)} maxLength={100} placeholder="e.g. MEMBER_CREATED" /></label>
        <label>Record type<input value={entityType} onChange={(event) => setEntityType(event.target.value)} maxLength={100} placeholder="e.g. MEMBER or USER" /></label>
        <label>User<input value={actor} onChange={(event) => setActor(event.target.value)} maxLength={120} placeholder="Name or username" /></label>
        <label>Record ID<input value={entityId} onChange={(event) => setEntityId(event.target.value)} maxLength={120} placeholder="Record ID" /></label>
        <label>From<input type="date" value={fromDate} onChange={(event) => setFromDate(event.target.value)} /></label>
        <label>Through<input type="date" value={toDate} onChange={(event) => setToDate(event.target.value)} /></label>
        <button className="primary-button" type="submit" disabled={loading}>Apply filters</button>
      </form>

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      <DataTable
        rows={events}
        columns={columns}
        rowKey={(e) => String(e.id)}
        loading={loading}
        emptyIcon={<ShieldCheck size={22} />}
        emptyTitle="No activity records"
        emptyMessage="No entries match these filters."
        minWidth={700}
      />

      <div className="audit-footer">
        <span>Showing {events.length} entry{events.length === 1 ? '' : 's'} · newest first</span>
        {nextBeforeId !== null && (
          <button type="button" className="secondary-button" onClick={() => void loadOlder()} disabled={loadingMore}>
            {loadingMore ? 'Loading…' : 'Load older records'}
          </button>
        )}
      </div>
    </section>
  );
}

function Overview({
  connection,
  apiHealth,
  onRetry,
  session,
  onNavigate,
}: {
  connection: ConnectionState;
  apiHealth: ApiHealth | null;
  onRetry: () => void;
  session: AuthSession | null;
  onNavigate: (id: string) => void;
}) {
  const { pushToast } = useToast();
  const databaseStatus = apiHealth?.databaseStatus;
  const databaseLabel = databaseStatus === 'CONNECTED' ? 'Connected' : databaseStatus === 'UNAVAILABLE' ? 'Unavailable' : 'Not connected';
  const canReadReports = session?.permissions.includes('reports.read') ?? false;
  const canReadEvents = session?.permissions.includes('events.read') ?? false;
  const canEditSetup = session?.permissions.some((p) => p === 'users.manage' || p === 'finance.write' || p === 'members.write') ?? false;
  const canEditCurrency = session?.permissions.some((p) => p === 'users.manage' || p === 'finance.write') ?? false;
  const canConfigureFinance = session?.permissions.includes('finance.write') ?? false;
  const [report, setReport] = useState<OperationsReport | null>(null);
  const [nextEvent, setNextEvent] = useState<EventRecord | null>(null);
  const [setupStatus, setSetupStatus] = useState<SetupStatus | null>(null);
  const [dashboard, setDashboard] = useState<DashboardResponse | null>(null);
  const [selectedRole, setSelectedRole] = useState<DashboardRole | undefined>(undefined);
  const [reportError, setReportError] = useState(false);
  const [eventsError, setEventsError] = useState(false);
  const [setupRefreshKey, setSetupRefreshKey] = useState(0);
  const [profileDrawerOpen, setProfileDrawerOpen] = useState(false);
  const [currencyDrawerOpen, setCurrencyDrawerOpen] = useState(false);
  const [setupBusy, setSetupBusy] = useState(false);
  const [setupDrawerError, setSetupDrawerError] = useState('');
  const [checklistHidden, setChecklistHidden] = useState(() => localStorage.getItem('tumsda-hide-setup-celebration') === '1');

  useEffect(() => {
    if (!session) {
      setReport(null);
      setNextEvent(null);
      setSetupStatus(null);
      setDashboard(null);
      setReportError(false);
      setEventsError(false);
      return;
    }

    const controller = new AbortController();
    getSetupStatus(session.accessToken, controller.signal)
      .then(setSetupStatus)
      .catch(() => { /* checklist degrades cleanly when unavailable */ });

    getRoleDashboard(session.accessToken, selectedRole, controller.signal)
      .then(setDashboard)
      .catch(() => { if (!controller.signal.aborted) setDashboard(null); });

    if (canReadReports) {
      setReportError(false);
      getOperationsReport(session.accessToken, {}, controller.signal)
        .then(setReport)
        .catch(() => { if (!controller.signal.aborted) setReportError(true); });
    } else {
      setReport(null);
      setReportError(false);
    }

    if (canReadEvents) {
      setEventsError(false);
      const today = new Date();
      const from = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`;
      getEvents(session.accessToken, { from, status: 'SCHEDULED', limit: 50 }, controller.signal)
        .then((page) => setNextEvent(page.events[0] ?? null))
        .catch(() => { if (!controller.signal.aborted) setEventsError(true); });
    } else {
      setNextEvent(null);
      setEventsError(false);
    }
    return () => controller.abort();
  }, [session, canReadEvents, canReadReports, setupRefreshKey, selectedRole]);

  const netGiving = report?.contributions.length === 1
    ? formatAmount(report.contributions[0].netAmount, report.contributions[0].currency)
    : report?.contributions.length
      ? `${report.contributions.length} currencies`
      : formatAmount('0.00', setupStatus?.defaultCurrency || CHURCH_CURRENCY);

  const checklistSteps = setupStatus ? [
    {
      key: 'profile',
      number: '01',
      title: 'Church profile',
      detail: setupStatus.profileCompleted ? `${setupStatus.churchName} confirmed` : `Confirm details for ${setupStatus.churchName}`,
      done: setupStatus.profileCompleted,
      actionLabel: setupStatus.profileCompleted ? 'Edit' : 'Set up',
      disabled: !canEditSetup,
      onAction: () => { setSetupDrawerError(''); setProfileDrawerOpen(true); },
    },
    {
      key: 'currency',
      number: '02',
      title: 'Church currency',
      detail: setupStatus.currencyConfirmed ? `Default currency: ${setupStatus.defaultCurrency}` : `Confirm default currency (${setupStatus.defaultCurrency})`,
      done: setupStatus.currencyConfirmed,
      actionLabel: setupStatus.currencyConfirmed ? 'Change' : 'Confirm',
      disabled: !canEditCurrency,
      onAction: () => { setSetupDrawerError(''); setCurrencyDrawerOpen(true); },
    },
    {
      key: 'accounts',
      number: '03',
      title: 'Chart of accounts',
      detail: setupStatus.accountCount > 0 ? `${setupStatus.accountCount} active accounts configured` : 'Create ledger accounts or apply starter template',
      done: setupStatus.accountCount > 0,
      actionLabel: 'Accounts',
      disabled: false,
      onAction: () => onNavigate('finance'),
    },
    {
      key: 'funds',
      number: '04',
      title: 'Fund & expense mappings',
      detail: setupStatus.givingMappingsReady
        ? `${setupStatus.fundMappingCount} funds and ${setupStatus.paymentMappingCount} payment methods mapped`
        : 'Map giving funds and payment methods',
      done: setupStatus.givingMappingsReady,
      actionLabel: 'Mappings',
      disabled: false,
      onAction: () => onNavigate('finance'),
    },
    {
      key: 'members',
      number: '05',
      title: 'Church members',
      detail: setupStatus.activeMemberCount > 0
        ? `${setupStatus.activeMemberCount.toLocaleString()} active member${setupStatus.activeMemberCount === 1 ? '' : 's'}`
        : 'Add a member or import CSV / Excel',
      done: setupStatus.activeMemberCount > 0,
      actionLabel: 'Members',
      disabled: false,
      onAction: () => onNavigate('membership'),
    },
    {
      key: 'contribution',
      number: '06',
      title: 'First contribution',
      detail: setupStatus.contributionCount > 0
        ? `${setupStatus.contributionCount.toLocaleString()} contribution${setupStatus.contributionCount === 1 ? '' : 's'} recorded`
        : 'Record your first tithe or offering',
      done: setupStatus.contributionCount > 0,
      actionLabel: 'Giving',
      disabled: false,
      onAction: () => onNavigate('giving'),
    },
  ] : [];

  const completedSteps = checklistSteps.filter((step) => step.done).length;

  const submitChurchProfile = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!session) return;
    const form = new FormData(event.currentTarget);
    setSetupBusy(true);
    setSetupDrawerError('');
    try {
      const updated = await updateChurchProfile(session.accessToken, {
        churchName: String(form.get('churchName') ?? '').trim(),
        phone: String(form.get('phone') ?? '').trim() || undefined,
        email: String(form.get('email') ?? '').trim() || undefined,
        address: String(form.get('address') ?? '').trim() || undefined,
      });
      setSetupStatus(updated);
      setProfileDrawerOpen(false);
      pushToast({ message: 'Church profile saved.', tone: 'success' });
    } catch (failure: unknown) {
      setSetupDrawerError(failure instanceof Error ? failure.message : 'Could not update church profile.');
    } finally {
      setSetupBusy(false);
    }
  };

  const submitChurchCurrency = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!session) return;
    const form = new FormData(event.currentTarget);
    const code = String(form.get('currency') ?? '').trim().toUpperCase();
    setSetupBusy(true);
    setSetupDrawerError('');
    try {
      const updated = await updateChurchCurrency(session.accessToken, code);
      setSetupStatus(updated);
      setCurrencyDrawerOpen(false);
      pushToast({ message: `Church currency set to ${updated.defaultCurrency}.`, tone: 'success' });
    } catch (failure: unknown) {
      setSetupDrawerError(failure instanceof Error ? failure.message : 'Could not update church currency.');
    } finally {
      setSetupBusy(false);
    }
  };

  const applyTemplateFromOverview = async () => {
    if (!session) return;
    setSetupBusy(true);
    try {
      const result = await applyStandardChurchTemplate(session.accessToken);
      setSetupRefreshKey((k) => k + 1);
      pushToast({
        message: `Standard church template applied (${result.accountsCreated} accounts, ${result.mappingsCreated} mappings added).`,
        tone: 'success',
      });
    } catch (failure: unknown) {
      pushToast({
        message: failure instanceof Error ? failure.message : 'Could not apply standard church template.',
        tone: 'error',
      });
    } finally {
      setSetupBusy(false);
    }
  };

  const toggleChecklistVisibility = (hide: boolean) => {
    setChecklistHidden(hide);
    localStorage.setItem('tumsda-hide-setup-celebration', hide ? '1' : '0');
  };

  return (
    <>
      <PageHeader
        eyebrow="HOME"
        title="Overview"
        description="Live church summary and workspace readiness."
      />

      <section className="welcome-panel">
        <div className="welcome-copy">
          <span className="welcome-kicker"><span className="welcome-kicker-dot" />CHURCH WORKSPACE</span>
          <h2>Clear records.<br />Confident stewardship.</h2>
          <p>Manage members, giving, expenses, ministries and church activities in one place.</p>
          <span className="welcome-footnote"><ShieldCheck size={14} /> Only verified church records are shown</span>
        </div>
        <div className="welcome-art" aria-hidden="true">
          <div className="art-orbit art-orbit-one" /><div className="art-orbit art-orbit-two" />
          <div className="art-card"><div className="art-card-head"><span /><span /><span /></div><div className="art-card-line art-card-line-wide" /><div className="art-card-row"><span /><span /></div><div className="art-card-chart"><i /><i /><i /><i /><i /><i /><i /></div></div>
          <div className="art-badge"><CheckCircle2 size={18} /><span>Verified data</span></div>
        </div>
      </section>

      <div className="section-heading"><div><h2>At a glance</h2><p>Summary cards update from your live records.</p></div><span className="section-overline">LIVE DATA</span></div>
      <section className="summary-grid" aria-label="Operational summaries">
        <SummaryCard label="Active members" value={reportError ? 'Unavailable' : report ? report.activeMembers.toLocaleString() : canReadReports ? 'Loading…' : 'Restricted'} detail={canReadReports ? 'Church directory' : 'Requires report access'} icon="members" />
        <SummaryCard label="Net giving" value={reportError ? 'Unavailable' : report ? netGiving : canReadReports ? 'Loading…' : 'Restricted'} detail={canReadReports ? 'Net of reversals' : 'Requires report access'} icon="finance" />
        <SummaryCard label="Next event" value={eventsError ? 'Unavailable' : nextEvent ? nextEvent.title : canReadEvents ? 'No upcoming event' : 'Restricted'} detail={nextEvent ? formatDateTime(nextEvent.startsAt) : canReadEvents ? 'Scheduled events' : 'Requires event access'} icon="events" />
      </section>

      <section className="readiness-grid">
        <div className="surface connection-card">
          <div className="surface-heading"><div><p className="eyebrow">READINESS</p><h2>Workspace status</h2></div><Activity size={19} /></div>
          <div className="readiness-row">
            <div className={`readiness-icon${connection === 'online' ? ' readiness-good' : ''}`}>
              {connection === 'online' ? <CheckCircle2 size={18} /> : connection === 'checking' ? <RefreshCw className="spin" size={17} /> : <CircleAlert size={18} />}
            </div>
            <div className="readiness-copy">
              <strong>Church server</strong>
              <span>{connection === 'online' ? 'Connected and ready' : connection === 'checking' ? 'Checking connection…' : 'Not reachable at the configured address'}</span>
            </div>
            <span className={`readiness-state state-${connection}`}>{connection === 'online' ? 'Connected' : connection === 'checking' ? 'Checking' : 'Offline'}</span>
          </div>
          <div className="readiness-row">
            <div className="readiness-icon"><Database size={18} /></div>
            <div className="readiness-copy">
              <strong>Church records</strong>
              <span>{databaseStatus === 'CONNECTED' ? 'Database connected' : databaseStatus === 'UNAVAILABLE' ? 'Database unavailable' : 'No database connected yet'}</span>
            </div>
            <span className={`readiness-state ${databaseStatus === 'CONNECTED' ? 'state-online' : databaseStatus === 'UNAVAILABLE' ? 'state-offline' : 'state-neutral'}`}>{databaseLabel}</span>
          </div>
          <button type="button" className="text-action" onClick={onRetry}>Recheck connection <ArrowRight size={15} /></button>
        </div>

        <div className="surface activity-card">
          <div className="surface-heading">
            <div>
              <p className="eyebrow">FIRST-RUN SETUP</p>
              <h2>{setupStatus ? `${completedSteps} of ${checklistSteps.length} steps complete` : 'Getting started'}</h2>
            </div>
            {setupStatus?.checklistComplete ? (
              <button type="button" className="text-action" onClick={() => toggleChecklistVisibility(!checklistHidden)}>
                {checklistHidden ? 'Show steps' : 'Hide steps'}
              </button>
            ) : (
              <Clock3 size={19} />
            )}
          </div>

          {setupStatus ? (
            <>
              <div className="setup-progress-bar" role="progressbar" aria-valuenow={completedSteps} aria-valuemin={0} aria-valuemax={checklistSteps.length}>
                <span style={{ width: `${(completedSteps / checklistSteps.length) * 100}%` }} />
              </div>

              {setupStatus.checklistComplete && (
                <div className="setup-celebration" role="status">
                  <Sparkles size={18} />
                  <div>
                    <strong>Workspace setup complete!</strong>
                    <span>Profile, {setupStatus.defaultCurrency} currency, accounts, fund mappings, members, and your first contribution are ready.</span>
                  </div>
                </div>
              )}

              {(!setupStatus.checklistComplete || !checklistHidden) && (
                <div className="setup-checklist">
                  {checklistSteps.map((step) => (
                    <div key={step.key} className={`step-row${step.done ? ' step-row-done' : ''}`}>
                      <span className="step-number">{step.done ? <CheckCircle2 size={14} /> : step.number}</span>
                      <div><strong>{step.title}</strong><span>{step.detail}</span></div>
                      <button type="button" className="secondary-button step-action-btn" disabled={step.disabled || setupBusy} onClick={step.onAction}>
                        {step.actionLabel}
                      </button>
                    </div>
                  ))}
                </div>
              )}

              {canConfigureFinance && (!setupStatus.givingMappingsReady || !setupStatus.expenseMappingsReady) && (
                <button type="button" className="primary-button setup-template-btn" disabled={setupBusy} onClick={() => void applyTemplateFromOverview()}>
                  <Sparkles size={14} /> {setupBusy ? 'Applying template…' : 'Use standard church template'}
                </button>
              )}
            </>
          ) : (
            <p className="setup-loading-copy">Sign in to view your church setup progress.</p>
          )}
        </div>
      </section>

      {dashboard && (
        <section className="role-dashboard-panel">
          <div className="section-heading">
            <div>
              <h2>Role view</h2>
              <p>Real-time metrics, reporting period, and empty states for your workspace role.</p>
            </div>
            <div className="ops-tabs" role="tablist" aria-label="Dashboard role">
              {dashboard.availableRoles.map((roleOption) => (
                <button
                  key={roleOption}
                  type="button"
                  role="tab"
                  aria-selected={dashboard.activeRole === roleOption}
                  className={dashboard.activeRole === roleOption ? 'ops-tab ops-tab-active' : 'ops-tab'}
                  onClick={() => setSelectedRole(roleOption)}
                >
                  {humanizeLabel(roleOption)}
                </button>
              ))}
            </div>
          </div>
          <div className="role-dashboard-grid">
            {dashboard.cards.map((card) => (
              <article key={card.key} className="surface role-dashboard-card">
                <div className="role-card-head">
                  <span className="section-overline">{card.period}</span>
                  <span className="role-card-metric">{card.metric}</span>
                </div>
                <h3>{card.title}</h3>
                {card.value !== null ? (
                  <strong className="role-card-value">{card.value}</strong>
                ) : (
                  <p className="role-card-empty">{card.emptyState}</p>
                )}
              </article>
            ))}
          </div>
        </section>
      )}

      <FormDrawer
        open={profileDrawerOpen}
        eyebrow="CHURCH PROFILE"
        title="Confirm church profile"
        description="Update your church name and contact details used on reports and receipts."
        error={setupDrawerError}
        onClose={() => setProfileDrawerOpen(false)}
      >
        <form className="member-form" onSubmit={submitChurchProfile}>
          <div className="member-form-grid">
            <label className="ops-wide-field">Church name *<input name="churchName" required minLength={2} maxLength={200} defaultValue={setupStatus?.churchName ?? ''} /></label>
            <label>Phone<input name="phone" maxLength={50} defaultValue={setupStatus?.phone ?? ''} placeholder="e.g. +254 700 000 000" /></label>
            <label>Email<input name="email" type="email" maxLength={255} defaultValue={setupStatus?.email ?? ''} placeholder="treasurer@church.org" /></label>
            <label className="ops-wide-field">Address<input name="address" maxLength={500} defaultValue={setupStatus?.address ?? ''} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setProfileDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={setupBusy}>{setupBusy ? 'Saving…' : 'Save profile'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={currencyDrawerOpen}
        eyebrow="CHURCH CURRENCY"
        title="Confirm church currency"
        description="Three-letter ISO currency code used as default across giving, expenses, and financial reports."
        error={setupDrawerError}
        onClose={() => setCurrencyDrawerOpen(false)}
      >
        <form className="member-form" onSubmit={submitChurchCurrency}>
          <div className="member-form-grid">
            <label>Currency code *
              <input
                name="currency"
                required
                pattern="[A-Za-z]{3}"
                maxLength={3}
                defaultValue={setupStatus?.defaultCurrency || CHURCH_CURRENCY}
                list="common-church-currencies"
              />
              <datalist id="common-church-currencies">
                <option value="KES">Kenyan Shilling (KES)</option>
                <option value="TZS">Tanzanian Shilling (TZS)</option>
                <option value="UGX">Ugandan Shilling (UGX)</option>
                <option value="USD">US Dollar (USD)</option>
              </datalist>
            </label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setCurrencyDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={setupBusy}>{setupBusy ? 'Saving…' : 'Confirm currency'}</button>
          </div>
        </form>
      </FormDrawer>
    </>
  );
}

function SummaryCard({ label, value, detail, icon }: { label: string; value: string; detail: string; icon: 'members' | 'finance' | 'events' }) {
  const Icon = icon === 'members' ? UsersRound : icon === 'finance' ? HandCoins : CalendarDays;
  return (
    <article className="summary-card">
      <div className={`summary-icon summary-icon-${icon}`}><Icon /></div>
      <span className="summary-label">{label}</span>
      <strong className="summary-value ui-tabular">{value}</strong>
      <span className="summary-detail">{detail}</span>
    </article>
  );
}

function ModuleEmptyState({ item }: { item: (typeof navigationItems)[number] }) {
  const Icon = item.icon;
  return (
    <section className="module-empty surface">
      <div className="module-empty-icon"><Icon size={25} strokeWidth={1.7} /></div>
      <span className="section-overline">OFFLINE OR UNCONNECTED</span>
      <h2>Sign in to open {item.label}</h2>
      <p>{item.description}</p>
    </section>
  );
}

function SettingsWorkspace({
  darkMode,
  onDarkModeChange,
  connection,
  apiHealth,
  apiBaseUrl,
  onApiAddressSave,
  session,
  appVersion,
  density,
  onDensityChange,
  onCheckConnection,
  lastChecked,
  onAvatarChanged,
}: {
  darkMode: boolean;
  onDarkModeChange: (enabled: boolean) => void;
  connection: ConnectionState;
  apiHealth: ApiHealth | null;
  apiBaseUrl: string;
  onApiAddressSave: (value: string) => string;
  session: AuthSession | null;
  appVersion: string;
  density: 'comfortable' | 'compact';
  onDensityChange: (value: 'comfortable' | 'compact') => void;
  onCheckConnection: () => void;
  lastChecked: Date | null;
  onAvatarChanged?: (avatarUrl: string | null) => void;
}) {
  const { pushToast } = useToast();
  const { language, setLanguage, t } = useI18n();
  const [addressDraft, setAddressDraft] = useState(apiBaseUrl);
  const [addressError, setAddressError] = useState('');
  const [addressNotice, setAddressNotice] = useState('');
  const [avatarBusy, setAvatarBusy] = useState(false);

  useEffect(() => setAddressDraft(apiBaseUrl), [apiBaseUrl]);

  return (
    <section className="settings-workspace">
      <PageHeader
        eyebrow="SYSTEM"
        title="Settings"
        description="Display theme, language, density and server connection."
      />

      <div className="settings-summary-grid">
        <article className="settings-summary-card"><span><Monitor size={15} /> DESKTOP</span><strong>Version {appVersion}</strong><small>Windows desktop app</small></article>
        <article className="settings-summary-card"><span><Server size={15} /> SERVER</span><strong>{connection === 'online' ? 'Connected' : connection === 'checking' ? 'Checking…' : 'Offline'}</strong><small>{apiBaseUrl}</small></article>
        <article className="settings-summary-card"><span><Database size={15} /> DATA</span><strong>{apiHealth?.databaseStatus === 'CONNECTED' ? 'Ready' : 'Not connected'}</strong><small>Status check only</small></article>
      </div>

      <div className="settings-content-grid">
        <article className="surface settings-card settings-card-display">
          <div className="settings-card-heading"><span className="settings-card-icon"><SlidersHorizontal size={17} /></span><div><p className="eyebrow">PREFERENCES</p><h2>Display &amp; language</h2><p>Saved on this computer only.</p></div></div>
          <div className="settings-preference-block">
            <strong>{t('settings.theme')}</strong>
            <div className="settings-choice-row" role="group" aria-label={t('settings.theme')}>
              <button type="button" className={`secondary-button${!darkMode ? ' settings-choice-active' : ''}`} aria-pressed={!darkMode} onClick={() => onDarkModeChange(false)}><Sun size={15} /> Light</button>
              <button type="button" className={`secondary-button${darkMode ? ' settings-choice-active' : ''}`} aria-pressed={darkMode} onClick={() => onDarkModeChange(true)}><Moon size={15} /> Dark</button>
            </div>
          </div>
          <div className="settings-preference-block">
            <strong>{t('settings.density')}</strong>
            <div className="settings-choice-row" role="group" aria-label={t('settings.density')}>
              <button type="button" className={`secondary-button${density === 'comfortable' ? ' settings-choice-active' : ''}`} aria-pressed={density === 'comfortable'} onClick={() => onDensityChange('comfortable')}>Comfortable</button>
              <button type="button" className={`secondary-button${density === 'compact' ? ' settings-choice-active' : ''}`} aria-pressed={density === 'compact'} onClick={() => onDensityChange('compact')}>Compact</button>
            </div>
          </div>
          <div className="settings-preference-block">
            <strong>{t('settings.language')}</strong>
            <div className="settings-choice-row" role="group" aria-label={t('settings.language')}>
              <button type="button" className={`secondary-button${language === 'en' ? ' settings-choice-active' : ''}`} aria-pressed={language === 'en'} onClick={() => setLanguage('en')}>English</button>
              <button type="button" className={`secondary-button${language === 'sw' ? ' settings-choice-active' : ''}`} aria-pressed={language === 'sw'} onClick={() => setLanguage('sw')}>Kiswahili</button>
            </div>
          </div>
        </article>

        <article className="surface settings-card settings-card-security">
          <div className="settings-card-heading"><span className="settings-card-icon"><ShieldCheck size={17} /></span><div><p className="eyebrow">ACCOUNT</p><h2>Your access</h2><p>Permissions assigned to your account.</p></div></div>
          <dl className="settings-details">
            <div><dt>Account</dt><dd>{session ? `${session.displayName} · ${session.username}` : 'Not signed in'}</dd></div>
            <div><dt>Roles</dt><dd>{session?.roles.join(', ') || '—'}</dd></div>
            <div><dt>Session expiry</dt><dd>{session ? formatDateTime(session.expiresAt) : '—'}</dd></div>
          </dl>
          {session && (
            <>
              <div className="settings-avatar-row">
                <div className="user-state-avatar user-state-avatar-lg">
                  {session.avatarUrl ? <img src={session.avatarUrl} alt={session.displayName} /> : session.displayName.slice(0, 1).toUpperCase()}
                </div>
                <div className="giving-toolbar-actions">
                  <label className="secondary-button" style={{ cursor: 'pointer' }}>
                    <Upload size={14} /> {avatarBusy ? 'Uploading…' : 'Profile photo'}
                    <input
                      type="file"
                      accept="image/jpeg,image/png"
                      style={{ display: 'none' }}
                      disabled={avatarBusy}
                      onChange={(e) => {
                        const file = e.target.files?.[0];
                        if (!file) return;
                        setAvatarBusy(true);
                        void uploadUserAvatar(session.accessToken, file)
                          .then((res) => {
                            onAvatarChanged?.(res.avatarUrl);
                            pushToast({ message: 'Profile photo updated.', tone: 'success' });
                          })
                          .catch((err: unknown) => pushToast({ message: err instanceof Error ? err.message : 'Upload failed.', tone: 'error' }))
                          .finally(() => setAvatarBusy(false));
                      }}
                    />
                  </label>
                  {session.avatarUrl && (
                    <button
                      type="button"
                      className="text-action"
                      disabled={avatarBusy}
                      onClick={() => {
                        setAvatarBusy(true);
                        void removeUserAvatar(session.accessToken)
                          .then(() => {
                            onAvatarChanged?.(null);
                            pushToast({ message: 'Profile photo removed.', tone: 'info' });
                          })
                          .finally(() => setAvatarBusy(false));
                      }}
                    >
                      Remove
                    </button>
                  )}
                </div>
              </div>
              <div className="settings-access-list">
                <strong>{session.permissions.length} assigned permissions</strong>
                <div>{session.permissions.length ? session.permissions.map((permission) => <span key={permission}>{permission}</span>) : <em>No permissions assigned.</em>}</div>
              </div>
            </>
          )}
        </article>

        <article className="surface settings-card settings-card-connection">
          <div className="settings-card-heading"><span className="settings-card-icon"><Server size={17} /></span><div><p className="eyebrow">CONNECTION</p><h2>Server address</h2><p>Remote connections must use HTTPS.</p></div></div>
          <form
            className="settings-api-form"
            onSubmit={(event) => {
              event.preventDefault();
              setAddressError('');
              setAddressNotice('');
              try {
                const savedAddress = onApiAddressSave(addressDraft);
                setAddressDraft(savedAddress);
                setAddressNotice('Server address saved.');
              } catch (saveError) {
                setAddressError(saveError instanceof Error ? saveError.message : 'Could not save server address.');
              }
            }}
          >
            <label htmlFor="settings-api-address">Server URL</label>
            <input id="settings-api-address" value={addressDraft} onChange={(event) => setAddressDraft(event.target.value)} disabled={Boolean(session)} />
            {session && <span className="api-address-help">Sign out before changing the server address.</span>}
            {addressError && <span className="form-message form-message-error" role="alert">{addressError}</span>}
            {addressNotice && <span className="form-message" role="status">{addressNotice}</span>}
            <div className="settings-connection-actions">
              <button className="secondary-button" type="submit" disabled={Boolean(session)}>Save address</button>
              <button className="primary-button" type="button" onClick={onCheckConnection}><RefreshCw size={14} /> Test connection</button>
            </div>
          </form>
          <p className="settings-last-checked">{lastChecked ? `Last checked ${formatDateTime(lastChecked)}` : 'Not checked yet.'}</p>
        </article>
      </div>
    </section>
  );
}

function UserAdministrationWorkspace({ token, currentUserId }: { token: string; currentUserId: string }) {
  const { pushToast } = useToast();
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [formOpen, setFormOpen] = useState(false);
  const [editingUser, setEditingUser] = useState<AdminUser | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const [username, setUsername] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [permissions, setPermissions] = useState<string[]>([]);
  const [active, setActive] = useState(true);
  const [personId, setPersonId] = useState('');
  const [ministryScopeOnly, setMinistryScopeOnly] = useState(false);
  const [directoryMembers, setDirectoryMembers] = useState<Member[]>([]);
  const [backupStatus, setBackupStatus] = useState<BackupStatus | null>(null);

  const permissionOptions = [
    { key: 'members.read', label: 'Read member directory' },
    { key: 'members.write', label: 'Register, edit and archive members' },
    { key: 'users.manage', label: 'Manage accounts, permissions and audit retention' },
    { key: 'audit.read', label: 'View activity log' },
    { key: 'giving.read', label: 'Read giving entries and summaries' },
    { key: 'giving.write', label: 'Record giving receipts' },
    { key: 'giving.reverse', label: 'Post giving reversals' },
    { key: 'events.read', label: 'Read event schedules' },
    { key: 'events.write', label: 'Create and edit events' },
    { key: 'finance.read', label: 'Read chart of accounts, journals and ledger' },
    { key: 'finance.write', label: 'Create accounts, mappings and journal drafts' },
    { key: 'finance.post', label: 'Post balanced journals to ledger' },
    { key: 'expenses.read', label: 'Read expense claims' },
    { key: 'expenses.write', label: 'Submit expense claims' },
    { key: 'expenses.approve', label: 'Approve or reject expense claims' },
    { key: 'expenses.pay', label: 'Mark approved claims as paid' },
    { key: 'attendance.read', label: 'Read attendance registers' },
    { key: 'attendance.write', label: 'Create registers and record attendance' },
    { key: 'assets.read', label: 'Read asset register' },
    { key: 'assets.write', label: 'Register and update assets' },
    { key: 'ministries.read', label: 'Read ministries and rosters' },
    { key: 'ministries.write', label: 'Create ministries and assign members' },
    { key: 'reports.read', label: 'Read church reports' },
    { key: 'cms.read', label: 'Read website pages' },
    { key: 'cms.write', label: 'Create and edit website drafts' },
    { key: 'cms.publish', label: 'Publish website pages' },
    { key: 'documents.read', label: 'List and download documents' },
    { key: 'documents.write', label: 'Upload and archive documents' },
  ];

  useEffect(() => {
    const onNew = () => startCreate();
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    void getAdminUsers(token, controller.signal)
      .then(setUsers)
      .catch((loadError: unknown) => {
        if (!controller.signal.aborted) setError(loadError instanceof Error ? loadError.message : 'Could not load user accounts.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    getMembers(token, '', controller.signal).then(setDirectoryMembers).catch(() => {});
    getBackupStatus(token, controller.signal).then(setBackupStatus).catch(() => {});
    return () => controller.abort();
  }, [token, refreshKey]);

  const clearForm = () => {
    setFormOpen(false);
    setEditingUser(null);
    setUsername('');
    setDisplayName('');
    setEmail('');
    setPassword('');
    setPermissions([]);
    setActive(true);
    setPersonId('');
    setMinistryScopeOnly(false);
  };

  const startCreate = () => {
    clearForm();
    setDrawerError('');
    setFormOpen(true);
  };

  const startEdit = (user: AdminUser) => {
    setEditingUser(user);
    setUsername(user.username);
    setDisplayName(user.displayName);
    setEmail(user.email ?? '');
    setPassword('');
    setPermissions(user.permissions);
    setActive(user.active);
    setPersonId(user.personId ?? '');
    setMinistryScopeOnly(Boolean(user.ministryScopeOnly));
    setDrawerError('');
    setFormOpen(true);
  };

  const togglePermission = (permission: string) => {
    setPermissions((current) => current.includes(permission)
      ? current.filter((value) => value !== permission)
      : [...current, permission]);
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setDrawerError('');
    const payload: AdminUserInput = {
      displayName,
      password: password || null,
      permissions,
      personId: personId || undefined,
      ministryScopeOnly,
      email: email.trim() || undefined,
      ...(editingUser ? { active } : {}),
    };
    try {
      if (editingUser) await updateAdminUser(token, editingUser.id, payload as AdminUserInput & { active: boolean });
      else await createAdminUser(token, { ...payload, username, password });
      clearForm();
      pushToast({ message: editingUser ? 'Permissions updated; active sessions revoked.' : 'User account created.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (saveError) {
      setDrawerError(saveError instanceof Error ? saveError.message : 'Could not save this account.');
    } finally {
      setSaving(false);
    }
  };

  const columns: DataColumn<AdminUser>[] = useMemo(() => [
    {
      key: 'displayName',
      header: 'User',
      sortValue: (u) => u.displayName,
      render: (user) => (
        <>
          <strong>{user.displayName}</strong>
          <span>{user.username}{user.id === currentUserId ? ' · You' : ''}</span>
        </>
      ),
    },
    {
      key: 'permissions',
      header: 'Permissions',
      render: (user) => (
        <div className="user-permission-tags">
          {user.permissions.length ? user.permissions.map((permission) => <span key={permission}>{permission}</span>) : <span className="permission-none">No access</span>}
        </div>
      ),
    },
    {
      key: 'active',
      header: 'Status',
      sortValue: (u) => (u.active ? 'Active' : 'Disabled'),
      render: (user) => <StatusChip label={user.active ? 'Active' : 'Disabled'} tone={user.active ? 'success' : 'warning'} />,
    },
    {
      key: 'createdAt',
      header: 'Created',
      sortValue: (u) => u.createdAt,
      render: (user) => formatDate(user.createdAt),
    },
  ], [currentUserId]);

  const rowActions: RowAction<AdminUser>[] = useMemo(() => [
    {
      label: 'Edit permissions',
      icon: <Pencil size={14} />,
      hidden: (u) => u.id === currentUserId,
      onClick: startEdit,
    },
  ], [currentUserId]);

  return (
    <section className="members-workspace surface">
      <PageHeader
        eyebrow="SYSTEM"
        title="Users & Access"
        description="Manage church staff accounts and permissions. Saving revokes active sessions for that user."
        actions={<button type="button" className="primary-button" onClick={startCreate}><Plus size={16} /> Add user</button>}
      />

      {backupStatus && (
        <section className="backup-status-card" aria-label="Database and backup status">
          <div className="backup-status-head">
            <div>
              <span className="section-overline">BACKUP &amp; SYSTEM HEALTH</span>
              <strong>Database: {humanizeLabel(backupStatus.databaseStatus)} · Schema {backupStatus.schemaVersion}</strong>
            </div>
            <StatusChip label={backupStatus.databaseStatus === 'CONNECTED' ? 'Healthy' : 'Attention'} tone={backupStatus.databaseStatus === 'CONNECTED' ? 'success' : 'warning'} />
          </div>
          <p className="backup-status-meta">
            {backupStatus.activeMembers.toLocaleString()} active members · {backupStatus.totalContributions.toLocaleString()} contributions
            {backupStatus.lastActivityAt ? ` · Last logged change ${formatDateTime(backupStatus.lastActivityAt)}` : ''}
          </p>
          <p className="backup-status-note">{backupStatus.guidance}</p>
        </section>
      )}

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      <FormDrawer
        open={formOpen}
        wide
        eyebrow="USER ACCOUNT"
        title={editingUser ? `Edit ${editingUser.username}` : 'Create user account'}
        description="Grant only the permissions this person needs."
        error={drawerError}
        onClose={clearForm}
      >
        <form className="member-form" onSubmit={submit}>
          <div className="member-form-grid admin-form-grid">
            <label>Username *<input required disabled={Boolean(editingUser)} minLength={3} maxLength={120} pattern="[A-Za-z0-9][A-Za-z0-9._-]*" value={username} onChange={(event) => setUsername(event.target.value)} /></label>
            <label>Display name *<input required maxLength={200} value={displayName} onChange={(event) => setDisplayName(event.target.value)} /></label>
            <label>Email (for password reset)<input type="email" maxLength={255} value={email} onChange={(event) => setEmail(event.target.value)} placeholder="user@church.org" /></label>
            <label>{editingUser ? 'Reset password (optional)' : 'Temporary password *'}<input type="password" required={!editingUser} minLength={12} maxLength={128} autoComplete="new-password" value={password} onChange={(event) => setPassword(event.target.value)} /></label>
            <div className="permission-checklist">
              {permissionOptions.map((option) => (
                <label key={option.key}>
                  <input type="checkbox" checked={permissions.includes(option.key)} onChange={() => togglePermission(option.key)} />
                  <span>{option.label}</span>
                </label>
              ))}
            </div>
            <label>Linked church member (for ministry leader scoping)
              <select value={personId} onChange={(e) => setPersonId(e.target.value)}>
                <option value="">Not linked</option>
                {directoryMembers.map((m) => (
                  <option key={m.id} value={m.id}>{m.firstName} {m.lastName}</option>
                ))}
              </select>
            </label>
            <label className="account-active-toggle">
              <input type="checkbox" checked={ministryScopeOnly} onChange={(event) => setMinistryScopeOnly(event.target.checked)} /> Restrict ministry writes to led subtree only
            </label>
            {editingUser && (
              <label className="account-active-toggle">
                <input type="checkbox" checked={active} onChange={(event) => setActive(event.target.checked)} /> Account is active
              </label>
            )}
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={clearForm}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : editingUser ? 'Save permissions' : 'Create account'}</button>
          </div>
        </form>
      </FormDrawer>

      <DataTable
        rows={users}
        columns={columns}
        rowKey={(u) => u.id}
        loading={loading}
        emptyIcon={<ShieldCheck size={22} />}
        emptyTitle="No user accounts"
        emptyMessage="Add staff accounts to delegate work securely."
        emptyAction={<button type="button" className="primary-button" onClick={startCreate}><Plus size={15} /> Add user</button>}
        rowActions={rowActions}
        minWidth={760}
      />
    </section>
  );
}

function PermissionDeniedState({ permission = 'members.read' }: { permission?: string }) {
  return (
    <section className="module-empty surface">
      <div className="module-empty-icon"><ShieldCheck size={25} strokeWidth={1.7} /></div>
      <span className="section-overline">ACCESS RESTRICTED</span>
      <h2>Your account cannot view this section</h2>
      <p>Ask an administrator to grant `{permission}` if you need access.</p>
    </section>
  );
}
