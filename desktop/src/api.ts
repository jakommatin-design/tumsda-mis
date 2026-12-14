export interface ApiHealth {
  status: 'UP' | 'DOWN';
  service: string;
  databaseStatus: 'NOT_CONFIGURED' | 'CONNECTED' | 'UNAVAILABLE';
}

export interface AuthStatus {
  setupRequired: boolean;
  setupEnabled: boolean;
}

export interface AuthSession {
  userId: string;
  churchId: string;
  username: string;
  displayName: string;
  roles: string[];
  permissions: string[];
  accessToken: string;
  refreshToken: string;
  tokenType: 'Bearer';
  expiresAt: string;
  refreshExpiresAt: string;
  avatarUrl?: string | null;
}

export interface Member {
  id: string;
  membershipId: string | null;
  firstName: string;
  middleName: string | null;
  lastName: string;
  preferredName: string | null;
  phone: string | null;
  email: string | null;
  address: string | null;
  membershipNumber: string | null;
  status: string | null;
  membershipDate: string | null;
  baptismStatus: 'BAPTIZED' | 'NOT_BAPTIZED' | 'UNCONFIRMED';
  baptismDate: string | null;
  profilePhotoUrl: string | null;
  version?: number;
  graduationDate?: string | null;
  birthDate?: string | null;
}

export interface MemberInput {
  firstName: string;
  middleName?: string;
  lastName: string;
  preferredName?: string;
  phone?: string;
  email?: string;
  address?: string;
  membershipNumber?: string;
  membershipDate?: string;
  baptismStatus?: Member['baptismStatus'];
  baptismDate?: string;
  expectedVersion?: number;
  graduationDate?: string;
  birthDate?: string;
}

export interface RevealedMemberContact {
  id: string;
  phone: string | null;
  membershipNumber: string | null;
  email: string | null;
  address: string | null;
}

export interface AdminUser {
  id: string;
  username: string;
  displayName: string;
  permissions: string[];
  active: boolean;
  createdAt: string;
  personId?: string | null;
  ministryScopeOnly?: boolean;
  email?: string | null;
}

export interface AdminUserInput {
  username?: string;
  displayName: string;
  password?: string | null;
  permissions: string[];
  active?: boolean;
  personId?: string;
  ministryScopeOnly?: boolean;
  email?: string;
}

export interface AuditEvent {
  id: number;
  actorDisplayName: string | null;
  action: string;
  entityType: string | null;
  entityId: string | null;
  sensitiveAccess: boolean;
  createdAt: string;
  reason?: string | null;
}

export interface AuditPage {
  events: AuditEvent[];
  nextBeforeId: number | null;
}

export interface AuditClearResult {
  deletedCount: number;
}

export interface ContributionRecord {
  id: string;
  donorName: string | null;
  fund: string;
  receivedOn: string;
  amount: string;
  currency: string;
  method: 'CASH' | 'BANK_TRANSFER' | 'MOBILE_MONEY' | 'CHEQUE' | 'OTHER';
  reference: string | null;
  notes: string | null;
  entryType: 'RECEIPT' | 'REVERSAL';
  reversalOfId: string | null;
  reversalReason: string | null;
  reversed: boolean;
  createdAt: string;
  memberId?: string | null;
  idempotencyKey?: string | null;
  ministryId?: string | null;
}

export interface ContributionPage {
  records: ContributionRecord[];
  nextBeforeId: number | null;
}

export interface ContributionSummary {
  currency: string;
  grossReceived: string;
  reversedAmount: string;
  netAmount: string;
  entryCount: number;
}

export interface ContributionInput {
  donorName?: string;
  fund: string;
  receivedOn: string;
  amount: string;
  currency: string;
  method: ContributionRecord['method'];
  reference?: string;
  notes?: string;
  memberId?: string;
  idempotencyKey?: string;
  ministryId?: string;
}

export type EventStatus = 'DRAFT' | 'SCHEDULED' | 'CANCELLED' | 'COMPLETED';

export interface EventRecord {
  id: string;
  title: string;
  description: string | null;
  category: string | null;
  startsAt: string;
  endsAt: string | null;
  venue: string | null;
  status: EventStatus;
  createdAt: string;
  updatedAt: string;
  ministryId?: string | null;
  ministryName?: string | null;
  ministryColor?: string | null;
}

export interface EventPage {
  events: EventRecord[];
  nextStartsAt: string | null;
  nextSequenceId: number | null;
}

export interface EventInput {
  title: string;
  description?: string;
  category?: string;
  startsAt: string;
  endsAt?: string;
  venue?: string;
  status: EventStatus;
  ministryId?: string;
}

export interface AccountRecord {
  id: string;
  code: string;
  name: string;
  category: 'ASSET' | 'LIABILITY' | 'EQUITY' | 'INCOME' | 'EXPENSE';
  active: boolean;
  createdAt: string;
}

export type FinanceMappingType = 'FUND_CREDIT' | 'PAYMENT_METHOD_ASSET' | 'EXPENSE_CATEGORY_DEBIT';

export interface FinanceSourceMapping {
  id: string;
  type: FinanceMappingType;
  sourceKey: string;
  accountId: string;
  accountCode: string;
  accountName: string;
  accountCategory: AccountRecord['category'];
}

export interface JournalRecord {
  id: string;
  entryDate: string;
  currency: string;
  reference: string | null;
  description: string;
  status: 'DRAFT' | 'POSTED';
  debitTotal: string;
  creditTotal: string;
  lineCount: number;
  createdAt: string;
}

export interface JournalLineInput {
  accountId: string;
  description?: string;
  debit: string;
  credit: string;
}

export interface JournalInput {
  entryDate: string;
  currency: string;
  reference?: string;
  description: string;
  lines: JournalLineInput[];
}

export interface LedgerLine {
  journalId: string;
  entryDate: string;
  reference: string | null;
  description: string;
  lineDescription: string | null;
  accountCode: string;
  accountName: string;
  currency: string;
  debit: string;
  credit: string;
}

export interface ExpenseRecord {
  id: string;
  category: string;
  vendor: string | null;
  description: string;
  incurredOn: string;
  amount: string;
  currency: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'PAID';
  decisionNote: string | null;
  paymentMethod: ContributionRecord['method'] | null;
  paidOn: string | null;
  createdAt: string;
  version?: number;
  ministryId?: string | null;
}

export interface ExpenseInput {
  category: string;
  vendor?: string;
  description: string;
  incurredOn: string;
  amount: string;
  currency: string;
  ministryId?: string;
}

export interface AttendanceSession {
  id: string;
  title: string;
  heldOn: string;
  notes: string | null;
  attendeeCount: number;
  presentCount: number;
  createdAt: string;
  ministryId?: string | null;
}

export interface AttendancePerson {
  personId: string;
  personName: string;
  status: 'PRESENT' | 'ABSENT' | 'EXCUSED';
  recordedAt: string;
}

export interface OperationsPerson {
  id: string;
  name: string;
}

export interface AssetRecord {
  id: string;
  assetTag: string;
  name: string;
  category: string;
  acquiredOn: string | null;
  purchaseCost: string | null;
  currency: string;
  location: string | null;
  condition: 'NEW' | 'GOOD' | 'NEEDS_REPAIR' | 'RETIRED';
  active: boolean;
  notes: string | null;
  createdAt: string;
}

export interface MinistryRecord {
  id: string;
  name: string;
  description: string | null;
  leaderPersonId: string | null;
  leaderName: string | null;
  ministryType: 'MINISTRY' | 'DEPARTMENT';
  parentMinistryId: string | null;
  leaderPhotoUrl: string | null;
  active: boolean;
  memberCount: number;
  createdAt: string;
}

export interface MinistryMemberRecord {
  personId: string;
  personName: string;
  role: string;
  joinedAt: string;
  profilePhotoUrl: string | null;
}

export interface CmsPage {
  id: string;
  slug: string;
  title: string;
  body: string;
  status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
  pageType: CmsPageType;
  navigationLabel: string | null;
  excerpt: string | null;
  heroTitle: string | null;
  heroSubtitle: string | null;
  heroImageUrl: string | null;
  seoTitle: string | null;
  seoDescription: string | null;
  featured: boolean;
  sortOrder: number;
  sections: CmsSection[];
  design: CmsDesign;
  createdAt: string;
  updatedAt: string;
  publishedAt: string | null;
}

export type CmsPageType = 'HOME' | 'ABOUT' | 'MINISTRIES' | 'EVENTS' | 'GIVING' | 'CONTACT' | 'NEWS' | 'STANDARD';
export type CmsSectionType = 'TEXT' | 'HIGHLIGHT' | 'IMAGE' | 'CALL_TO_ACTION' | 'QUOTE';
export interface CmsSection {
  type: CmsSectionType;
  heading?: string;
  body?: string;
  imageUrl?: string;
  buttonText?: string;
  buttonUrl?: string;
}
export interface CmsDesign {
  theme: 'FOREST' | 'OCEAN' | 'SAND' | 'PLUM';
  heroLayout: 'SPLIT' | 'CENTERED' | 'MINIMAL';
}
export interface CmsPageInput {
  slug: string;
  title: string;
  body: string;
  pageType: CmsPageType;
  navigationLabel: string;
  excerpt: string;
  heroTitle: string;
  heroSubtitle: string;
  heroImageUrl: string;
  seoTitle: string;
  seoDescription: string;
  featured: boolean;
  sortOrder: number;
  sections: CmsSection[];
  design: CmsDesign;
}

export interface OperationsReport {
  activeMembers: number;
  expenseCount: number;
  expenses: { currency: string; count: number; paidAmount: string; pendingAmount: string }[];
  attendance: { sessions: number; marks: number; present: number };
  activeAssets: number;
  activeMinistries: number;
  publishedPages: number;
  contributions: { currency: string; count: number; grossReceived: string; reversedAmount: string; netAmount: string }[];
  ledgerTotals: { category: string; currency: string; debitTotal: string; creditTotal: string }[];
}

export interface DocumentRecord {
  id: string;
  title: string;
  filename: string;
  contentType: string;
  fileSize: number;
  category: string;
  createdAt: string;
  memberId: string | null;
  ministryId: string | null;
  archivedAt: string | null;
}

const API_BASE_URL_KEY = 'tumsda-api-base-url';
const defaultApiBaseUrl = (import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');

export function getApiBaseUrl(): string {
  return localStorage.getItem(API_BASE_URL_KEY) || defaultApiBaseUrl;
}

export function saveApiBaseUrl(value: string): string {
  let url: URL;
  try {
    url = new URL(value.trim());
  } catch {
    throw new Error('Enter a valid API address, such as http://127.0.0.1:8080.');
  }
  const isLoopback = url.hostname === 'localhost' || url.hostname === '127.0.0.1' || url.hostname === '[::1]';
  if ((url.protocol !== 'https:' && !(url.protocol === 'http:' && isLoopback))
      || url.username || url.password || url.search || url.hash) {
    throw new Error('Use HTTPS for remote APIs. HTTP is allowed only for localhost, with no credentials or query string.');
  }
  const normalized = url.toString().replace(/\/+$/, '');
  localStorage.setItem(API_BASE_URL_KEY, normalized);
  return normalized;
}

export async function getApiHealth(): Promise<ApiHealth> {
  const controller = new AbortController();
  const timeout = window.setTimeout(() => controller.abort(), 25000);
  try {
    const response = await fetch(`${getApiBaseUrl()}/api/v1/health`, {
      headers: { Accept: 'application/json' },
      signal: controller.signal,
    });
    if (!response.ok) throw new Error(`Java API returned ${response.status}`);
    const health = (await response.json()) as ApiHealth;
    if (health.status !== 'UP') throw new Error('Java API is not healthy');
    return health;
  } finally {
    window.clearTimeout(timeout);
  }
}

class ApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message);
    this.name = 'ApiError';
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(`${getApiBaseUrl()}${path}`, {
    ...init,
    headers: {
      Accept: 'application/json',
      ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      ...init.headers,
    },
  });
  if (!response.ok) {
    let message = `Request failed (${response.status})`;
    try {
      const body = await response.json() as { message?: string; detail?: string; title?: string };
      message = body.detail || body.message || (body.title && body.title !== 'Conflict' ? body.title : message);
    } catch {
      // Keep the HTTP status message when the server does not return JSON.
    }
    throw new ApiError(message, response.status);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export function getAuthStatus(): Promise<AuthStatus> {
  return request('/api/v1/auth/status');
}

export function signIn(username: string, password: string): Promise<AuthSession> {
  return request<AuthSession>('/api/v1/auth/login', { method: 'POST', body: JSON.stringify({ username, password }) }).catch((failure: unknown) => {
    if (failure instanceof ApiError && failure.status === 401) {
      throw new Error('Sign-in was rejected. Check the username and password, confirm this API address uses the database where the account was created, and ask an administrator to verify the account is active.');
    }
    throw failure;
  });
}

export function refreshAuthSession(refreshToken: string): Promise<AuthSession> {
  return request('/api/v1/auth/refresh', {
    method: 'POST',
    body: JSON.stringify({ refreshToken }),
  });
}

export function createInitialAdmin(payload: {
  setupToken: string;
  churchCode: string;
  churchName: string;
  username: string;
  displayName: string;
  password: string;
}): Promise<AuthSession> {
  return request('/api/v1/auth/bootstrap', { method: 'POST', body: JSON.stringify(payload) });
}

export function signOut(token: string): Promise<void> {
  return request('/api/v1/auth/logout', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
  });
}

export function getMembers(token: string, search: string, signal?: AbortSignal): Promise<Member[]> {
  const params = new URLSearchParams({ limit: '100' });
  if (search.trim()) params.set('search', search.trim());
  return request<Partial<Member>[]>(`/api/v1/members?${params}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal,
  }).then((members) => members.map((member) => ({
    ...member,
    baptismStatus: member.baptismStatus ?? 'UNCONFIRMED',
  }) as Member));
}

export function createMember(token: string, member: MemberInput): Promise<Member> {
  return request('/api/v1/members', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(member),
  });
}

export function updateMember(token: string, id: string, member: MemberInput): Promise<Member> {
  return request(`/api/v1/members/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(member),
  });
}

export async function uploadMemberPhoto(token: string, id: string, file: File): Promise<Member> {
  const body = new FormData();
  body.set('file', file);
  const response = await fetch(`${getApiBaseUrl()}/api/v1/members/${encodeURIComponent(id)}/photo`, {
    method: 'POST', headers: authorized(token), body,
  });
  if (!response.ok) throw new Error(await responseMessage(response));
  return response.json() as Promise<Member>;
}

export async function removeMemberPhoto(token: string, id: string): Promise<Member> {
  return request(`/api/v1/members/${encodeURIComponent(id)}/photo`, { method: 'DELETE', headers: authorized(token) });
}

export function archiveMember(token: string, id: string): Promise<void> {
  return request(`/api/v1/members/${encodeURIComponent(id)}`, {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${token}` },
  });
}

export function getAdminUsers(token: string, signal?: AbortSignal): Promise<AdminUser[]> {
  return request('/api/v1/admin/users', { headers: { Authorization: `Bearer ${token}` }, signal });
}

export function createAdminUser(token: string, user: AdminUserInput & { username: string; password: string }): Promise<AdminUser> {
  return request('/api/v1/admin/users', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(user),
  });
}

export function updateAdminUser(token: string, id: string, user: AdminUserInput & { active: boolean }): Promise<AdminUser> {
  return request(`/api/v1/admin/users/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(user),
  });
}

export function getAuditEvents(
  token: string,
  options: { action?: string; entityType?: string; actor?: string; entityId?: string; from?: string; to?: string; beforeId?: number; limit?: number },
  signal?: AbortSignal,
): Promise<AuditPage> {
  const params = new URLSearchParams({ limit: String(options.limit ?? 50) });
  if (options.action?.trim()) params.set('action', options.action.trim());
  if (options.entityType?.trim()) params.set('entityType', options.entityType.trim());
  if (options.actor?.trim()) params.set('actor', options.actor.trim());
  if (options.entityId?.trim()) params.set('entityId', options.entityId.trim());
  if (options.from) params.set('from', options.from);
  if (options.to) params.set('to', options.to);
  if (options.beforeId !== undefined) params.set('beforeId', String(options.beforeId));
  return request(`/api/v1/audit?${params}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal,
  });
}

export function clearAuditEvents(token: string, reason?: string): Promise<AuditClearResult> {
  return request('/api/v1/audit', {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${token}` },
    body: reason ? JSON.stringify({ reason }) : undefined,
  });
}

export function getContributions(
  token: string,
  options: { from?: string; to?: string; beforeId?: number; limit?: number },
  signal?: AbortSignal,
): Promise<ContributionPage> {
  const params = new URLSearchParams({ limit: String(options.limit ?? 50) });
  if (options.from) params.set('from', options.from);
  if (options.to) params.set('to', options.to);
  if (options.beforeId !== undefined) params.set('beforeId', String(options.beforeId));
  return request(`/api/v1/contributions?${params}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal,
  });
}

export function getContributionSummary(
  token: string,
  options: { from?: string; to?: string },
  signal?: AbortSignal,
): Promise<ContributionSummary[]> {
  const params = new URLSearchParams();
  if (options.from) params.set('from', options.from);
  if (options.to) params.set('to', options.to);
  return request(`/api/v1/contributions/summary?${params}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal,
  });
}

export function createContribution(token: string, contribution: ContributionInput): Promise<ContributionRecord> {
  return request('/api/v1/contributions', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(contribution),
  });
}

export function reverseContribution(
  token: string,
  id: string,
  payload: { reason: string; reversalDate: string },
): Promise<ContributionRecord> {
  return request(`/api/v1/contributions/${encodeURIComponent(id)}/reverse`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(payload),
  });
}

export function getEvents(
  token: string,
  options: {
    from?: string;
    to?: string;
    status?: EventStatus;
    afterStartsAt?: string;
    afterSequenceId?: number;
    limit?: number;
  },
  signal?: AbortSignal,
): Promise<EventPage> {
  const params = new URLSearchParams({ limit: String(options.limit ?? 50) });
  if (options.from) params.set('from', options.from);
  if (options.to) params.set('to', options.to);
  if (options.status) params.set('status', options.status);
  if (options.afterStartsAt) params.set('afterStartsAt', options.afterStartsAt);
  if (options.afterSequenceId !== undefined) params.set('afterSequenceId', String(options.afterSequenceId));
  return request(`/api/v1/events?${params}`, {
    headers: { Authorization: `Bearer ${token}` },
    signal,
  });
}

export function createEvent(token: string, event: EventInput): Promise<EventRecord> {
  return request('/api/v1/events', {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(event),
  });
}

export function updateEvent(token: string, id: string, event: EventInput): Promise<EventRecord> {
  return request(`/api/v1/events/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { Authorization: `Bearer ${token}` },
    body: JSON.stringify(event),
  });
}

export function cancelEvent(token: string, id: string): Promise<EventRecord> {
  return request(`/api/v1/events/${encodeURIComponent(id)}/cancel`, {
    method: 'POST', headers: { Authorization: `Bearer ${token}` },
  });
}

function authorized(token: string): HeadersInit {
  return { Authorization: `Bearer ${token}` };
}

export function getAccounts(token: string, signal?: AbortSignal): Promise<AccountRecord[]> {
  return request('/api/v1/finance/accounts', { headers: authorized(token), signal });
}

export function createAccount(token: string, payload: { code: string; name: string; category: AccountRecord['category'] }): Promise<AccountRecord> {
  return request('/api/v1/finance/accounts', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function getFinanceSourceMappings(token: string, signal?: AbortSignal): Promise<FinanceSourceMapping[]> {
  return request('/api/v1/finance/source-mappings', { headers: authorized(token), signal });
}

export function setFinanceSourceMapping(token: string, payload: {
  type: FinanceMappingType;
  sourceKey: string;
  accountId: string;
}): Promise<FinanceSourceMapping> {
  return request('/api/v1/finance/source-mappings', { method: 'PUT', headers: authorized(token), body: JSON.stringify(payload) });
}

export function getJournals(token: string, signal?: AbortSignal): Promise<JournalRecord[]> {
  return request('/api/v1/finance/journals', { headers: authorized(token), signal });
}

export function createJournal(token: string, payload: JournalInput): Promise<JournalRecord> {
  return request('/api/v1/finance/journals', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function postJournal(token: string, id: string): Promise<JournalRecord> {
  return request(`/api/v1/finance/journals/${encodeURIComponent(id)}/post`, { method: 'POST', headers: authorized(token) });
}

export function getLedger(token: string, accountId: string, signal?: AbortSignal): Promise<LedgerLine[]> {
  const params = new URLSearchParams({ accountId });
  return request(`/api/v1/finance/ledger?${params}`, { headers: authorized(token), signal });
}

export function getExpenses(token: string, signal?: AbortSignal): Promise<ExpenseRecord[]> {
  return request('/api/v1/expenses', { headers: authorized(token), signal });
}

export function createExpense(token: string, payload: ExpenseInput): Promise<ExpenseRecord> {
  return request('/api/v1/expenses', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function decideExpense(
  token: string,
  id: string,
  status: 'APPROVED' | 'REJECTED',
  note?: string,
  expectedVersion?: number,
): Promise<ExpenseRecord> {
  return request(`/api/v1/expenses/${encodeURIComponent(id)}/decision`, {
    method: 'POST', headers: authorized(token), body: JSON.stringify({ status, note, expectedVersion }),
  });
}

export function payExpense(token: string, id: string, payload: {
  paidOn: string;
  method: ContributionRecord['method'];
  expectedVersion?: number;
}): Promise<ExpenseRecord> {
  return request(`/api/v1/expenses/${encodeURIComponent(id)}/pay`, {
    method: 'POST', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function getAttendanceSessions(token: string, signal?: AbortSignal): Promise<AttendanceSession[]> {
  return request('/api/v1/attendance/sessions', { headers: authorized(token), signal });
}

export function createAttendanceSession(token: string, payload: { title: string; heldOn: string; notes?: string; ministryId?: string }): Promise<AttendanceSession> {
  return request('/api/v1/attendance/sessions', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function getAttendancePeople(token: string, sessionId: string, signal?: AbortSignal): Promise<AttendancePerson[]> {
  return request(`/api/v1/attendance/sessions/${encodeURIComponent(sessionId)}/people`, { headers: authorized(token), signal });
}

export function getAttendanceDirectory(token: string, signal?: AbortSignal): Promise<OperationsPerson[]> {
  return request('/api/v1/attendance/people', { headers: authorized(token), signal });
}

export function recordAttendance(token: string, sessionId: string, payload: { personId: string; status: AttendancePerson['status'] }): Promise<AttendanceSession> {
  return request(`/api/v1/attendance/sessions/${encodeURIComponent(sessionId)}/entries`, {
    method: 'POST', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function getAssets(token: string, signal?: AbortSignal): Promise<AssetRecord[]> {
  return request('/api/v1/assets', { headers: authorized(token), signal });
}

export function createAsset(token: string, payload: Omit<AssetRecord, 'id' | 'active' | 'createdAt'>): Promise<AssetRecord> {
  return request('/api/v1/assets', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function updateAsset(token: string, id: string, payload: { condition: AssetRecord['condition']; location: string; active: boolean }): Promise<AssetRecord> {
  return request(`/api/v1/assets/${encodeURIComponent(id)}`, { method: 'PUT', headers: authorized(token), body: JSON.stringify(payload) });
}

function normalizeMinistryRecord(value: unknown): MinistryRecord {
  if (!value || typeof value !== 'object') throw new Error('The Ministries API returned an invalid group record.');
  const record = value as Record<string, unknown>;
  if (typeof record.id !== 'string' || typeof record.name !== 'string') {
    throw new Error('The Ministries API response is incompatible. Restart or update the Java API, then refresh this page.');
  }
  const rawType = record.ministryType ?? record.groupType ?? record.type;
  const ministryType = typeof rawType === 'string' && rawType.toUpperCase() === 'DEPARTMENT' ? 'DEPARTMENT' : 'MINISTRY';
  const rawActive = record.active;
  const active = rawActive === undefined || rawActive === null
    ? true
    : rawActive === true || rawActive === 1 || (typeof rawActive === 'string' && rawActive.toLowerCase() === 'true');
  const rawMemberCount = Number(record.memberCount ?? record.assignmentCount ?? 0);
  return {
    id: record.id,
    name: record.name,
    description: typeof record.description === 'string' ? record.description : null,
    leaderPersonId: typeof record.leaderPersonId === 'string' ? record.leaderPersonId : null,
    leaderName: typeof record.leaderName === 'string' ? record.leaderName : null,
    ministryType,
    parentMinistryId: typeof record.parentMinistryId === 'string' ? record.parentMinistryId : null,
    leaderPhotoUrl: typeof record.leaderPhotoUrl === 'string' ? record.leaderPhotoUrl : null,
    active,
    memberCount: Number.isFinite(rawMemberCount) ? rawMemberCount : 0,
    createdAt: typeof record.createdAt === 'string' ? record.createdAt : '',
  };
}

export function getMinistries(token: string, signal?: AbortSignal): Promise<MinistryRecord[]> {
  return request<unknown[]>('/api/v1/ministries', { headers: authorized(token), signal }).then((groups) => groups.map(normalizeMinistryRecord));
}

export function getMinistryDirectory(token: string, signal?: AbortSignal): Promise<OperationsPerson[]> {
  return request('/api/v1/ministries/people', { headers: authorized(token), signal });
}

export function createMinistry(token: string, payload: {
  name: string;
  description?: string;
  leaderPersonId?: string;
  ministryType?: MinistryRecord['ministryType'];
  parentMinistryId?: string;
}): Promise<MinistryRecord> {
  return request('/api/v1/ministries', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function updateMinistry(token: string, id: string, payload: {
  name: string;
  description?: string;
  leaderPersonId?: string;
  ministryType: MinistryRecord['ministryType'];
  parentMinistryId?: string;
  active: boolean;
}): Promise<MinistryRecord> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}`, { method: 'PUT', headers: authorized(token), body: JSON.stringify(payload) });
}

export function archiveMinistry(token: string, id: string): Promise<void> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}`, { method: 'DELETE', headers: authorized(token) });
}

export function getMinistryMembers(token: string, id: string, signal?: AbortSignal): Promise<MinistryMemberRecord[]> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}/members`, { headers: authorized(token), signal });
}

export function addMinistryMember(token: string, id: string, payload: { personId: string; role: string; joinedAt: string }): Promise<void> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}/members`, {
    method: 'POST', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function updateMinistryMember(token: string, id: string, personId: string, payload: { role: string; joinedAt: string }): Promise<void> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}/members/${encodeURIComponent(personId)}`, {
    method: 'PUT', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function removeMinistryMember(token: string, id: string, personId: string): Promise<void> {
  return request(`/api/v1/ministries/${encodeURIComponent(id)}/members/${encodeURIComponent(personId)}`, {
    method: 'DELETE', headers: authorized(token),
  });
}

export function getOperationsReport(
  token: string,
  options: { from?: string; to?: string } = {},
  signal?: AbortSignal,
): Promise<OperationsReport> {
  const params = new URLSearchParams();
  if (options.from) params.set('from', options.from);
  if (options.to) params.set('to', options.to);
  const query = params.size > 0 ? `?${params}` : '';
  return request(`/api/v1/reports/summary${query}`, { headers: authorized(token), signal });
}

export function getCmsPages(token: string, signal?: AbortSignal): Promise<CmsPage[]> {
  return request<unknown>('/api/v1/cms/pages', { headers: authorized(token), signal }).then((response) => {
    if (!Array.isArray(response)) throw new Error('The CMS API returned an invalid page list. Restart the Java API, then refresh this page.');
    return response.map(normalizeCmsPage);
  });
}

function normalizeCmsPage(value: unknown): CmsPage {
  if (!value || typeof value !== 'object') throw new Error('The CMS API returned an invalid page record.');
  const record = value as Record<string, unknown>;
  if (typeof record.id !== 'string') {
    throw new Error('The CMS API response is incompatible. Restart or update the Java API, then refresh this page.');
  }
  const body = typeof record.body === 'string' ? record.body : '';
  const sections = Array.isArray(record.sections)
    ? record.sections.map((value): CmsSection => {
      const section = value && typeof value === 'object' ? value as Record<string, unknown> : {};
      const types: CmsSectionType[] = ['TEXT', 'HIGHLIGHT', 'IMAGE', 'CALL_TO_ACTION', 'QUOTE'];
      const type = types.includes(section.type as CmsSectionType) ? section.type as CmsSectionType : 'TEXT';
      return {
        type,
        heading: typeof section.heading === 'string' ? section.heading : undefined,
        body: typeof section.body === 'string' ? section.body : undefined,
        imageUrl: typeof section.imageUrl === 'string' ? section.imageUrl : undefined,
        buttonText: typeof section.buttonText === 'string' ? section.buttonText : undefined,
        buttonUrl: typeof section.buttonUrl === 'string' ? section.buttonUrl : undefined,
      };
    })
    : body ? [{ type: 'TEXT' as const, heading: 'Page content', body }] : [];
  const pageTypes: CmsPageType[] = ['HOME', 'ABOUT', 'MINISTRIES', 'EVENTS', 'GIVING', 'CONTACT', 'NEWS', 'STANDARD'];
  const statuses: CmsPage['status'][] = ['DRAFT', 'PUBLISHED', 'ARCHIVED'];
  const themes: CmsDesign['theme'][] = ['FOREST', 'OCEAN', 'SAND', 'PLUM'];
  const layouts: CmsDesign['heroLayout'][] = ['SPLIT', 'CENTERED', 'MINIMAL'];
  const designRecord = record.design && typeof record.design === 'object' ? record.design as Record<string, unknown> : {};
  return {
    id: record.id,
    slug: typeof record.slug === 'string' ? record.slug : '',
    title: typeof record.title === 'string' ? record.title : 'Untitled page',
    body,
    status: statuses.includes(record.status as CmsPage['status']) ? record.status as CmsPage['status'] : 'DRAFT',
    pageType: pageTypes.includes(record.pageType as CmsPageType) ? record.pageType as CmsPageType : 'STANDARD',
    navigationLabel: typeof record.navigationLabel === 'string' ? record.navigationLabel : null,
    excerpt: typeof record.excerpt === 'string' ? record.excerpt : null,
    heroTitle: typeof record.heroTitle === 'string' ? record.heroTitle : null,
    heroSubtitle: typeof record.heroSubtitle === 'string' ? record.heroSubtitle : null,
    heroImageUrl: typeof record.heroImageUrl === 'string' ? record.heroImageUrl : null,
    seoTitle: typeof record.seoTitle === 'string' ? record.seoTitle : null,
    seoDescription: typeof record.seoDescription === 'string' ? record.seoDescription : null,
    featured: record.featured === true,
    sortOrder: typeof record.sortOrder === 'number' && Number.isFinite(record.sortOrder) ? record.sortOrder : 0,
    sections,
    design: {
      theme: themes.includes(designRecord.theme as CmsDesign['theme']) ? designRecord.theme as CmsDesign['theme'] : 'FOREST',
      heroLayout: layouts.includes(designRecord.heroLayout as CmsDesign['heroLayout']) ? designRecord.heroLayout as CmsDesign['heroLayout'] : 'SPLIT',
    },
    createdAt: typeof record.createdAt === 'string' ? record.createdAt : '',
    updatedAt: typeof record.updatedAt === 'string' ? record.updatedAt : '',
    publishedAt: typeof record.publishedAt === 'string' ? record.publishedAt : null,
  };
}

export function createCmsPage(token: string, payload: CmsPageInput): Promise<CmsPage> {
  return request('/api/v1/cms/pages', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function updateCmsPage(token: string, id: string, payload: CmsPageInput): Promise<CmsPage> {
  return request(`/api/v1/cms/pages/${encodeURIComponent(id)}`, { method: 'PUT', headers: authorized(token), body: JSON.stringify(payload) });
}

export function publishCmsPage(token: string, id: string): Promise<CmsPage> {
  return request(`/api/v1/cms/pages/${encodeURIComponent(id)}/publish`, { method: 'POST', headers: authorized(token) });
}

export function archiveCmsPage(token: string, id: string): Promise<void> {
  return request(`/api/v1/cms/pages/${encodeURIComponent(id)}`, { method: 'DELETE', headers: authorized(token) });
}

export function getDocuments(token: string, options: { memberId?: string; ministryId?: string } = {}, signal?: AbortSignal): Promise<DocumentRecord[]> {
  const params = new URLSearchParams();
  if (options.memberId) params.set('memberId', options.memberId);
  if (options.ministryId) params.set('ministryId', options.ministryId);
  const query = params.size > 0 ? `?${params}` : '';
  return request(`/api/v1/documents${query}`, { headers: authorized(token), signal });
}

export async function uploadDocument(token: string, title: string, category: string, file: File,
  owner: { memberId?: string; ministryId?: string } = {}): Promise<DocumentRecord> {
  const body = new FormData();
  body.set('title', title);
  body.set('category', category);
  body.set('file', file);
  if (owner.memberId) body.set('memberId', owner.memberId);
  if (owner.ministryId) body.set('ministryId', owner.ministryId);
  const response = await fetch(`${getApiBaseUrl()}/api/v1/documents`, {
    method: 'POST', headers: authorized(token), body,
  });
  if (!response.ok) {
    throw new Error(await responseMessage(response));
  }
  return response.json() as Promise<DocumentRecord>;
}

export function archiveDocument(token: string, id: string): Promise<void> {
  return request(`/api/v1/documents/${encodeURIComponent(id)}`, { method: 'DELETE', headers: authorized(token) });
}

async function responseMessage(response: Response): Promise<string> {
  let message = `Request failed (${response.status})`;
  try { const result = await response.json() as { detail?: string; message?: string }; message = result.detail || result.message || message; } catch { /* use status */ }
  return message;
}

export async function downloadDocument(token: string, id: string, filename: string): Promise<void> {
  const response = await fetch(`${getApiBaseUrl()}/api/v1/documents/${encodeURIComponent(id)}/download`, { headers: authorized(token) });
  if (!response.ok) throw new Error(`Could not download document (${response.status})`);
  const blob = await response.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export interface SetupStatus {
  churchCode: string;
  churchName: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  defaultCurrency: string;
  profileCompleted: boolean;
  currencyConfirmed: boolean;
  accountCount: number;
  fundMappingCount: number;
  paymentMappingCount: number;
  expenseMappingCount: number;
  givingMappingsReady: boolean;
  expenseMappingsReady: boolean;
  activeMemberCount: number;
  contributionCount: number;
  checklistComplete: boolean;
}

export interface ChurchProfileInput {
  churchName: string;
  phone?: string;
  email?: string;
  address?: string;
  defaultCurrency?: string;
  confirmCurrency?: boolean;
}

export interface StandardTemplateResult {
  accountsCreated: number;
  mappingsCreated: number;
  totalAccounts: number;
  totalMappings: number;
}

export interface ParsedImportSheet {
  filename: string;
  headers: string[];
  rows: string[][];
  suggestedMapping: Record<string, number>;
}

export type ImportRowStatus = 'VALID' | 'DUPLICATE' | 'ERROR';

export interface ImportPreviewRow {
  rowNumber: number;
  status: ImportRowStatus;
  message: string;
  firstName: string;
  middleName: string | null;
  lastName: string;
  preferredName: string | null;
  phone: string | null;
  email: string | null;
  address: string | null;
  membershipNumber: string | null;
  membershipDate: string | null;
  baptismStatus: Member['baptismStatus'];
  baptismDate: string | null;
}

export interface ImportPreviewResponse {
  totalRows: number;
  validCount: number;
  duplicateCount: number;
  errorCount: number;
  rows: ImportPreviewRow[];
}

export interface ImportRowIssue {
  rowNumber: number;
  status: ImportRowStatus;
  message: string;
}

export interface ImportCommitResponse {
  batchId: string;
  filename: string;
  importedCount: number;
  skippedDuplicates: number;
  errorCount: number;
  rowErrors: ImportRowIssue[];
}

export interface ImportBatchSummary {
  id: string;
  filename: string;
  importedCount: number;
  skippedCount: number;
  status: 'COMPLETED' | 'UNDONE';
  createdAt: string;
  undoneAt: string | null;
}

export interface UndoImportBatchResponse {
  batchId: string;
  removedCount: number;
  status: string;
}

export function getSetupStatus(token: string, signal?: AbortSignal): Promise<SetupStatus> {
  return request('/api/v1/setup/status', { headers: authorized(token), signal });
}

export function updateChurchProfile(token: string, payload: ChurchProfileInput): Promise<SetupStatus> {
  return request('/api/v1/setup/profile', { method: 'PUT', headers: authorized(token), body: JSON.stringify(payload) });
}

export function updateChurchCurrency(token: string, currency: string): Promise<SetupStatus> {
  return request('/api/v1/setup/currency', { method: 'PUT', headers: authorized(token), body: JSON.stringify({ currency }) });
}

export function applyStandardChurchTemplate(token: string): Promise<StandardTemplateResult> {
  return request('/api/v1/finance/standard-template', { method: 'POST', headers: authorized(token) });
}

export async function parseMemberImport(token: string, file: File): Promise<ParsedImportSheet> {
  const body = new FormData();
  body.set('file', file);
  const response = await fetch(`${getApiBaseUrl()}/api/v1/members/import/parse`, {
    method: 'POST',
    headers: authorized(token),
    body,
  });
  if (!response.ok) {
    throw new Error(await responseMessage(response));
  }
  return response.json() as Promise<ParsedImportSheet>;
}

export function previewMemberImport(
  token: string,
  columnMapping: Record<string, number>,
  rows: string[][],
): Promise<ImportPreviewResponse> {
  return request('/api/v1/members/import/preview', {
    method: 'POST',
    headers: authorized(token),
    body: JSON.stringify({ columnMapping, rows }),
  });
}

export function commitMemberImport(
  token: string,
  payload: { filename: string; skipDuplicates: boolean; columnMapping: Record<string, number>; rows: string[][] },
): Promise<ImportCommitResponse> {
  return request('/api/v1/members/import', {
    method: 'POST',
    headers: authorized(token),
    body: JSON.stringify(payload),
  });
}

export function getMemberImportBatches(token: string, signal?: AbortSignal): Promise<ImportBatchSummary[]> {
  return request('/api/v1/members/import/batches', { headers: authorized(token), signal });
}

export function undoMemberImportBatch(token: string, batchId: string): Promise<UndoImportBatchResponse> {
  return request(`/api/v1/members/import/${encodeURIComponent(batchId)}/undo`, {
    method: 'POST',
    headers: authorized(token),
  });
}

export function revealMemberContact(token: string, id: string): Promise<RevealedMemberContact> {
  return request(`/api/v1/members/${encodeURIComponent(id)}/reveal`, {
    method: 'POST',
    headers: authorized(token),
  });
}

export interface ReferenceCheckResult {
  normalizedReference: string;
  validFormat: boolean;
  duplicate: boolean;
  existingId: string | null;
  existingDate: string | null;
  existingDonor: string | null;
  existingAmount: string | null;
  existingCurrency: string | null;
}

export interface StatementFundTotal {
  fund: string;
  count: number;
  grossReceived: string;
  reversedAmount: string;
  netAmount: string;
}

export interface AnnualStatementResponse {
  year: number;
  donorName: string;
  membershipNumber: string | null;
  currency: string;
  grossReceived: string;
  reversedAmount: string;
  netAmount: string;
  fundTotals: StatementFundTotal[];
  records: ContributionRecord[];
}

export function createContributionBatch(token: string, items: ContributionInput[]): Promise<ContributionRecord[]> {
  return request('/api/v1/contributions/batch', {
    method: 'POST',
    headers: authorized(token),
    body: JSON.stringify(items),
  });
}

export function checkContributionReference(
  token: string,
  method: ContributionRecord['method'],
  reference: string,
  signal?: AbortSignal,
): Promise<ReferenceCheckResult> {
  const params = new URLSearchParams({ method, reference });
  return request(`/api/v1/contributions/check-reference?${params}`, { headers: authorized(token), signal });
}

export function getMemberGivingStatement(
  token: string,
  year: number,
  opts: { memberId?: string; donorName?: string },
  signal?: AbortSignal,
): Promise<AnnualStatementResponse> {
  const params = new URLSearchParams({ year: String(year) });
  if (opts.memberId) params.set('memberId', opts.memberId);
  if (opts.donorName) params.set('donorName', opts.donorName);
  return request(`/api/v1/contributions/statement?${params}`, { headers: authorized(token), signal });
}

async function fetchAuthorizedBlob(token: string, path: string): Promise<Blob> {
  const response = await fetch(`${getApiBaseUrl()}${path}`, { headers: authorized(token) });
  if (!response.ok) {
    throw new Error(await responseMessage(response));
  }
  return response.blob();
}

export async function openReceiptPdf(token: string, contributionId: string): Promise<void> {
  const blob = await fetchAuthorizedBlob(token, `/api/v1/contributions/${encodeURIComponent(contributionId)}/receipt.pdf`);
  const url = URL.createObjectURL(blob);
  window.open(url, '_blank', 'noopener');
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

export async function downloadStatementPdf(
  token: string,
  year: number,
  opts: { memberId?: string; donorName?: string },
): Promise<void> {
  const params = new URLSearchParams({ year: String(year) });
  if (opts.memberId) params.set('memberId', opts.memberId);
  if (opts.donorName) params.set('donorName', opts.donorName);
  const blob = await fetchAuthorizedBlob(token, `/api/v1/contributions/statement.pdf?${params}`);
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `giving-statement-${year}.pdf`;
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 2000);
}

export interface PeriodCloseRecord {
  id: string;
  label: string;
  periodStart: string;
  periodEnd: string;
  notes: string | null;
  closedByName: string | null;
  createdAt: string;
  reopenedAt: string | null;
  reopenedByName: string | null;
}

export interface BudgetRecord {
  id: string;
  budgetYear: number;
  itemType: 'INCOME' | 'EXPENSE';
  categoryOrFund: string;
  annualAmount: string;
  currency: string;
  notes: string | null;
  version: number;
  updatedAt: string;
}

export interface PendingApprovalsResponse {
  pendingExpenses: ExpenseRecord[];
  approvedExpenses: ExpenseRecord[];
  draftJournals: JournalRecord[];
}

export function getPeriodCloses(token: string, signal?: AbortSignal): Promise<PeriodCloseRecord[]> {
  return request('/api/v1/finance/periods/closes', { headers: authorized(token), signal });
}

export function closeAccountingPeriod(
  token: string,
  payload: { label?: string; periodStart: string; periodEnd: string; notes?: string },
): Promise<PeriodCloseRecord> {
  return request('/api/v1/finance/periods/close', {
    method: 'POST',
    headers: authorized(token),
    body: JSON.stringify(payload),
  });
}

export function reopenAccountingPeriod(token: string, id: string): Promise<PeriodCloseRecord> {
  return request(`/api/v1/finance/periods/${encodeURIComponent(id)}/reopen`, {
    method: 'POST',
    headers: authorized(token),
  });
}

export function getBudgets(token: string, year: number, signal?: AbortSignal): Promise<BudgetRecord[]> {
  return request(`/api/v1/finance/budgets?year=${encodeURIComponent(String(year))}`, {
    headers: authorized(token),
    signal,
  });
}

export function saveBudget(
  token: string,
  payload: {
    budgetYear: number;
    itemType: 'INCOME' | 'EXPENSE';
    categoryOrFund: string;
    annualAmount: string;
    currency: string;
    notes?: string;
    expectedVersion?: number;
  },
): Promise<BudgetRecord> {
  return request('/api/v1/finance/budgets', {
    method: 'PUT',
    headers: authorized(token),
    body: JSON.stringify(payload),
  });
}

export function deleteBudget(token: string, id: string): Promise<void> {
  return request(`/api/v1/finance/budgets/${encodeURIComponent(id)}`, {
    method: 'DELETE',
    headers: authorized(token),
  });
}

export function getPendingApprovals(token: string, signal?: AbortSignal): Promise<PendingApprovalsResponse> {
  return request('/api/v1/approvals/pending', { headers: authorized(token), signal });
}

export interface MpesaImportResponse {
  batchId: string;
  importedCount: number;
  autoMatchedCount: number;
  skippedCount: number;
}

export interface MpesaLineRecord {
  id: string;
  receiptNo: string;
  receivedOn: string;
  completedAt: string | null;
  details: string | null;
  payerName: string | null;
  payerPhone: string | null;
  amount: string;
  currency: string;
  matchStatus: 'UNMATCHED' | 'MATCHED' | 'IGNORED';
  matchedContributionId: string | null;
  matchedDonor: string | null;
  matchedFund: string | null;
  suggestedContributionId: string | null;
  suggestedLabel: string | null;
  createdAt: string;
}

export async function importMpesaCsv(token: string, file: File): Promise<MpesaImportResponse> {
  const body = new FormData();
  body.set('file', file);
  const response = await fetch(`${getApiBaseUrl()}/api/v1/mpesa/import`, {
    method: 'POST',
    headers: authorized(token),
    body,
  });
  if (!response.ok) {
    throw new Error(await responseMessage(response));
  }
  return response.json() as Promise<MpesaImportResponse>;
}

export function getMpesaLines(token: string, status = 'ALL', signal?: AbortSignal): Promise<MpesaLineRecord[]> {
  return request(`/api/v1/mpesa/lines?status=${encodeURIComponent(status)}`, { headers: authorized(token), signal });
}

export function matchMpesaLine(
  token: string,
  id: string,
  payload: { contributionId?: string; fund?: string; memberId?: string; donorName?: string; notes?: string },
): Promise<MpesaLineRecord> {
  return request(`/api/v1/mpesa/lines/${encodeURIComponent(id)}/match`, {
    method: 'POST',
    headers: authorized(token),
    body: JSON.stringify(payload),
  });
}

export function ignoreMpesaLine(token: string, id: string): Promise<MpesaLineRecord> {
  return request(`/api/v1/mpesa/lines/${encodeURIComponent(id)}/ignore`, {
    method: 'POST',
    headers: authorized(token),
  });
}

export type ReportTemplateId =
  | 'GIVING_SUMMARY'
  | 'EXPENSES_BY_CATEGORY'
  | 'INCOME_AND_EXPENDITURE'
  | 'FUND_BALANCES'
  | 'BUDGET_VS_ACTUAL'
  | 'MONTHLY_BOARD_PACK'
  | 'ATTENDANCE_TREND'
  | 'MEMBERSHIP';

export interface ReportSection {
  heading: string;
  columns: string[];
  rows: string[][];
  rightAlignColumns: boolean[];
}

export interface ReportDocument {
  template: ReportTemplateId;
  title: string;
  subtitle: string;
  churchName: string;
  defaultCurrency: string;
  fromDate: string | null;
  toDate: string | null;
  generatedAt: string;
  sections: ReportSection[];
}

export function getReportPreview(
  token: string,
  template: ReportTemplateId,
  opts: { from?: string; to?: string } = {},
  signal?: AbortSignal,
): Promise<ReportDocument> {
  const params = new URLSearchParams({ template });
  if (opts.from) params.set('from', opts.from);
  if (opts.to) params.set('to', opts.to);
  return request(`/api/v1/reports/preview?${params}`, { headers: authorized(token), signal });
}

export async function downloadReportFile(
  token: string,
  format: 'pdf' | 'xlsx',
  template: ReportTemplateId,
  opts: { from?: string; to?: string } = {},
): Promise<void> {
  const params = new URLSearchParams({ template });
  if (opts.from) params.set('from', opts.from);
  if (opts.to) params.set('to', opts.to);
  const blob = await fetchAuthorizedBlob(token, `/api/v1/reports/export.${format}?${params}`);
  const url = URL.createObjectURL(blob);
  if (format === 'pdf') {
    window.open(url, '_blank', 'noopener');
    window.setTimeout(() => URL.revokeObjectURL(url), 60_000);
  } else {
    const link = document.createElement('a');
    link.href = url;
    link.download = `tumsda-${template.toLowerCase()}.${format}`;
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 2000);
  }
}

export type OrgUnitType = 'CHURCH' | 'BOARD' | 'DEPARTMENT' | 'MINISTRY' | 'TEAM';

export interface OrgUnitView {
  id: string;
  name: string;
  unitType: OrgUnitType;
  parentId: string | null;
  description: string | null;
  colorToken: 'coral' | 'violet' | 'teal' | 'amber';
  memberCount: number;
  vacantPositionCount: number;
  createdAt: string;
}

export interface OrgPositionView {
  id: string;
  orgUnitId: string;
  title: string;
  isLeader: boolean;
  nominatingRequired: boolean;
  termMonths: number;
  vacant: boolean;
}

export interface OrgAssignmentView {
  id: string;
  positionId: string;
  orgUnitId: string;
  unitName: string;
  positionTitle: string;
  isLeader: boolean;
  personId: string;
  personName: string;
  graduationDate: string | null;
  termStart: string;
  termEnd: string | null;
  status: 'NOMINATED' | 'ACTIVE' | 'HANDED_OVER' | 'ENDED';
  handoverNotes: string | null;
  handedOverAt: string | null;
  expiring14: boolean;
  expiring60: boolean;
  graduatingSoon: boolean;
  multiRole: boolean;
  activeRoleCount: number;
}

export interface OrgAlertsSummary {
  vacantPositions: number;
  expiring14Days: number;
  expiring60Days: number;
  graduatingSoon: number;
  multiRolePeople: number;
}

export interface OrgTreeResponse {
  units: OrgUnitView[];
  positions: OrgPositionView[];
  assignments: OrgAssignmentView[];
  writableUnitIds: string[];
  ministryScoped: boolean;
  alerts: OrgAlertsSummary;
}

export interface AssignmentCreationResult {
  assignment: OrgAssignmentView;
  multiRoleWarning: string | null;
}

export interface HandoverResult {
  endedAssignmentId: string;
  successorAssignment: OrgAssignmentView | null;
  multiRoleWarning: string | null;
}

export interface MemberRoleSummary {
  assignmentId: string;
  unitId: string;
  unitName: string;
  unitType: OrgUnitType;
  positionTitle: string;
  termStart: string;
  termEnd: string | null;
  status: string;
}

export function getOrgTree(token: string, signal?: AbortSignal): Promise<OrgTreeResponse> {
  return request('/api/v1/org/tree', { headers: authorized(token), signal });
}

export function createOrgUnit(
  token: string,
  payload: { name: string; unitType: OrgUnitType; parentId?: string; description?: string; colorToken?: string },
): Promise<OrgUnitView> {
  return request('/api/v1/org/units', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function updateOrgUnit(
  token: string,
  id: string,
  payload: { name: string; unitType: OrgUnitType; parentId?: string; description?: string; colorToken?: string },
): Promise<OrgUnitView> {
  return request(`/api/v1/org/units/${encodeURIComponent(id)}`, {
    method: 'PUT', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function archiveOrgUnit(token: string, id: string): Promise<void> {
  return request(`/api/v1/org/units/${encodeURIComponent(id)}`, { method: 'DELETE', headers: authorized(token) });
}

export function createOrgPosition(
  token: string,
  payload: { orgUnitId: string; title: string; isLeader: boolean; nominatingRequired: boolean; termMonths: number },
): Promise<OrgPositionView> {
  return request('/api/v1/org/positions', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function createOrgAssignment(
  token: string,
  payload: { positionId: string; personId: string; termStart: string; termEnd?: string; nominated: boolean },
): Promise<AssignmentCreationResult> {
  return request('/api/v1/org/assignments', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}

export function approveOrgNomination(token: string, id: string): Promise<OrgAssignmentView> {
  return request(`/api/v1/org/assignments/${encodeURIComponent(id)}/approve-nomination`, {
    method: 'POST', headers: authorized(token),
  });
}

export function handoverOrgAssignment(
  token: string,
  id: string,
  payload: { handoverNotes?: string; successorPersonId?: string; successorTermStart?: string; successorTermEnd?: string },
): Promise<HandoverResult> {
  return request(`/api/v1/org/assignments/${encodeURIComponent(id)}/handover`, {
    method: 'POST', headers: authorized(token), body: JSON.stringify(payload),
  });
}

export function applyOrgStarterTemplate(token: string): Promise<{ unitsCreated: number; positionsCreated: number }> {
  return request('/api/v1/org/template', { method: 'POST', headers: authorized(token) });
}

export function getMemberOrgRoles(token: string, personId: string, signal?: AbortSignal): Promise<MemberRoleSummary[]> {
  return request(`/api/v1/org/people/${encodeURIComponent(personId)}/roles`, { headers: authorized(token), signal });
}

export function markAllAttendancePresent(token: string, sessionId: string): Promise<AttendanceSession> {
  return request(`/api/v1/attendance/sessions/${encodeURIComponent(sessionId)}/mark-all-present`, {
    method: 'POST',
    headers: authorized(token),
  });
}

export function deleteAttendanceSession(token: string, sessionId: string): Promise<void> {
  return request(`/api/v1/attendance/sessions/${encodeURIComponent(sessionId)}`, {
    method: 'DELETE',
    headers: authorized(token),
  });
}

export function deleteAttendanceEntry(token: string, sessionId: string, personId: string): Promise<AttendanceSession> {
  return request(`/api/v1/attendance/sessions/${encodeURIComponent(sessionId)}/entries/${encodeURIComponent(personId)}`, {
    method: 'DELETE',
    headers: authorized(token),
  });
}

export type DashboardRole = 'TREASURER' | 'PASTOR' | 'CLERK' | 'LEADER';

export interface DashboardCard {
  key: string;
  title: string;
  value: string | null;
  metric: string;
  period: string;
  emptyState: string;
  targetModule: string;
}

export interface DashboardResponse {
  activeRole: DashboardRole;
  availableRoles: DashboardRole[];
  currency: string;
  cards: DashboardCard[];
}

export interface NotificationItem {
  id: string;
  kind: 'APPROVAL' | 'TERM_EXPIRY' | 'BIRTHDAY' | 'ATTENDANCE';
  severity: 'info' | 'warning' | 'danger';
  title: string;
  detail: string;
  targetModule: string;
  date: string | null;
}

export function getRoleDashboard(token: string, role?: DashboardRole, signal?: AbortSignal): Promise<DashboardResponse> {
  const query = role ? `?role=${encodeURIComponent(role)}` : '';
  return request(`/api/v1/engagement/dashboard${query}`, { headers: authorized(token), signal });
}

export function getNotifications(token: string, signal?: AbortSignal): Promise<NotificationItem[]> {
  return request('/api/v1/engagement/notifications', { headers: authorized(token), signal });
}

export interface MemberPage {
  members: Member[];
  totalCount: number;
  offset: number;
  limit: number;
  hasMore: boolean;
}

export function getMembersPage(
  token: string,
  params: { search?: string; offset?: number; limit?: number } = {},
  signal?: AbortSignal,
): Promise<MemberPage> {
  const qs = new URLSearchParams();
  if (params.search?.trim()) qs.set('search', params.search.trim());
  if (params.offset !== undefined) qs.set('offset', String(params.offset));
  if (params.limit !== undefined) qs.set('limit', String(params.limit));
  const suffix = qs.toString() ? `?${qs.toString()}` : '';
  return request(`/api/v1/members/page${suffix}`, { headers: authorized(token), signal });
}

export interface BackupStatus {
  databaseStatus: string;
  schemaVersion: string;
  activeMembers: number;
  totalContributions: number;
  lastActivityAt: string | null;
  checkedAt: string;
  guidance: string;
}

export function getBackupStatus(token: string, signal?: AbortSignal): Promise<BackupStatus> {
  return request('/api/v1/system/backup-status', { headers: authorized(token), signal });
}

export async function uploadUserAvatar(token: string, file: File): Promise<{ avatarUrl: string | null }> {
  const body = new FormData();
  body.set('file', file);
  const response = await fetch(`${getApiBaseUrl()}/api/v1/auth/me/avatar`, {
    method: 'POST',
    headers: authorized(token),
    body,
  });
  if (!response.ok) throw new Error(await responseMessage(response));
  return response.json() as Promise<{ avatarUrl: string | null }>;
}

export function removeUserAvatar(token: string): Promise<void> {
  return request('/api/v1/auth/me/avatar', { method: 'DELETE', headers: authorized(token) });
}

export function forgotPassword(identifier: string): Promise<{ message: string }> {
  return request('/api/v1/auth/forgot-password', { method: 'POST', body: JSON.stringify({ identifier }) });
}

export function resetPassword(payload: { identifier: string; code: string; newPassword: string }): Promise<{ message: string }> {
  return request('/api/v1/auth/reset-password', { method: 'POST', body: JSON.stringify(payload) });
}

export interface CommunicationStatus {
  smtpConfigured: boolean;
  smsConfigured: boolean;
  smsProvider: string;
  fromAddress: string;
}

export interface CommunicationLog {
  id: string;
  channel: 'EMAIL' | 'SMS';
  subject: string | null;
  body: string;
  recipientCount: number;
  status: string;
  sentByName: string;
  createdAt: string;
}

export interface CommunicationSendResult {
  channel: string;
  recipientCount: number;
  deliveredCount: number;
  status: string;
  detail: string;
}

export function getCommunicationStatus(token: string, signal?: AbortSignal): Promise<CommunicationStatus> {
  return request('/api/v1/communications/status', { headers: authorized(token), signal });
}

export function getCommunicationLogs(token: string, signal?: AbortSignal): Promise<CommunicationLog[]> {
  return request('/api/v1/communications/logs', { headers: authorized(token), signal });
}

export function sendCommunication(
  token: string,
  payload: { channel: 'EMAIL' | 'SMS'; audience: string; orgUnitId?: string; subject?: string; body: string; customRecipients?: string[] },
): Promise<CommunicationSendResult> {
  return request('/api/v1/communications/send', { method: 'POST', headers: authorized(token), body: JSON.stringify(payload) });
}