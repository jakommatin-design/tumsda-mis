import { Component, Suspense, lazy, useEffect, useMemo, useRef, useState, type ErrorInfo, type FormEvent, type ReactNode } from 'react';
import {
  Building2,
  Calendar,
  Download,
  FileImage,
  FileSpreadsheet,
  FileText,
  FolderTree,
  Lock,
  Pencil,
  Plus,
  RefreshCw,
  Send,
  ShieldCheck,
  Sparkles,
  Trash2,
  Unlock,
  UsersRound,
  X,
} from 'lucide-react';
import {
  applyStandardChurchTemplate,
  archiveCmsPage,
  archiveDocument,
  closeAccountingPeriod,
  createAccount,
  createAsset,
  createAttendanceSession,
  createCmsPage,
  createExpense,
  createJournal,
  decideExpense,
  deleteBudget,
  deleteAttendanceEntry,
  deleteAttendanceSession,
  downloadDocument,
  downloadReportFile,
  getAccounts,
  getAssets,
  getAttendanceDirectory,
  getAttendancePeople,
  getAttendanceSessions,
  getBudgets,
  getCmsPages,
  getDocuments,
  getExpenses,
  getFinanceSourceMappings,
  getJournals,
  getLedger,
  getMinistries,
  getPeriodCloses,
  markAllAttendancePresent,
  getReportPreview,
  getSetupStatus,
  payExpense,
  postJournal,
  publishCmsPage,
  recordAttendance,
  reopenAccountingPeriod,
  saveBudget,
  setFinanceSourceMapping,
  updateAsset,
  updateCmsPage,
  uploadDocument,
  type AccountRecord,
  type AssetRecord,
  type AttendancePerson,
  type AttendanceSession,
  type BudgetRecord,
  type CmsPage,
  type CmsPageInput,
  type CmsPageType,
  type CmsSection,
  type CmsSectionType,
  type ContributionRecord,
  type DocumentRecord,
  type ExpenseRecord,
  type FinanceMappingType,
  type FinanceSourceMapping,
  type JournalRecord,
  type LedgerLine,
  type MinistryRecord,
  type OperationsPerson,
  type PeriodCloseRecord,
  type ReportDocument,
  type ReportTemplateId,
  type SetupStatus,
} from './api';
import DataTable, { type DataColumn, type RowAction } from './components/DataTable';
import {
  ConfirmDialog,
  EmptyState,
  ErrorPanel,
  FormDrawer,
  MemberPicker,
  PageHeader,
  StatusChip,
  useToast,
} from './components/ui';
const MinistriesWorkspace = lazy(() => import('./MinistriesWorkspace'));
import {
  ASSET_CATEGORIES,
  CHURCH_CURRENCY,
  DOCUMENT_CATEGORIES,
  EXPENSE_CATEGORIES,
  FUND_OPTIONS,
  formatAmount,
  formatDate,
  formatDateTime,
  humanizeLabel,
  todayLocal,
} from './format';

export type WorkspaceId = 'finance' | 'expenses' | 'attendance' | 'assets' | 'ministries' | 'reports' | 'website' | 'documents';

export default function OperationsWorkspace({
  moduleId,
  token,
  permissions,
  onNavigate,
}: {
  moduleId: WorkspaceId;
  token: string;
  permissions: string[];
  onNavigate?: (id: string) => void;
}) {
  switch (moduleId) {
    case 'finance': return <FinanceWorkspace token={token} permissions={permissions} />;
    case 'expenses': return <ExpensesWorkspace token={token} permissions={permissions} onNavigate={onNavigate} />;
    case 'attendance': return <AttendanceWorkspace token={token} permissions={permissions} />;
    case 'assets': return <AssetsWorkspace token={token} permissions={permissions} />;
    case 'ministries':
      return (
        <Suspense fallback={<div className="surface" style={{ padding: 24 }}>Loading ministries…</div>}>
          <MinistriesWorkspace token={token} permissions={permissions} />
        </Suspense>
      );
    case 'reports': return <ReportsWorkspace token={token} canRead={permissions.includes('reports.read')} />;
    case 'website': return <CmsWorkspaceErrorBoundary><CmsWorkspace token={token} permissions={permissions} /></CmsWorkspaceErrorBoundary>;
    case 'documents': return <DocumentsWorkspace token={token} permissions={permissions} />;
  }
}

class CmsWorkspaceErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError(): { failed: boolean } { return { failed: true }; }
  componentDidCatch(error: Error, errorInfo: ErrorInfo) {
    console.error('Website pages workspace failed to render.', error, errorInfo);
  }
  render() {
    if (this.state.failed) {
      return (
        <section className="members-workspace surface ops-workspace" role="alert">
          <h2>Website pages could not be displayed</h2>
          <p>Your draft may have saved. Reload and check the page library before trying again.</p>
          <button type="button" className="secondary-button" onClick={() => window.location.reload()}>Reload app</button>
        </section>
      );
    }
    return this.props.children;
  }
}

function WorkspaceFrame({
  eyebrow,
  title,
  description,
  loading,
  error,
  onRefresh,
  actions,
  children,
}: {
  eyebrow: string;
  title: string;
  description: string;
  loading: boolean;
  error: string;
  onRefresh: () => void;
  actions?: ReactNode;
  children: ReactNode;
}) {
  return (
    <section className="members-workspace surface ops-workspace">
      <PageHeader
        eyebrow={eyebrow}
        title={title}
        description={description}
        actions={
          <div className="giving-toolbar-actions">
            <button type="button" className="secondary-button" onClick={onRefresh} disabled={loading}>
              <RefreshCw size={14} /> Refresh
            </button>
            {actions}
          </div>
        }
      />
      {error && <ErrorPanel message={error} onRetry={onRefresh} />}
      {children}
    </section>
  );
}

function FinanceWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('finance.read');
  const canWrite = permissions.includes('finance.write');
  const canPost = permissions.includes('finance.post');
  const [accounts, setAccounts] = useState<AccountRecord[]>([]);
  const [journals, setJournals] = useState<JournalRecord[]>([]);
  const [mappings, setMappings] = useState<FinanceSourceMapping[]>([]);
  const [ledger, setLedger] = useState<LedgerLine[]>([]);
  const [periodCloses, setPeriodCloses] = useState<PeriodCloseRecord[]>([]);
  const [budgets, setBudgets] = useState<BudgetRecord[]>([]);
  const [budgetYear, setBudgetYear] = useState(new Date().getFullYear());
  const [budgetType, setBudgetType] = useState<'INCOME' | 'EXPENSE'>('EXPENSE');
  const [reopenTarget, setReopenTarget] = useState<PeriodCloseRecord | null>(null);
  const [accountId, setAccountId] = useState('');
  const [mappingType, setMappingType] = useState<FinanceMappingType>('FUND_CREDIT');
  const [drawerMode, setDrawerMode] = useState<'account' | 'mapping' | 'journal' | 'period' | 'budget' | null>(null);
  const [applyingTemplate, setApplyingTemplate] = useState(false);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    const onNew = () => {
      if (canWrite && canRead) {
        setDrawerError('');
        setDrawerMode(accounts.length >= 2 ? 'journal' : 'account');
      }
    };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite, canRead, accounts.length]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      getAccounts(token, controller.signal),
      getJournals(token, controller.signal),
      getFinanceSourceMappings(token, controller.signal),
      getPeriodCloses(token, controller.signal),
      getBudgets(token, budgetYear, controller.signal),
    ])
      .then(([nextAccounts, nextJournals, nextMappings, nextPeriods, nextBudgets]) => {
        setAccounts(nextAccounts);
        setJournals(nextJournals);
        setMappings(nextMappings);
        setPeriodCloses(nextPeriods);
        setBudgets(nextBudgets);
        setAccountId((current) => current || nextAccounts[0]?.id || '');
        setError('');
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load finance records.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, budgetYear, refreshKey]);

  useEffect(() => {
    if (!canRead || !accountId) { setLedger([]); return; }
    const controller = new AbortController();
    getLedger(token, accountId, controller.signal)
      .then(setLedger)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load the account ledger.'));
      });
    return () => controller.abort();
  }, [token, canRead, accountId, refreshKey]);

  const submitAccount = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await createAccount(token, {
        code: text(form, 'code'),
        name: text(form, 'name'),
        category: text(form, 'category') as AccountRecord['category'],
      });
      setDrawerMode(null);
      pushToast({ message: 'Chart account added.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not create the account.'));
    } finally {
      setSaving(false);
    }
  };

  const submitMapping = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await setFinanceSourceMapping(token, {
        type: mappingType,
        sourceKey: text(form, 'sourceKey').trim(),
        accountId: text(form, 'mappingAccount'),
      });
      setDrawerMode(null);
      pushToast({ message: 'Source mapping saved.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not save this source mapping.'));
    } finally {
      setSaving(false);
    }
  };

  const applyTemplate = async () => {
    setApplyingTemplate(true);
    setError('');
    try {
      const result = await applyStandardChurchTemplate(token);
      pushToast({
        message: `Standard church template applied (${result.accountsCreated} accounts, ${result.mappingsCreated} mappings added).`,
        tone: 'success',
      });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not apply standard church template.'));
    } finally {
      setApplyingTemplate(false);
    }
  };

  const submitPeriodClose = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await closeAccountingPeriod(token, {
        label: text(form, 'label').trim() || undefined,
        periodStart: text(form, 'periodStart'),
        periodEnd: text(form, 'periodEnd'),
        notes: text(form, 'notes').trim() || undefined,
      });
      setDrawerMode(null);
      pushToast({ message: 'Accounting period closed.', tone: 'success' });
      setRefreshKey((k) => k + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not close accounting period.'));
    } finally {
      setSaving(false);
    }
  };

  const confirmReopenPeriod = async () => {
    if (!reopenTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await reopenAccountingPeriod(token, reopenTarget.id);
      setReopenTarget(null);
      pushToast({ message: 'Accounting period reopened.', tone: 'info' });
      setRefreshKey((k) => k + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not reopen accounting period.'));
    } finally {
      setSaving(false);
    }
  };

  const submitBudget = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await saveBudget(token, {
        budgetYear,
        itemType: budgetType,
        categoryOrFund: text(form, 'categoryOrFund').trim(),
        annualAmount: text(form, 'annualAmount'),
        currency: text(form, 'currency').trim().toUpperCase() || CHURCH_CURRENCY,
        notes: text(form, 'notes').trim() || undefined,
      });
      setDrawerMode(null);
      pushToast({ message: 'Budget target saved.', tone: 'success' });
      setRefreshKey((k) => k + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not save budget.'));
    } finally {
      setSaving(false);
    }
  };

  const submitJournal = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (accounts.length < 2) {
      setDrawerError('Create at least two active chart accounts before entering a journal.');
      return;
    }
    const form = new FormData(event.currentTarget);
    const amount = text(form, 'amount');
    setSaving(true);
    setDrawerError('');
    try {
      await createJournal(token, {
        entryDate: text(form, 'entryDate'),
        currency: text(form, 'currency').toUpperCase() || CHURCH_CURRENCY,
        reference: text(form, 'reference') || undefined,
        description: text(form, 'description'),
        lines: [
          { accountId: text(form, 'debitAccount'), description: text(form, 'description'), debit: amount, credit: '0' },
          { accountId: text(form, 'creditAccount'), description: text(form, 'description'), debit: '0', credit: amount },
        ],
      });
      setDrawerMode(null);
      pushToast({ message: 'Journal saved as draft.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not create the journal.'));
    } finally {
      setSaving(false);
    }
  };

  const post = async (journal: JournalRecord) => {
    setError('');
    try {
      await postJournal(token, journal.id);
      pushToast({ message: 'Journal posted to the ledger.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not post this journal.'));
    }
  };

  const accountColumns: DataColumn<AccountRecord>[] = useMemo(() => [
    { key: 'code', header: 'Code', sortValue: (r) => r.code, render: (r) => r.code },
    { key: 'name', header: 'Account', sortValue: (r) => r.name, render: (r) => <strong>{r.name}</strong> },
    { key: 'category', header: 'Type', sortValue: (r) => r.category, render: (r) => humanizeLabel(r.category) },
    {
      key: 'active',
      header: 'Status',
      sortValue: (r) => (r.active ? 'Active' : 'Inactive'),
      render: (r) => <StatusChip label={r.active ? 'Active' : 'Inactive'} tone={r.active ? 'success' : 'neutral'} />,
    },
  ], []);

  const mappingColumns: DataColumn<FinanceSourceMapping>[] = useMemo(() => [
    {
      key: 'source',
      header: 'Source',
      sortValue: (r) => r.sourceKey,
      render: (r) => (
        <>
          <strong>{humanizeLabel(r.type)}</strong>
          <span>{r.sourceKey}</span>
        </>
      ),
    },
    {
      key: 'account',
      header: 'Mapped account',
      sortValue: (r) => r.accountCode,
      render: (r) => `${r.accountCode} Â· ${r.accountName}`,
    },
    {
      key: 'category',
      header: 'Account type',
      sortValue: (r) => r.accountCategory,
      render: (r) => humanizeLabel(r.accountCategory),
    },
  ], []);

  const journalColumns: DataColumn<JournalRecord>[] = useMemo(() => [
    { key: 'entryDate', header: 'Date', sortValue: (r) => r.entryDate, render: (r) => formatDate(r.entryDate) },
    {
      key: 'description',
      header: 'Journal',
      sortValue: (r) => r.description,
      render: (r) => (
        <>
          <strong>{r.description}</strong>
          <span>{r.reference || r.id.slice(0, 8)} Â· {r.lineCount} lines</span>
        </>
      ),
    },
    { key: 'debit', header: 'Debit', numeric: true, align: 'right', sortValue: (r) => Number(r.debitTotal), render: (r) => formatAmount(r.debitTotal, r.currency) },
    { key: 'credit', header: 'Credit', numeric: true, align: 'right', sortValue: (r) => Number(r.creditTotal), render: (r) => formatAmount(r.creditTotal, r.currency) },
    {
      key: 'status',
      header: 'Status',
      sortValue: (r) => r.status,
      render: (r) => <StatusChip label={humanizeLabel(r.status)} tone={r.status === 'POSTED' ? 'success' : 'warning'} />,
    },
  ], []);

  const journalActions: RowAction<JournalRecord>[] = useMemo(() => (
    canPost
      ? [{
          label: 'Post to ledger',
          icon: <Send size={14} />,
          hidden: (row) => row.status !== 'DRAFT',
          onClick: (row) => void post(row),
        }]
      : []
  ), [canPost]);

  const ledgerColumns: DataColumn<LedgerLine>[] = useMemo(() => [
    { key: 'entryDate', header: 'Date', sortValue: (r) => r.entryDate, render: (r) => formatDate(r.entryDate) },
    {
      key: 'description',
      header: 'Entry',
      sortValue: (r) => r.description,
      render: (r) => (
        <>
          <strong>{r.description}</strong>
          <span>{r.reference || r.journalId.slice(0, 8)}</span>
        </>
      ),
    },
    { key: 'account', header: 'Account', sortValue: (r) => r.accountCode, render: (r) => `${r.accountCode} Â· ${r.accountName}` },
    { key: 'debit', header: 'Debit', numeric: true, align: 'right', sortValue: (r) => Number(r.debit), render: (r) => formatAmount(r.debit, r.currency) },
    { key: 'credit', header: 'Credit', numeric: true, align: 'right', sortValue: (r) => Number(r.credit), render: (r) => formatAmount(r.credit, r.currency) },
  ], []);

  return (
    <WorkspaceFrame
      eyebrow="MONEY"
      title="Accounts & Ledger"
      description="Manage chart accounts, source mappings, balanced journals and ledger activity."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={
        canWrite ? (
          <>
            <button
              type="button"
              className="secondary-button"
              disabled={applyingTemplate}
              onClick={() => void applyTemplate()}
            >
              <Sparkles size={14} /> {applyingTemplate ? 'Applyingâ€¦' : 'Use standard church template'}
            </button>
            <button type="button" className="secondary-button" onClick={() => { setDrawerError(''); setDrawerMode('account'); }}>
              <Plus size={14} /> Add account
            </button>
            {canRead && (
              <>
                <button type="button" className="secondary-button" onClick={() => { setDrawerError(''); setDrawerMode('mapping'); }}>
                  <Plus size={14} /> Map source
                </button>
                <button type="button" className="secondary-button" onClick={() => { setDrawerError(''); setDrawerMode('budget'); }}>
                  <Plus size={14} /> Set budget
                </button>
                {canPost && (
                  <button type="button" className="secondary-button" onClick={() => { setDrawerError(''); setDrawerMode('period'); }}>
                    <Lock size={14} /> Close period
                  </button>
                )}
                <button type="button" className="primary-button" disabled={accounts.length < 2} onClick={() => { setDrawerError(''); setDrawerMode('journal'); }}>
                  <Plus size={14} /> New journal
                </button>
              </>
            )}
          </>
        ) : undefined
      }
    >
      {!canRead && <AccessHint permission="finance.read" />}

      <FormDrawer
        open={drawerMode === 'account'}
        eyebrow="CHART OF ACCOUNTS"
        title="Add account"
        description="Create a church-approved account code and category."
        error={drawerError}
        onClose={() => setDrawerMode(null)}
      >
        <form className="member-form" onSubmit={submitAccount}>
          <div className="member-form-grid ops-form-grid">
            <label>Account code *<input name="code" required maxLength={30} pattern="[A-Za-z0-9._-]+" placeholder="e.g. 1010" /></label>
            <label>Account name *<input name="name" required maxLength={200} placeholder="e.g. Cash at Bank" /></label>
            <label>Category *<select name="category" required defaultValue="ASSET">
              <option value="ASSET">Asset</option>
              <option value="LIABILITY">Liability</option>
              <option value="EQUITY">Equity</option>
              <option value="INCOME">Income</option>
              <option value="EXPENSE">Expense</option>
            </select></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setDrawerMode(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Save account'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={drawerMode === 'mapping'}
        eyebrow="SOURCE MAPPINGS"
        title="Map giving or expense source"
        description="Link funds, payment methods and expense categories to active ledger accounts."
        error={drawerError}
        onClose={() => setDrawerMode(null)}
      >
        <form className="member-form" onSubmit={submitMapping}>
          <div className="member-form-grid ops-form-grid">
            <label>Source type
              <select name="mappingType" value={mappingType} onChange={(event) => setMappingType(event.target.value as FinanceMappingType)}>
                <option value="FUND_CREDIT">Giving fund â†’ Income / Liability / Equity</option>
                <option value="PAYMENT_METHOD_ASSET">Payment method â†’ Asset</option>
                <option value="EXPENSE_CATEGORY_DEBIT">Expense category â†’ Expense</option>
              </select>
            </label>
            <label>
              {mappingType === 'FUND_CREDIT' ? 'Fund' : mappingType === 'EXPENSE_CATEGORY_DEBIT' ? 'Expense category' : 'Payment method'}
              {mappingType === 'PAYMENT_METHOD_ASSET' ? (
                <select name="sourceKey" required defaultValue="CASH">
                  <option value="CASH">Cash</option>
                  <option value="MOBILE_MONEY">M-Pesa / Mobile</option>
                  <option value="BANK_TRANSFER">Bank transfer</option>
                  <option value="CHEQUE">Cheque</option>
                  <option value="OTHER">Other</option>
                </select>
              ) : mappingType === 'FUND_CREDIT' ? (
                <select name="sourceKey" required defaultValue={FUND_OPTIONS[0]}>
                  {FUND_OPTIONS.map((fund) => <option key={fund} value={fund}>{fund}</option>)}
                </select>
              ) : (
                <select name="sourceKey" required defaultValue={EXPENSE_CATEGORIES[0]}>
                  {EXPENSE_CATEGORIES.map((category) => <option key={category} value={category}>{category}</option>)}
                </select>
              )}
            </label>
            <label className="ops-wide-field">Ledger account
              <select name="mappingAccount" required>
                {accounts
                  .filter((account) => account.active && (mappingType === 'FUND_CREDIT'
                    ? ['INCOME', 'LIABILITY', 'EQUITY'].includes(account.category)
                    : account.category === (mappingType === 'PAYMENT_METHOD_ASSET' ? 'ASSET' : 'EXPENSE')))
                  .map((account) => <option key={account.id} value={account.id}>{account.code} Â· {account.name}</option>)}
              </select>
            </label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setDrawerMode(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Save mapping'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={drawerMode === 'journal'}
        eyebrow="JOURNAL ENTRY"
        title="New journal draft"
        description="Debits and credits must match before posting."
        error={drawerError}
        onClose={() => setDrawerMode(null)}
      >
        <form className="member-form" onSubmit={submitJournal}>
          <div className="member-form-grid ops-form-grid">
            <label>Date *<input name="entryDate" type="date" required defaultValue={todayLocal()} max={todayLocal()} /></label>
            <label>Currency *<input name="currency" required pattern="[A-Za-z]{3}" maxLength={3} defaultValue={CHURCH_CURRENCY} /></label>
            <label>Reference<input name="reference" maxLength={80} /></label>
            <label className="ops-wide-field">Description *<input name="description" required maxLength={1000} /></label>
            <label>Debit account *<select name="debitAccount" required>{accounts.map((a) => <option key={a.id} value={a.id}>{a.code} Â· {a.name}</option>)}</select></label>
            <label>Credit account *<select name="creditAccount" required>{accounts.map((a) => <option key={a.id} value={a.id}>{a.code} Â· {a.name}</option>)}</select></label>
            <label>Amount *<input name="amount" type="number" min="0.01" max="9999999999999.99" step="0.01" required /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setDrawerMode(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Save draft'}</button>
          </div>
        </form>
      </FormDrawer>

      {canRead && (
        <>
          <div className="ops-subheading"><div><strong>Chart of accounts</strong><span>Active ledger accounts for your church.</span></div></div>
          <DataTable rows={accounts} columns={accountColumns} rowKey={(r) => r.id} loading={loading} emptyIcon={<Building2 size={20} />} emptyTitle="No chart accounts yet" emptyMessage="Add your first asset, income or expense account to start." minWidth={560} />

          <div className="ops-subheading"><div><strong>Source mappings</strong><span>Used when recording giving receipts and paying expenses.</span></div></div>
          <DataTable rows={mappings} columns={mappingColumns} rowKey={(r) => r.id} loading={loading} emptyIcon={<FolderTree size={20} />} emptyTitle="No source mappings yet" emptyMessage="Map payment methods, funds and expense categories before posting." minWidth={560} />

          <div className="ops-subheading"><div><strong>Journal entries</strong><span>Newest 200 entries Â· posted entries are locked.</span></div></div>
          <DataTable rows={journals} columns={journalColumns} rowKey={(r) => r.id} loading={loading} emptyIcon={<FileSpreadsheet size={20} />} emptyTitle="No journals yet" emptyMessage="Create a manual draft or record giving/expenses." rowActions={journalActions} minWidth={680} />

          <div className="ops-subheading">
            <div><strong>Posted ledger</strong><span>Select an account to inspect posted lines.</span></div>
            <select aria-label="Ledger account" value={accountId} onChange={(event) => setAccountId(event.target.value)}>
              <option value="">Select account</option>
              {accounts.map((account) => <option key={account.id} value={account.id}>{account.code} Â· {account.name}</option>)}
            </select>
          </div>
          <DataTable rows={ledger} columns={ledgerColumns} rowKey={(r) => `${r.journalId}-${r.accountCode}-${r.debit}-${r.credit}`} loading={loading} emptyIcon={<FileSpreadsheet size={20} />} emptyTitle="No posted activity" emptyMessage="Posted journal lines for the selected account appear here." minWidth={680} />

          <div className="ops-subheading">
            <div><strong>Accounting period closes</strong><span>Closed date ranges prevent new receipts, expenses, or journal postings.</span></div>
          </div>
          <DataTable
            rows={periodCloses}
            columns={[
              { key: 'label', header: 'Period', render: (r) => <><strong>{r.label}</strong><span>{formatDate(r.periodStart)} â€“ {formatDate(r.periodEnd)}</span></> },
              { key: 'closedBy', header: 'Closed by', render: (r) => r.closedByName || 'â€”' },
              { key: 'status', header: 'Status', render: (r) => <StatusChip label={r.reopenedAt ? 'Reopened' : 'Closed'} tone={r.reopenedAt ? 'neutral' : 'warning'} /> },
            ]}
            rowKey={(r) => r.id}
            loading={loading}
            emptyIcon={<Lock size={20} />}
            emptyTitle="No closed periods"
            emptyMessage="Close a completed month or year once reconciled."
            rowActions={canPost ? [{
              label: 'Reopen period',
              icon: <Unlock size={14} />,
              hidden: (r) => Boolean(r.reopenedAt),
              onClick: (r) => { setDrawerError(''); setReopenTarget(r); },
            }] : []}
            minWidth={560}
          />

          <div className="ops-subheading">
            <div><strong>Annual budgets ({budgetYear})</strong><span>Used for Budget vs Actual board reports.</span></div>
            <input type="number" min={2000} max={2100} value={budgetYear} onChange={(e) => setBudgetYear(Number(e.target.value))} aria-label="Budget year" style={{ width: '96px' }} />
          </div>
          <DataTable
            rows={budgets}
            columns={[
              { key: 'type', header: 'Type', render: (r) => <StatusChip label={humanizeLabel(r.itemType)} tone={r.itemType === 'INCOME' ? 'success' : 'info'} /> },
              { key: 'category', header: 'Fund / Category', render: (r) => r.categoryOrFund },
              { key: 'amount', header: 'Annual target', numeric: true, align: 'right', render: (r) => formatAmount(r.annualAmount, r.currency) },
            ]}
            rowKey={(r) => r.id}
            loading={loading}
            emptyIcon={<FileSpreadsheet size={20} />}
            emptyTitle={`No budgets set for ${budgetYear}`}
            emptyMessage="Add annual income or expense targets to enable Budget vs Actual comparison."
            rowActions={canWrite ? [{
              label: 'Remove budget',
              icon: <Trash2 size={14} />,
              danger: true,
              onClick: (r) => {
                void deleteBudget(token, r.id)
                  .then(() => { pushToast({ message: 'Budget removed.', tone: 'info' }); setRefreshKey((k) => k + 1); })
                  .catch((failure: unknown) => setError(messageOf(failure, 'Could not remove budget.')));
              },
            }] : []}
            minWidth={520}
          />
        </>
      )}

      <FormDrawer
        open={drawerMode === 'period'}
        eyebrow="PERIOD CONTROL"
        title="Close accounting period"
        description="Prevents back-dated entries inside this closed date range."
        error={drawerError}
        onClose={() => setDrawerMode(null)}
      >
        <form className="member-form" onSubmit={submitPeriodClose}>
          <div className="member-form-grid ops-form-grid">
            <label className="ops-wide-field">Period label<input name="label" maxLength={120} placeholder="e.g. November 2026" /></label>
            <label>Start date *<input name="periodStart" type="date" required /></label>
            <label>End date *<input name="periodEnd" type="date" required /></label>
            <label className="ops-wide-field">Notes<input name="notes" maxLength={500} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setDrawerMode(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Closingâ€¦' : 'Close period'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={drawerMode === 'budget'}
        eyebrow="BUDGETING"
        title={`Set ${budgetYear} budget target`}
        description="Configure an annual target for a giving fund or expense category."
        error={drawerError}
        onClose={() => setDrawerMode(null)}
      >
        <form className="member-form" onSubmit={submitBudget}>
          <div className="member-form-grid ops-form-grid">
            <label>Type *
              <select value={budgetType} onChange={(e) => setBudgetType(e.target.value as 'INCOME' | 'EXPENSE')}>
                <option value="EXPENSE">Expense category</option>
                <option value="INCOME">Giving fund</option>
              </select>
            </label>
            <label>{budgetType === 'INCOME' ? 'Fund *' : 'Expense category *'}
              <select name="categoryOrFund" required>
                {(budgetType === 'INCOME' ? FUND_OPTIONS : EXPENSE_CATEGORIES).map((item) => (
                  <option key={item} value={item}>{item}</option>
                ))}
              </select>
            </label>
            <label>Annual amount *<input name="annualAmount" type="number" min="0" step="0.01" required /></label>
            <label>Currency *<input name="currency" required pattern="[A-Za-z]{3}" maxLength={3} defaultValue={CHURCH_CURRENCY} /></label>
            <label className="ops-wide-field">Notes<input name="notes" maxLength={500} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setDrawerMode(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Save budget'}</button>
          </div>
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(reopenTarget)}
        eyebrow="PERIOD CONTROL"
        title={`Reopen ${reopenTarget?.label ?? 'period'}?`}
        message="Reopening allows postings and reversals into this date range again."
        confirmLabel="Reopen period"
        busy={saving}
        error={drawerError}
        onCancel={() => setReopenTarget(null)}
        onConfirm={confirmReopenPeriod}
      />
    </WorkspaceFrame>
  );
}

function ExpensesWorkspace({ token, permissions, onNavigate }: { token: string; permissions: string[]; onNavigate?: (id: string) => void }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('expenses.read');
  const canWrite = permissions.includes('expenses.write');
  const canApprove = permissions.includes('expenses.approve');
  const canPay = permissions.includes('expenses.pay');
  const canConfigureFinance = permissions.includes('finance.write');
  const canReadMinistries = permissions.includes('ministries.read');
  const [items, setItems] = useState<ExpenseRecord[]>([]);
  const [ministries, setMinistries] = useState<MinistryRecord[]>([]);
  const [setupStatus, setSetupStatus] = useState<SetupStatus | null>(null);
  const [applyingTemplate, setApplyingTemplate] = useState(false);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [queueFilter, setQueueFilter] = useState<'all' | 'pending'>('all');
  const [paymentTarget, setPaymentTarget] = useState<ExpenseRecord | null>(null);
  const [paymentMethod, setPaymentMethod] = useState<ContributionRecord['method']>('CASH');
  const [paymentDate, setPaymentDate] = useState(todayLocal());

  useEffect(() => {
    const controller = new AbortController();
    getSetupStatus(token, controller.signal)
      .then(setSetupStatus)
      .catch(() => { /* optional setup banner */ });
    if (canReadMinistries) {
      getMinistries(token, controller.signal).then(setMinistries).catch(() => {});
    }
    return () => controller.abort();
  }, [token, refreshKey, canReadMinistries]);

  const applyTemplate = async () => {
    setApplyingTemplate(true);
    setError('');
    try {
      const result = await applyStandardChurchTemplate(token);
      pushToast({
        message: `Standard church template applied (${result.accountsCreated} accounts, ${result.mappingsCreated} mappings added).`,
        tone: 'success',
      });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not apply standard church template.'));
    } finally {
      setApplyingTemplate(false);
    }
  };

  useEffect(() => {
    const onNew = () => {
      if (canWrite) { setDrawerError(''); setCreateOpen(true); }
    };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    getExpenses(token, controller.signal)
      .then(setItems)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load expense records.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await createExpense(token, {
        category: text(form, 'category'),
        vendor: text(form, 'vendor') || undefined,
        description: text(form, 'description'),
        incurredOn: text(form, 'incurredOn'),
        amount: text(form, 'amount'),
        currency: text(form, 'currency').toUpperCase() || CHURCH_CURRENCY,
        ministryId: text(form, 'ministryId') || undefined,
      });
      setCreateOpen(false);
      pushToast({ message: 'Expense claim submitted for review.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not submit the expense.'));
    } finally {
      setSaving(false);
    }
  };

  const action = async (expense: ExpenseRecord, kind: 'APPROVED' | 'REJECTED') => {
    setError('');
    try {
      await decideExpense(token, expense.id, kind, undefined, expense.version);
      pushToast({ message: `Expense ${kind === 'APPROVED' ? 'approved' : 'rejected'}.`, tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not update the expense.'));
    }
  };

  const submitPayment = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!paymentTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await payExpense(token, paymentTarget.id, {
        paidOn: paymentDate,
        method: paymentMethod,
        expectedVersion: paymentTarget.version,
      });
      setPaymentTarget(null);
      pushToast({ message: 'Payment recorded and posted to ledger.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not record this payment.'));
    } finally {
      setSaving(false);
    }
  };

  const columns: DataColumn<ExpenseRecord>[] = useMemo(() => [
    { key: 'incurredOn', header: 'Date', sortValue: (r) => r.incurredOn, render: (r) => formatDate(r.incurredOn) },
    {
      key: 'description',
      header: 'Expense',
      sortValue: (r) => r.description,
      render: (r) => (
        <>
          <strong>{r.description}</strong>
          <span>
            {r.category}
            {r.vendor ? ` Â· ${r.vendor}` : ''}
            {r.decisionNote ? ` Â· ${r.decisionNote}` : ''}
            {r.paymentMethod ? ` Â· Paid via ${humanizeLabel(r.paymentMethod)} on ${formatDate(r.paidOn)}` : ''}
          </span>
        </>
      ),
    },
    { key: 'amount', header: 'Amount', numeric: true, align: 'right', sortValue: (r) => Number(r.amount), render: (r) => formatAmount(r.amount, r.currency) },
    {
      key: 'status',
      header: 'Status',
      sortValue: (r) => r.status,
      render: (r) => (
        <StatusChip
          label={humanizeLabel(r.status)}
          tone={r.status === 'PAID' ? 'success' : r.status === 'APPROVED' ? 'info' : r.status === 'REJECTED' ? 'danger' : 'warning'}
        />
      ),
    },
  ], []);

  const rowActions: RowAction<ExpenseRecord>[] = useMemo(() => [
    ...(canApprove
      ? [
          {
            label: 'Approve claim',
            hidden: (r: ExpenseRecord) => r.status !== 'PENDING',
            onClick: (r: ExpenseRecord) => void action(r, 'APPROVED'),
          },
          {
            label: 'Reject claim',
            danger: true,
            hidden: (r: ExpenseRecord) => r.status !== 'PENDING',
            onClick: (r: ExpenseRecord) => void action(r, 'REJECTED'),
          },
        ]
      : []),
    ...(canPay
      ? [{
          label: 'Record payment',
          hidden: (r: ExpenseRecord) => r.status !== 'APPROVED',
          onClick: (r: ExpenseRecord) => {
            setDrawerError('');
            setPaymentTarget(r);
            setPaymentDate(todayLocal());
          },
        }]
      : []),
  ], [canApprove, canPay]);

  return (
    <WorkspaceFrame
      eyebrow="MONEY"
      title="Expenses"
      description="Submit expense claims, approve requests and record payments."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canWrite ? <button type="button" className="primary-button" onClick={() => { setDrawerError(''); setCreateOpen(true); }}><Plus size={15} /> Submit expense</button> : undefined}
    >
      {!canRead && <AccessHint permission="expenses.read" />}

      {setupStatus && !setupStatus.expenseMappingsReady && (
        <div className="setup-callout" role="status">
          <div className="setup-callout-copy">
            <strong>Finish setup before paying expenses</strong>
            <span>Expense categories and payment methods must be mapped to ledger accounts before expense payments can post.</span>
          </div>
          <div className="setup-callout-actions">
            {canConfigureFinance && (
              <button type="button" className="primary-button" disabled={applyingTemplate} onClick={() => void applyTemplate()}>
                <Sparkles size={14} /> {applyingTemplate ? 'Applyingâ€¦' : 'Use standard church template'}
              </button>
            )}
            {onNavigate && (
              <button type="button" className="secondary-button" onClick={() => onNavigate('finance')}>
                Open Accounts &amp; Ledger
              </button>
            )}
          </div>
        </div>
      )}

      <FormDrawer
        open={createOpen}
        eyebrow="EXPENSE CLAIM"
        title="Submit expense"
        description="Submission awaits approval before payment can be recorded."
        error={drawerError}
        onClose={() => setCreateOpen(false)}
      >
        <form className="member-form" onSubmit={submit}>
          <div className="member-form-grid ops-form-grid">
            <label>Category *
              <select name="category" required defaultValue={EXPENSE_CATEGORIES[0]}>
                {EXPENSE_CATEGORIES.map((category) => <option key={category} value={category}>{category}</option>)}
              </select>
            </label>
            <label>Vendor<input name="vendor" maxLength={200} /></label>
            <label>Expense date *<input name="incurredOn" type="date" required max={todayLocal()} defaultValue={todayLocal()} /></label>
            <label>Amount *<input name="amount" type="number" min="0.01" step="0.01" required /></label>
            <label>Currency *<input name="currency" required pattern="[A-Za-z]{3}" maxLength={3} defaultValue={setupStatus?.defaultCurrency || CHURCH_CURRENCY} /></label>
            {ministries.length > 0 && (
              <label>Ministry (optional)
                <select name="ministryId" defaultValue="">
                  <option value="">General church</option>
                  {ministries.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                </select>
              </label>
            )}
            <label className="ops-wide-field">Description *<input name="description" required maxLength={1000} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setCreateOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Submit expense'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={Boolean(paymentTarget)}
        eyebrow="EXPENSE PAYMENT"
        title="Record payment"
        description={paymentTarget ? `${paymentTarget.description} Â· ${formatAmount(paymentTarget.amount, paymentTarget.currency)}` : ''}
        error={drawerError}
        onClose={() => setPaymentTarget(null)}
      >
        {paymentTarget && (
          <form className="member-form" onSubmit={submitPayment}>
            <div className="member-form-grid ops-form-grid">
              <label>Payment date *<input type="date" required min={paymentTarget.incurredOn} max={todayLocal()} value={paymentDate} onChange={(event) => setPaymentDate(event.target.value)} /></label>
              <label>Paid from *<select required value={paymentMethod} onChange={(event) => setPaymentMethod(event.target.value as ContributionRecord['method'])}>
                <option value="CASH">Cash</option>
                <option value="MOBILE_MONEY">M-Pesa / Mobile</option>
                <option value="BANK_TRANSFER">Bank transfer</option>
                <option value="CHEQUE">Cheque</option>
                <option value="OTHER">Other</option>
              </select></label>
            </div>
            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={() => setPaymentTarget(null)}>Cancel</button>
              <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Confirm payment'}</button>
            </div>
          </form>
        )}
      </FormDrawer>

      {canRead && (
        <div className="import-summary-strip" style={{ marginBottom: '12px' }}>
          <button type="button" className={`import-filter-pill${queueFilter === 'all' ? ' active' : ''}`} onClick={() => setQueueFilter('all')}>
            All expenses ({items.length})
          </button>
          <button type="button" className={`import-filter-pill import-pill-warn${queueFilter === 'pending' ? ' active' : ''}`} onClick={() => setQueueFilter('pending')}>
            Pending my approval ({items.filter((e) => (canApprove && e.status === 'PENDING') || (canPay && e.status === 'APPROVED')).length})
          </button>
        </div>
      )}

      {canRead && (
        <DataTable
          rows={queueFilter === 'pending'
            ? items.filter((e) => (canApprove && e.status === 'PENDING') || (canPay && e.status === 'APPROVED'))
            : items}
          columns={columns}
          rowKey={(r) => r.id}
          loading={loading}
          emptyIcon={<FileSpreadsheet size={22} />}
          emptyTitle="No expense claims yet"
          emptyMessage="Submit an expense claim to start the approval workflow."
          emptyAction={canWrite ? <button type="button" className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={15} /> Submit expense</button> : undefined}
          rowActions={rowActions}
          minWidth={680}
        />
      )}
    </WorkspaceFrame>
  );
}

function AttendanceWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('attendance.read');
  const canWrite = permissions.includes('attendance.write');
  const canReadMinistries = permissions.includes('ministries.read');
  const [sessions, setSessions] = useState<AttendanceSession[]>([]);
  const [ministries, setMinistries] = useState<MinistryRecord[]>([]);
  const [directory, setDirectory] = useState<OperationsPerson[]>([]);
  const [attendees, setAttendees] = useState<AttendancePerson[]>([]);
  const [sessionId, setSessionId] = useState('');
  const [selectedPersonId, setSelectedPersonId] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [deleteSessionTarget, setDeleteSessionTarget] = useState<AttendanceSession | null>(null);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    const onNew = () => {
      if (canWrite) { setDrawerError(''); setCreateOpen(true); }
    };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      getAttendanceSessions(token, controller.signal),
      getAttendanceDirectory(token, controller.signal),
      canReadMinistries ? getMinistries(token, controller.signal).catch(() => []) : Promise.resolve([]),
    ])
      .then(([nextSessions, people, nextMinistries]) => {
        setSessions(nextSessions);
        setDirectory(people);
        setMinistries(nextMinistries);
        setSessionId((current) => current || nextSessions[0]?.id || '');
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load attendance data.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  useEffect(() => {
    if (!canRead || !sessionId) { setAttendees([]); return; }
    const controller = new AbortController();
    getAttendancePeople(token, sessionId, controller.signal)
      .then(setAttendees)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load session attendance.'));
      });
    return () => controller.abort();
  }, [token, canRead, sessionId, refreshKey]);

  const createSession = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      const created = await createAttendanceSession(token, {
        title: text(form, 'title'),
        heldOn: text(form, 'heldOn'),
        notes: text(form, 'notes') || undefined,
        ministryId: text(form, 'ministryId') || undefined,
      });
      setSessionId(created.id);
      setCreateOpen(false);
      pushToast({ message: 'Attendance register created.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not create the register.'));
    } finally {
      setSaving(false);
    }
  };

  const addEntry = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    if (!sessionId || !selectedPersonId) return;
    setSaving(true);
    setError('');
    try {
      await recordAttendance(token, sessionId, {
        personId: selectedPersonId,
        status: text(form, 'status') as AttendancePerson['status'],
      });
      pushToast({ message: 'Attendance mark saved.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not save attendance.'));
    } finally {
      setSaving(false);
    }
  };

  const sessionColumns: DataColumn<AttendanceSession>[] = useMemo(() => [
    {
      key: 'title',
      header: 'Register',
      sortValue: (r) => r.title,
      render: (r) => (
        <>
          <strong>{r.title}</strong>
          <span>{r.notes || r.id.slice(0, 8)}</span>
        </>
      ),
    },
    { key: 'heldOn', header: 'Date', sortValue: (r) => r.heldOn, render: (r) => formatDate(r.heldOn) },
    { key: 'attendeeCount', header: 'Marked', numeric: true, align: 'right', sortValue: (r) => r.attendeeCount, render: (r) => r.attendeeCount },
    { key: 'presentCount', header: 'Present', numeric: true, align: 'right', sortValue: (r) => r.presentCount, render: (r) => r.presentCount },
  ], []);

  const quickMark = async (personId: string, status: 'PRESENT' | 'ABSENT' | 'EXCUSED') => {
    if (!sessionId || saving) return;
    setSaving(true);
    setError('');
    try {
      await recordAttendance(token, sessionId, { personId, status });
      const updated = await getAttendancePeople(token, sessionId);
      setAttendees(updated);
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Failed to mark attendance.'));
    } finally {
      setSaving(false);
    }
  };

  const handleMarkAllPresent = async () => {
    if (!sessionId || saving) return;
    setSaving(true);
    setError('');
    try {
      const result = await markAllAttendancePresent(token, sessionId);
      const updated = await getAttendancePeople(token, sessionId);
      setAttendees(updated);
      pushToast({ message: `Marked ${result.presentCount} active member${result.presentCount === 1 ? '' : 's'} present.`, tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not mark all members present.'));
    } finally {
      setSaving(false);
    }
  };

  const confirmDeleteSession = async () => {
    if (!deleteSessionTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await deleteAttendanceSession(token, deleteSessionTarget.id);
      if (sessionId === deleteSessionTarget.id) {
        setSessionId('');
        setAttendees([]);
      }
      setDeleteSessionTarget(null);
      pushToast({ message: 'Attendance register deleted.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not delete this attendance register.'));
    } finally {
      setSaving(false);
    }
  };

  const sessionActions: RowAction<AttendanceSession>[] = useMemo(() => (
    canWrite
      ? [{
          label: 'Delete register',
          icon: <Trash2 size={14} />,
          danger: true,
          onClick: (row) => {
            setDrawerError('');
            setDeleteSessionTarget(row);
          },
        }]
      : []
  ), [canWrite]);

  const attendeeActions: RowAction<AttendancePerson>[] = useMemo(() => (
    canWrite && sessionId
      ? [{
          label: 'Remove mark',
          icon: <Trash2 size={14} />,
          danger: true,
          onClick: (row) => {
            void deleteAttendanceEntry(token, sessionId, row.personId)
              .then(() => {
                pushToast({ message: `Removed attendance mark for ${row.personName}.`, tone: 'info' });
                setRefreshKey((key) => key + 1);
              })
              .catch((failure: unknown) => setError(messageOf(failure, 'Could not remove attendance mark.')));
          },
        }]
      : []
  ), [canWrite, sessionId, token]);

  const statusByPerson = useMemo(() => {
    const map = new Map<string, AttendancePerson['status']>();
    for (const item of attendees) map.set(item.personId, item.status);
    return map;
  }, [attendees]);

  const [quickSearch, setQuickSearch] = useState('');

  const quickFilteredDirectory = useMemo(() => {
    const needle = quickSearch.trim().toLowerCase();
    const list = needle ? directory.filter((p) => p.name.toLowerCase().includes(needle)) : directory;
    return list.slice(0, 25);
  }, [directory, quickSearch]);

  const attendeeColumns: DataColumn<AttendancePerson>[] = useMemo(() => [
    { key: 'personName', header: 'Person', sortValue: (r) => r.personName, render: (r) => <strong>{r.personName}</strong> },
    {
      key: 'status',
      header: 'Status',
      sortValue: (r) => r.status,
      render: (r) => <StatusChip label={humanizeLabel(r.status)} tone={r.status === 'PRESENT' ? 'success' : r.status === 'EXCUSED' ? 'warning' : 'danger'} />,
    },
    { key: 'recordedAt', header: 'Recorded', sortValue: (r) => r.recordedAt, render: (r) => formatDateTime(r.recordedAt) },
  ], []);

  const pickerOptions = useMemo(() => directory.map((p) => ({ id: p.id, label: p.name })), [directory]);

  return (
    <WorkspaceFrame
      eyebrow="ACTIVITIES"
      title="Attendance"
      description="Create service registers and mark member participation."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canWrite ? <button type="button" className="primary-button" onClick={() => { setDrawerError(''); setCreateOpen(true); }}><Plus size={15} /> New register</button> : undefined}
    >
      {!canRead && <AccessHint permission="attendance.read" />}

      <FormDrawer
        open={createOpen}
        eyebrow="ATTENDANCE"
        title="New attendance register"
        description="Create a register for a service, meeting or ministry gathering."
        error={drawerError}
        onClose={() => setCreateOpen(false)}
      >
        <form className="member-form" onSubmit={createSession}>
          <div className="member-form-grid ops-form-grid">
            <label>Session name *<input name="title" required maxLength={200} placeholder="e.g. Sabbath Divine Service" /></label>
            <label>Date *<input name="heldOn" type="date" required defaultValue={todayLocal()} max={todayLocal()} /></label>
            {ministries.length > 0 && (
              <label>Ministry (optional)
                <select name="ministryId" defaultValue="">
                  <option value="">Church-wide</option>
                  {ministries.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                </select>
              </label>
            )}
            <label className="ops-wide-field">Notes<input name="notes" maxLength={1000} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setCreateOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Create register'}</button>
          </div>
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(deleteSessionTarget)}
        eyebrow="DELETE REGISTER"
        title={`Delete ${deleteSessionTarget?.title ?? 'register'}?`}
        message="This removes this attendance register and all its recorded marks."
        confirmLabel="Delete register"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setDeleteSessionTarget(null)}
        onConfirm={confirmDeleteSession}
      />

      {canRead && (
        <DataTable
          rows={sessions}
          columns={sessionColumns}
          rowKey={(r) => r.id}
          loading={loading}
          emptyIcon={<UsersRound size={22} />}
          emptyTitle="No attendance registers yet"
          emptyMessage="Create a register to begin marking attendance."
          emptyAction={canWrite ? <button type="button" className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={15} /> New register</button> : undefined}
          onRowClick={(row) => setSessionId(row.id)}
          rowActions={sessionActions}
          rowClassName={(row) => (row.id === sessionId ? 'ops-row-selected' : '')}
          minWidth={560}
        />
      )}

      {canWrite && canRead && sessionId && (
        <section className="attendance-fast-panel">
          <div className="member-form-heading">
            <div>
              <strong>Fast check-in</strong>
              <span>Tap Present, Absent, or Excused, or mark everyone present in one click.</span>
            </div>
            <button type="button" className="secondary-button" onClick={() => void handleMarkAllPresent()} disabled={saving || directory.length === 0}>
              <UsersRound size={14} /> Mark all present
            </button>
          </div>
          <div className="attendance-fast-search">
            <input
              type="search"
              value={quickSearch}
              onChange={(event) => setQuickSearch(event.target.value)}
              placeholder="Filter members for fast check-in…"
            />
          </div>
          {quickFilteredDirectory.length > 0 && (
            <div className="attendance-fast-list">
              {quickFilteredDirectory.map((person) => {
                const current = statusByPerson.get(person.id);
                return (
                  <div className="attendance-fast-row" key={person.id}>
                    <strong>{person.name}</strong>
                    <div className="attendance-fast-buttons">
                      {(['PRESENT', 'ABSENT', 'EXCUSED'] as const).map((nextStatus) => (
                        <button
                          key={nextStatus}
                          type="button"
                          disabled={saving}
                          className={`attendance-status-btn${current === nextStatus ? ` attendance-status-btn-${nextStatus.toLowerCase()}` : ''}`}
                          onClick={() => void quickMark(person.id, nextStatus)}
                        >
                          {humanizeLabel(nextStatus)}
                        </button>
                      ))}
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      )}

      {canWrite && canRead && sessionId && (
        <form className="member-form" onSubmit={addEntry}>
          <div className="member-form-heading">
            <div><strong>Mark attendance</strong><span>Select a person and participation status.</span></div>
          </div>
          <div className="member-form-grid ops-form-grid">
            <label>Person
              <MemberPicker
                options={pickerOptions}
                value={selectedPersonId}
                onChange={setSelectedPersonId}
                placeholder="Search church memberâ€¦"
                emptyLabel="No active members found"
              />
            </label>
            <label>Status
              <select name="status" defaultValue="PRESENT">
                <option value="PRESENT">Present</option>
                <option value="ABSENT">Absent</option>
                <option value="EXCUSED">Excused</option>
              </select>
            </label>
            <button type="submit" className="primary-button" disabled={saving || !selectedPersonId}>
              <Plus size={14} /> Save mark
            </button>
          </div>
        </form>
      )}

      {canRead && sessionId && (
        <DataTable
          rows={attendees}
          columns={attendeeColumns}
          rowKey={(r) => r.personId}
          loading={false}
          emptyIcon={<UsersRound size={20} />}
          emptyTitle="No marks entered"
          emptyMessage="Select a member above to record attendance for this register."
          rowActions={attendeeActions}
          minWidth={520}
        />
      )}
    </WorkspaceFrame>
  );
}

function AssetsWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('assets.read');
  const canWrite = permissions.includes('assets.write');
  const [items, setItems] = useState<AssetRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    const onNew = () => {
      if (canWrite) { setDrawerError(''); setCreateOpen(true); }
    };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    getAssets(token, controller.signal)
      .then(setItems)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load the asset register.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await createAsset(token, {
        assetTag: text(form, 'assetTag'),
        name: text(form, 'name'),
        category: text(form, 'category'),
        acquiredOn: text(form, 'acquiredOn') || null,
        purchaseCost: text(form, 'purchaseCost') || null,
        currency: text(form, 'currency').toUpperCase() || CHURCH_CURRENCY,
        location: text(form, 'location') || null,
        condition: text(form, 'condition') as AssetRecord['condition'],
        notes: text(form, 'notes') || null,
      });
      setCreateOpen(false);
      pushToast({ message: 'Asset registered.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not register the asset.'));
    } finally {
      setSaving(false);
    }
  };

  const setAssetCondition = async (asset: AssetRecord, condition: AssetRecord['condition']) => {
    setError('');
    try {
      await updateAsset(token, asset.id, {
        condition,
        location: asset.location || '',
        active: condition !== 'RETIRED',
      });
      pushToast({ message: `${asset.assetTag} updated.`, tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not update asset condition.'));
    }
  };

  const columns: DataColumn<AssetRecord>[] = useMemo(() => [
    {
      key: 'name',
      header: 'Asset',
      sortValue: (r) => r.name,
      render: (r) => (
        <>
          <strong>{r.name}</strong>
          <span>{r.assetTag}{r.acquiredOn ? ` Â· acquired ${formatDate(r.acquiredOn)}` : ''}</span>
        </>
      ),
    },
    { key: 'category', header: 'Category', sortValue: (r) => r.category, render: (r) => r.category },
    {
      key: 'purchaseCost',
      header: 'Value',
      numeric: true,
      align: 'right',
      sortValue: (r) => Number(r.purchaseCost ?? 0),
      render: (r) => (r.purchaseCost ? formatAmount(r.purchaseCost, r.currency) : 'â€”'),
    },
    { key: 'location', header: 'Location', sortValue: (r) => r.location ?? '', render: (r) => r.location || 'â€”' },
    {
      key: 'condition',
      header: 'Condition',
      sortValue: (r) => r.condition,
      render: (r) => canWrite ? (
        <select
          className="ops-inline-select"
          aria-label={`Update ${r.assetTag} condition`}
          value={r.condition}
          onChange={(event) => void setAssetCondition(r, event.target.value as AssetRecord['condition'])}
        >
          <option value="NEW">New</option>
          <option value="GOOD">Good</option>
          <option value="NEEDS_REPAIR">Needs repair</option>
          <option value="RETIRED">Retired</option>
        </select>
      ) : (
        <StatusChip label={humanizeLabel(r.condition)} tone={r.condition === 'RETIRED' ? 'neutral' : r.condition === 'NEEDS_REPAIR' ? 'warning' : 'success'} />
      ),
    },
  ], [canWrite]);

  return (
    <WorkspaceFrame
      eyebrow="RESOURCES"
      title="Assets"
      description="Track church property, equipment tags, custody and condition."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canWrite ? <button type="button" className="primary-button" onClick={() => { setDrawerError(''); setCreateOpen(true); }}><Plus size={15} /> Register asset</button> : undefined}
    >
      {!canRead && <AccessHint permission="assets.read" />}

      <FormDrawer
        open={createOpen}
        eyebrow="ASSETS"
        title="Register asset"
        description="Record acquisition details and custodial location."
        error={drawerError}
        onClose={() => setCreateOpen(false)}
      >
        <form className="member-form" onSubmit={submit}>
          <div className="member-form-grid ops-form-grid">
            <label>Asset tag *<input name="assetTag" required maxLength={80} placeholder="e.g. TUMSDA-AV-01" /></label>
            <label>Name *<input name="name" required maxLength={200} /></label>
            <label>Category *
              <select name="category" required defaultValue={ASSET_CATEGORIES[0]}>
                {ASSET_CATEGORIES.map((category) => <option key={category} value={category}>{category}</option>)}
              </select>
            </label>
            <label>Acquired date<input name="acquiredOn" type="date" max={todayLocal()} /></label>
            <label>Purchase cost<input name="purchaseCost" type="number" min="0" step="0.01" /></label>
            <label>Currency *<input name="currency" required pattern="[A-Za-z]{3}" maxLength={3} defaultValue={CHURCH_CURRENCY} /></label>
            <label>Location<input name="location" maxLength={200} /></label>
            <label>Condition<select name="condition" defaultValue="GOOD">
              <option value="NEW">New</option>
              <option value="GOOD">Good</option>
              <option value="NEEDS_REPAIR">Needs repair</option>
              <option value="RETIRED">Retired</option>
            </select></label>
            <label className="ops-wide-field">Notes<input name="notes" maxLength={1000} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setCreateOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Register asset'}</button>
          </div>
        </form>
      </FormDrawer>

      {canRead && (
        <DataTable
          rows={items}
          columns={columns}
          rowKey={(r) => r.id}
          loading={loading}
          emptyIcon={<Building2 size={22} />}
          emptyTitle="No assets registered"
          emptyMessage="Register church property and equipment to track custody and condition."
          emptyAction={canWrite ? <button type="button" className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={15} /> Register asset</button> : undefined}
          minWidth={680}
        />
      )}
    </WorkspaceFrame>
  );
}

const REPORT_TEMPLATES: Array<{ id: ReportTemplateId; label: string }> = [
  { id: 'MONTHLY_BOARD_PACK', label: 'Monthly board pack' },
  { id: 'GIVING_SUMMARY', label: 'Giving summary' },
  { id: 'EXPENSES_BY_CATEGORY', label: 'Expenses by category' },
  { id: 'INCOME_AND_EXPENDITURE', label: 'Income and expenditure' },
  { id: 'FUND_BALANCES', label: 'Fund balances' },
  { id: 'BUDGET_VS_ACTUAL', label: 'Budget vs actual' },
  { id: 'ATTENDANCE_TREND', label: 'Attendance trend' },
  { id: 'MEMBERSHIP', label: 'Membership' },
];

function ReportsWorkspace({ token, canRead }: { token: string; canRead: boolean }) {
  const { pushToast } = useToast();
  const [template, setTemplate] = useState<ReportTemplateId>('MONTHLY_BOARD_PACK');
  const [preview, setPreview] = useState<ReportDocument | null>(null);
  const [loading, setLoading] = useState(false);
  const [exporting, setExporting] = useState<'pdf' | 'xlsx' | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [draftFrom, setDraftFrom] = useState('');
  const [draftTo, setDraftTo] = useState('');

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getReportPreview(token, template, { from: from || undefined, to: to || undefined }, controller.signal)
      .then(setPreview)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load report preview.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, template, from, to, refreshKey]);

  const applyPreset = (preset: 'thisMonth' | 'lastMonth' | 'thisQuarter' | 'ytd' | 'all') => {
    const now = new Date();
    const y = now.getFullYear();
    const m = now.getMonth();
    const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    let nextFrom = '';
    let nextTo = '';
    if (preset === 'thisMonth') {
      nextFrom = iso(new Date(y, m, 1));
      nextTo = iso(now);
    } else if (preset === 'lastMonth') {
      nextFrom = iso(new Date(y, m - 1, 1));
      nextTo = iso(new Date(y, m, 0));
    } else if (preset === 'thisQuarter') {
      const qStart = Math.floor(m / 3) * 3;
      nextFrom = iso(new Date(y, qStart, 1));
      nextTo = iso(now);
    } else if (preset === 'ytd') {
      nextFrom = iso(new Date(y, 0, 1));
      nextTo = iso(now);
    }
    setDraftFrom(nextFrom);
    setDraftTo(nextTo);
    setFrom(nextFrom);
    setTo(nextTo);
    setError('');
  };

  const applyPeriod = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (draftFrom && draftTo && draftFrom > draftTo) {
      setError('Start date cannot be after end date.');
      return;
    }
    setError('');
    setFrom(draftFrom);
    setTo(draftTo);
  };

  const handleExport = async (format: 'pdf' | 'xlsx') => {
    setExporting(format);
    setError('');
    try {
      await downloadReportFile(token, format, template, { from: from || undefined, to: to || undefined });
      pushToast({ message: `Generated ${format.toUpperCase()} report.`, tone: 'success' });
    } catch (failure) {
      setError(messageOf(failure, `Could not export ${format.toUpperCase()} report.`));
    } finally {
      setExporting(null);
    }
  };

  return (
    <WorkspaceFrame
      eyebrow="INSIGHTS"
      title="Reports"
      description="Board-ready PDF and Excel reports generated directly from your verified church ledger and records."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canRead ? (
        <>
          <button type="button" className="secondary-button" onClick={() => void handleExport('xlsx')} disabled={loading || exporting !== null}>
            <FileSpreadsheet size={14} /> {exporting === 'xlsx' ? 'Exportingâ€¦' : 'Export Excel (.xlsx)'}
          </button>
          <button type="button" className="primary-button" onClick={() => void handleExport('pdf')} disabled={loading || exporting !== null}>
            <FileText size={14} /> {exporting === 'pdf' ? 'Generatingâ€¦' : 'Export PDF'}
          </button>
        </>
      ) : undefined}
    >
      {!canRead ? <AccessHint permission="reports.read" /> : (
        <>
          <div className="report-templates-bar" role="tablist" aria-label="Report templates">
            {REPORT_TEMPLATES.map((item) => (
              <button
                key={item.id}
                type="button"
                className={`import-filter-pill${template === item.id ? ' active' : ''}`}
                onClick={() => setTemplate(item.id)}
              >
                {item.label}
              </button>
            ))}
          </div>

          <div className="report-presets-row">
            <Calendar size={14} />
            <button type="button" className="secondary-button step-action-btn" onClick={() => applyPreset('thisMonth')}>This month</button>
            <button type="button" className="secondary-button step-action-btn" onClick={() => applyPreset('lastMonth')}>Last month</button>
            <button type="button" className="secondary-button step-action-btn" onClick={() => applyPreset('thisQuarter')}>This quarter</button>
            <button type="button" className="secondary-button step-action-btn" onClick={() => applyPreset('ytd')}>Year to date</button>
            <button type="button" className="secondary-button step-action-btn" onClick={() => applyPreset('all')}>All time</button>
          </div>

          <form className="report-controls" onSubmit={applyPeriod}>
            <label>From<input type="date" value={draftFrom} onChange={(event) => setDraftFrom(event.target.value)} /></label>
            <label>To<input type="date" value={draftTo} onChange={(event) => setDraftTo(event.target.value)} /></label>
            <button className="secondary-button" type="submit">Apply dates</button>
          </form>

          {preview && preview.sections.map((section) => (
            <div key={section.heading}>
              <div className="ops-subheading">
                <div><strong>{section.heading}</strong><span>{preview.subtitle}</span></div>
              </div>
              <DataTable
                rows={section.rows.map((cells, idx) => ({ id: `${section.heading}-${idx}`, cells }))}
                columns={section.columns.map((header, colIdx) => ({
                  key: `col-${colIdx}`,
                  header,
                  numeric: Boolean(section.rightAlignColumns[colIdx]),
                  align: section.rightAlignColumns[colIdx] ? 'right' : 'left',
                  render: (row: { id: string; cells: string[] }) => row.cells[colIdx] ?? 'â€”',
                }))}
                rowKey={(row) => row.id}
                loading={loading}
                emptyIcon={<FileSpreadsheet size={20} />}
                emptyTitle={`No data for ${section.heading}`}
                emptyMessage="No matching records exist in the selected period."
                minWidth={520}
              />
            </div>
          ))}
        </>
      )}
    </WorkspaceFrame>
  );
}

function CmsWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('cms.read');
  const canWrite = permissions.includes('cms.write');
  const canPublish = permissions.includes('cms.publish');
  const [pages, setPages] = useState<CmsPage[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [editing, setEditing] = useState<CmsPage | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [editorOpen, setEditorOpen] = useState(false);
  const [previewOpen, setPreviewOpen] = useState(false);
  const [sectionDrafts, setSectionDrafts] = useState<CmsSection[]>([]);
  const [designDraft, setDesignDraft] = useState<CmsPageInput['design']>({ theme: 'FOREST', heroLayout: 'SPLIT' });
  const [previewDraft, setPreviewDraft] = useState<CmsPageInput | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<CmsPage | null>(null);
  const editorForm = useRef<HTMLFormElement>(null);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    const onNew = () => { if (canWrite) edit(); };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    getCmsPages(token, controller.signal)
      .then(setPages)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load website pages.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  const edit = (page?: CmsPage) => {
    setEditing(page ?? null);
    setPreviewOpen(false);
    setPreviewDraft(null);
    setDrawerError('');
    setSectionDrafts(page?.sections?.length ? page.sections : page?.body ? [{ type: 'TEXT', heading: 'Page content', body: page.body }] : [{ type: 'TEXT', heading: '', body: '' }]);
    setDesignDraft(page?.design ?? { theme: 'FOREST', heroLayout: 'SPLIT' });
    setEditorOpen(true);
  };

  const updateSection = (index: number, field: keyof CmsSection, value: string) => {
    setSectionDrafts((current) => current.map((section, currentIndex) => currentIndex === index ? { ...section, [field]: value } as CmsSection : section));
  };

  const buildPageInput = (form: FormData): CmsPageInput => {
    const sections = sectionDrafts.filter((section) => [section.heading, section.body, section.imageUrl, section.buttonText].some((value) => value?.trim()));
    const body = sections.map((section) => [section.heading, section.body].filter(Boolean).join('\n')).join('\n\n').trim();
    return {
      slug: text(form, 'slug'),
      title: text(form, 'title'),
      body,
      pageType: text(form, 'pageType') as CmsPageType,
      navigationLabel: text(form, 'navigationLabel'),
      excerpt: text(form, 'excerpt'),
      heroTitle: text(form, 'heroTitle'),
      heroSubtitle: text(form, 'heroSubtitle'),
      heroImageUrl: text(form, 'heroImageUrl'),
      seoTitle: text(form, 'seoTitle'),
      seoDescription: text(form, 'seoDescription'),
      featured: (form.get('featured') as string | null) === 'on',
      sortOrder: Number(text(form, 'sortOrder')) || 0,
      sections,
      design: { ...designDraft },
    };
  };

  const showPreview = () => {
    if (!editorForm.current) return;
    const pageDraft = buildPageInput(new FormData(editorForm.current));
    if (!pageDraft.title || pageDraft.sections.length === 0) {
      setDrawerError('Add a title and at least one content section before previewing.');
      return;
    }
    setPreviewDraft(pageDraft);
    setPreviewOpen(true);
    setDrawerError('');
  };

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    const payload = buildPageInput(form);
    try {
      if (editing) await updateCmsPage(token, editing.id, payload);
      else await createCmsPage(token, payload);
      setEditing(null);
      setEditorOpen(false);
      setPreviewOpen(false);
      pushToast({ message: editing ? 'Draft updated.' : 'Draft page created.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not save the page.'));
    } finally {
      setSaving(false);
    }
  };

  const publish = async (page: CmsPage) => {
    setError('');
    try {
      await publishCmsPage(token, page.id);
      pushToast({ message: 'Page marked as published.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setError(messageOf(failure, 'Could not publish page.'));
    }
  };

  const confirmArchive = async () => {
    if (!archiveTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await archiveCmsPage(token, archiveTarget.id);
      setArchiveTarget(null);
      pushToast({ message: 'Page archived.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not archive this page.'));
    } finally {
      setSaving(false);
    }
  };

  return (
    <WorkspaceFrame
      eyebrow="RESOURCES"
      title="Website Pages"
      description="Create structured church pages with reusable sections, themes and preview."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canWrite ? <button type="button" className="primary-button" onClick={() => edit()}><Plus size={14} /> Design page</button> : undefined}
    >
      {!canRead && <AccessHint permission="cms.read" />}
      <div className="cms-studio-toolbar">
        <div className="cms-library-summary">
          <span className="cms-studio-mark"><FileSpreadsheet size={18} /></span>
          <div><strong>Page library</strong><small>{pages.filter((page) => page.status === 'PUBLISHED').length} published Â· {pages.filter((page) => page.status === 'DRAFT').length} drafts</small></div>
        </div>
      </div>

      {canRead && (
        <div className="cms-page-grid">
          {pages.length === 0 ? (
            <EmptyState
              icon={<FileSpreadsheet size={22} />}
              title="No website pages yet"
              message="Create your home, about, ministries, events or contact page."
              action={canWrite ? <button type="button" className="primary-button" onClick={() => edit()}><Plus size={14} /> Design page</button> : undefined}
            />
          ) : pages.map((page) => (
            <article className={`cms-page-card cms-page-card-${page.status.toLowerCase()}`} key={page.id}>
              <div className={`cms-page-card-cover cms-theme-${page.design?.theme?.toLowerCase() ?? 'forest'}`}>
                {page.heroImageUrl ? <img src={page.heroImageUrl} alt="" /> : <div className="cms-cover-decoration"><span /><span /><span /></div>}
                <span className={`cms-status-pill cms-status-${page.status.toLowerCase()}`}>{humanizeLabel(page.status)}</span>
                <span className="cms-type-pill">{humanizeLabel(page.pageType)}</span>
              </div>
              <div className="cms-page-card-body">
                <div className="cms-page-card-title">
                  <div><strong>{page.title}</strong><small>/{page.slug}{page.navigationLabel ? ` Â· ${page.navigationLabel}` : ''}</small></div>
                  {page.featured && <span className="cms-featured-pill">FEATURED</span>}
                </div>
                <p>{page.excerpt || page.heroSubtitle || page.body.slice(0, 130)}</p>
                <div className="cms-page-card-meta"><span>{page.sections.length} section{page.sections.length === 1 ? '' : 's'}</span><span>Updated {formatDate(page.updatedAt)}</span></div>
                <div className="cms-page-card-actions">
                  {page.status === 'DRAFT' && canWrite && <button type="button" className="secondary-button" onClick={() => edit(page)}><Pencil size={13} /> Edit draft</button>}
                  {page.status === 'DRAFT' && canPublish && <button type="button" className="primary-button" onClick={() => void publish(page)}>Publish</button>}
                  {page.status !== 'ARCHIVED' && canWrite && <button type="button" className="icon-button" title="Archive page" aria-label={`Archive ${page.title}`} onClick={() => { setDrawerError(''); setArchiveTarget(page); }}><Trash2 size={14} /></button>}
                </div>
              </div>
            </article>
          ))}
        </div>
      )}

      <FormDrawer
        open={editorOpen}
        wide
        eyebrow="WEBSITE STUDIO"
        title={previewOpen ? 'Page preview' : editing ? `Edit Â· ${editing.title}` : 'Design website page'}
        description={previewOpen ? 'Visual preview before saving your draft.' : 'Build structured sections and page metadata.'}
        error={drawerError}
        onClose={() => { setEditorOpen(false); setPreviewOpen(false); }}
      >
        {previewOpen && previewDraft ? (
          <div className="cms-preview-shell">
            <CmsPagePreview page={previewDraft} />
            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={() => setPreviewOpen(false)}>Back to editor</button>
            </div>
          </div>
        ) : (
          <form className="member-form cms-editor-form" ref={editorForm} onSubmit={submit}>
            <div className="cms-editor-section">
              <div className="cms-editor-section-heading"><span>01</span><div><strong>Page identity</strong><small>Page type, URL slug and navigation label.</small></div></div>
              <div className="cms-editor-grid">
                <label>Page type<select name="pageType" defaultValue={editing?.pageType ?? 'STANDARD'}>{(['HOME', 'ABOUT', 'MINISTRIES', 'EVENTS', 'GIVING', 'CONTACT', 'NEWS', 'STANDARD'] as CmsPageType[]).map((type) => <option key={type} value={type}>{humanizeLabel(type)}</option>)}</select></label>
                <label>Navigation label<input name="navigationLabel" maxLength={80} defaultValue={editing?.navigationLabel ?? ''} placeholder="e.g. Our Church" /></label>
                <label>Page title *<input name="title" required maxLength={200} defaultValue={editing?.title ?? ''} /></label>
                <label>URL slug *<input name="slug" required maxLength={160} pattern="[a-z0-9]+(?:-[a-z0-9]+)*" defaultValue={editing?.slug ?? ''} placeholder="about-our-church" /></label>
                <label className="cms-editor-span">Short introduction<textarea name="excerpt" maxLength={500} rows={2} defaultValue={editing?.excerpt ?? ''} /></label>
                <label className="cms-featured-check"><input name="featured" type="checkbox" defaultChecked={editing?.featured ?? false} /> Feature this page</label>
                <label>Display order<input name="sortOrder" type="number" min="0" max="10000" defaultValue={editing?.sortOrder ?? 0} /></label>
              </div>
            </div>
            <div className="cms-editor-section">
              <div className="cms-editor-section-heading"><span>02</span><div><strong>Hero &amp; theme</strong><small>First impression and layout style.</small></div></div>
              <div className="cms-editor-grid">
                <label>Hero headline<input name="heroTitle" maxLength={200} defaultValue={editing?.heroTitle ?? ''} /></label>
                <label>Hero subtitle<input name="heroSubtitle" maxLength={500} defaultValue={editing?.heroSubtitle ?? ''} /></label>
                <label className="cms-editor-span">Hero image URL<input name="heroImageUrl" type="url" maxLength={1000} defaultValue={editing?.heroImageUrl ?? ''} placeholder="https://â€¦" /></label>
                <div className="cms-theme-controls">
                  <span>Palette</span>
                  {(['FOREST', 'OCEAN', 'SAND', 'PLUM'] as const).map((theme) => (
                    <button key={theme} type="button" className={`cms-theme-choice cms-theme-${theme.toLowerCase()}${designDraft.theme === theme ? ' cms-theme-choice-selected' : ''}`} onClick={() => setDesignDraft((current) => ({ ...current, theme }))}>{humanizeLabel(theme)}</button>
                  ))}
                </div>
                <label>Hero layout<select value={designDraft.heroLayout} onChange={(event) => setDesignDraft((current) => ({ ...current, heroLayout: event.target.value as CmsPageInput['design']['heroLayout'] }))}><option value="SPLIT">Editorial split</option><option value="CENTERED">Centered welcome</option><option value="MINIMAL">Minimal banner</option></select></label>
              </div>
            </div>
            <div className="cms-editor-section">
              <div className="cms-editor-section-heading">
                <span>03</span>
                <div><strong>Content sections</strong><small>Reorder or add blocks.</small></div>
                <button type="button" className="secondary-button" disabled={sectionDrafts.length >= 24} onClick={() => setSectionDrafts((current) => [...current, { type: 'TEXT', heading: '', body: '' }])}><Plus size={13} /> Add section</button>
              </div>
              <div className="cms-block-list">
                {sectionDrafts.map((section, index) => (
                  <article className="cms-block-card" key={`${index}-${section.type}`}>
                    <header>
                      <span className="cms-block-number">{String(index + 1).padStart(2, '0')}</span>
                      <select value={section.type} onChange={(event) => updateSection(index, 'type', event.target.value)} aria-label={`Section ${index + 1} type`}>
                        {(['TEXT', 'HIGHLIGHT', 'IMAGE', 'CALL_TO_ACTION', 'QUOTE'] as CmsSectionType[]).map((type) => <option key={type} value={type}>{humanizeLabel(type)}</option>)}
                      </select>
                      <div className="cms-block-order">
                        <button type="button" className="icon-button" disabled={index === 0} aria-label="Move up" onClick={() => setSectionDrafts((c) => moveItem(c, index, index - 1))}>â†‘</button>
                        <button type="button" className="icon-button" disabled={index === sectionDrafts.length - 1} aria-label="Move down" onClick={() => setSectionDrafts((c) => moveItem(c, index, index + 1))}>â†“</button>
                        <button type="button" className="icon-button" aria-label="Remove" onClick={() => setSectionDrafts((c) => c.filter((_, i) => i !== index))}><X size={14} /></button>
                      </div>
                    </header>
                    <div className="cms-editor-grid">
                      <label>Heading<input maxLength={200} value={section.heading ?? ''} onChange={(event) => updateSection(index, 'heading', event.target.value)} /></label>
                      {section.type !== 'IMAGE' && <label className="cms-editor-span">Content<textarea rows={3} maxLength={8000} value={section.body ?? ''} onChange={(event) => updateSection(index, 'body', event.target.value)} /></label>}
                      {(section.type === 'IMAGE' || section.type === 'HIGHLIGHT') && <label className="cms-editor-span">Image URL<input type="url" maxLength={1000} value={section.imageUrl ?? ''} onChange={(event) => updateSection(index, 'imageUrl', event.target.value)} placeholder="https://â€¦" /></label>}
                      {section.type === 'CALL_TO_ACTION' && <><label>Button label<input maxLength={80} value={section.buttonText ?? ''} onChange={(event) => updateSection(index, 'buttonText', event.target.value)} /></label><label>Button link<input maxLength={1000} value={section.buttonUrl ?? ''} onChange={(event) => updateSection(index, 'buttonUrl', event.target.value)} placeholder="/contact" /></label></>}
                    </div>
                  </article>
                ))}
              </div>
            </div>
            <div className="cms-editor-section">
              <div className="cms-editor-section-heading"><span>04</span><div><strong>Search summary</strong><small>Optional title and description for search previews.</small></div></div>
              <div className="cms-editor-grid">
                <label>Search title<input name="seoTitle" maxLength={200} defaultValue={editing?.seoTitle ?? ''} /></label>
                <label>Search description<input name="seoDescription" maxLength={320} defaultValue={editing?.seoDescription ?? ''} /></label>
              </div>
            </div>
            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={() => { setEditorOpen(false); setPreviewOpen(false); }}>Cancel</button>
              <button type="button" className="secondary-button" onClick={showPreview}>Preview</button>
              <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Savingâ€¦' : 'Save draft'}</button>
            </div>
          </form>
        )}
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(archiveTarget)}
        eyebrow="ARCHIVE PAGE"
        title={`Archive "${archiveTarget?.title ?? ''}"?`}
        message="The page will be hidden from active pages while retaining its history."
        confirmLabel="Archive page"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setArchiveTarget(null)}
        onConfirm={confirmArchive}
      />
    </WorkspaceFrame>
  );
}

function CmsPagePreview({ page }: { page: CmsPageInput }) {
  return (
    <article className={`cms-preview cms-theme-${page.design.theme.toLowerCase()} cms-hero-${page.design.heroLayout.toLowerCase()}`}>
      <header className="cms-preview-hero">
        {page.heroImageUrl && <img src={page.heroImageUrl} alt="" />}
        <span className="cms-preview-kicker">{page.navigationLabel || humanizeLabel(page.pageType)}</span>
        <h2>{page.heroTitle || page.title}</h2>
        <p>{page.heroSubtitle || page.excerpt || 'Add an introduction to complete this hero.'}</p>
        <small>/{page.slug}</small>
      </header>
      <div className="cms-preview-sections">
        {page.sections.map((section, index) => (
          <section className={`cms-preview-section cms-preview-section-${section.type.toLowerCase()}`} key={`${index}-${section.type}`}>
            {section.imageUrl && <img src={section.imageUrl} alt="" />}
            {section.heading && <h3>{section.heading}</h3>}
            {section.body && <p>{section.body}</p>}
            {section.buttonText && <span className="cms-preview-button">{section.buttonText}</span>}
          </section>
        ))}
      </div>
      <footer>
        <span>{page.featured ? 'Featured page' : 'Standard page'} Â· Order {page.sortOrder}</span>
        <span>Search title: {page.seoTitle || 'Not set'}</span>
      </footer>
    </article>
  );
}

function moveItem<T>(items: T[], from: number, to: number): T[] {
  if (to < 0 || to >= items.length) return items;
  const result = [...items];
  const [item] = result.splice(from, 1);
  result.splice(to, 0, item);
  return result;
}

function DocumentsWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('documents.read');
  const canWrite = permissions.includes('documents.write');
  const [documents, setDocuments] = useState<DocumentRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [uploadOpen, setUploadOpen] = useState(false);
  const [archiveTarget, setArchiveTarget] = useState<DocumentRecord | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    const onNew = () => {
      if (canWrite) { setDrawerError(''); setUploadOpen(true); }
    };
    window.addEventListener('tumsda:new-record', onNew);
    return () => window.removeEventListener('tumsda:new-record', onNew);
  }, [canWrite]);

  useEffect(() => {
    if (!canRead) { setLoading(false); return; }
    const controller = new AbortController();
    setLoading(true);
    getDocuments(token, {}, controller.signal)
      .then(setDocuments)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(messageOf(failure, 'Could not load documents.'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const formElement = event.currentTarget;
    const form = new FormData(formElement);
    const file = form.get('file');
    if (!(file instanceof File) || file.size === 0) { setDrawerError('Choose a file first.'); return; }
    if (file.size > 10 * 1024 * 1024) { setDrawerError('Files must be 10 MB or smaller.'); return; }
    setSaving(true);
    setDrawerError('');
    try {
      await uploadDocument(token, text(form, 'title'), text(form, 'category'), file);
      setUploadOpen(false);
      pushToast({ message: 'Document uploaded.', tone: 'success' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not upload the document.'));
    } finally {
      setSaving(false);
    }
  };

  const download = async (item: DocumentRecord) => {
    setError('');
    try {
      await downloadDocument(token, item.id, item.filename);
    } catch (failure) {
      setError(messageOf(failure, 'Could not download the document.'));
    }
  };

  const confirmArchive = async () => {
    if (!archiveTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await archiveDocument(token, archiveTarget.id);
      setArchiveTarget(null);
      pushToast({ message: 'Document archived.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(messageOf(failure, 'Could not archive this document.'));
    } finally {
      setSaving(false);
    }
  };

  const columns: DataColumn<DocumentRecord>[] = useMemo(() => [
    {
      key: 'title',
      header: 'Document',
      sortValue: (r) => r.title,
      render: (r) => (
        <>
          <strong>{r.title}</strong>
          <span>{r.filename}</span>
        </>
      ),
    },
    { key: 'category', header: 'Category', sortValue: (r) => r.category, render: (r) => humanizeLabel(r.category) },
    {
      key: 'size',
      header: 'Size',
      numeric: true,
      align: 'right',
      sortValue: (r) => r.fileSize,
      render: (r) => formatBytes(r.fileSize),
    },
    { key: 'createdAt', header: 'Added', sortValue: (r) => r.createdAt, render: (r) => formatDate(r.createdAt) },
  ], []);

  const rowActions: RowAction<DocumentRecord>[] = useMemo(() => [
    { label: 'Download', icon: <Download size={14} />, onClick: (r) => void download(r) },
    ...(canWrite ? [{ label: 'Archive file', icon: <Trash2 size={14} />, danger: true, onClick: (r: DocumentRecord) => { setDrawerError(''); setArchiveTarget(r); } }] : []),
  ], [canWrite]);

  return (
    <WorkspaceFrame
      eyebrow="RESOURCES"
      title="Documents"
      description="Upload, categorize and retrieve church files securely."
      loading={loading}
      error={error}
      onRefresh={() => setRefreshKey((key) => key + 1)}
      actions={canWrite ? <button type="button" className="primary-button" onClick={() => { setDrawerError(''); setUploadOpen(true); }}><Plus size={15} /> Upload file</button> : undefined}
    >
      {!canRead && <AccessHint permission="documents.read" />}

      <FormDrawer
        open={uploadOpen}
        eyebrow="DOCUMENTS"
        title="Upload document"
        description="PDF, JPEG, PNG, text, CSV, Word or Excel Â· up to 10 MB."
        error={drawerError}
        onClose={() => setUploadOpen(false)}
      >
        <form className="member-form" onSubmit={submit}>
          <div className="member-form-grid ops-form-grid">
            <label className="ops-wide-field">Document title *<input name="title" required maxLength={200} /></label>
            <label className="ops-wide-field">Category *
              <select name="category" required defaultValue={DOCUMENT_CATEGORIES[0].value}>
                {DOCUMENT_CATEGORIES.map((cat) => <option key={cat.value} value={cat.value}>{cat.label}</option>)}
              </select>
            </label>
            <label className="ops-wide-field">File *
              <input name="file" type="file" required accept=".pdf,.jpg,.jpeg,.png,.txt,.csv,.docx,.xlsx,application/pdf,image/jpeg,image/png,text/plain,text/csv,application/vnd.openxmlformats-officedocument.wordprocessingml.document,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" />
            </label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setUploadOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Uploadingâ€¦' : 'Upload file'}</button>
          </div>
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(archiveTarget)}
        eyebrow="ARCHIVE DOCUMENT"
        title={`Archive "${archiveTarget?.title ?? ''}"?`}
        message="The file will be removed from active listings while retaining audit records."
        confirmLabel="Archive file"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setArchiveTarget(null)}
        onConfirm={confirmArchive}
      />

      {canRead && (
        <DataTable
          rows={documents}
          columns={columns}
          rowKey={(r) => r.id}
          loading={loading}
          emptyIcon={<FileImage size={22} />}
          emptyTitle="No documents stored"
          emptyMessage="Upload minutes, baptism certificates or church records."
          emptyAction={canWrite ? <button type="button" className="primary-button" onClick={() => setUploadOpen(true)}><Plus size={15} /> Upload file</button> : undefined}
          rowActions={rowActions}
          minWidth={620}
        />
      )}
    </WorkspaceFrame>
  );
}

function AccessHint({ permission }: { permission: string }) {
  return <p className="ops-access-hint"><ShieldCheck size={14} /> Viewing this list requires the {permission} permission.</p>;
}

function text(form: FormData, key: string): string {
  return String(form.get(key) ?? '').trim();
}

function messageOf(error: unknown, fallback: string): string {
  return error instanceof Error ? error.message : fallback;
}

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}
