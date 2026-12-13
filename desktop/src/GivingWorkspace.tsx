import { useEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent } from 'react';
import {
  FileSpreadsheet,
  FileText,
  HandCoins,
  Plus,
  Printer,
  RefreshCw,
  RotateCcw,
  Sparkles,
  Trash2,
} from 'lucide-react';
import {
  applyStandardChurchTemplate,
  checkContributionReference,
  createContribution,
  createContributionBatch,
  downloadStatementPdf,
  getContributionSummary,
  getContributions,
  getMemberGivingStatement,
  getMembers,
  getMinistries,
  getSetupStatus,
  openReceiptPdf,
  reverseContribution,
  type AnnualStatementResponse,
  type ContributionInput,
  type ContributionRecord,
  type ContributionSummary,
  type Member,
  type MinistryRecord,
  type ReferenceCheckResult,
  type SetupStatus,
} from './api';
import DataTable, { type DataColumn, type RowAction } from './components/DataTable';
import { ConfirmDialog, ErrorPanel, FormDrawer, MemberPicker, PageHeader, StatusChip, useToast } from './components/ui';
import {
  CHURCH_CURRENCY,
  FUND_OPTIONS,
  formatAmount,
  formatDate,
  formatDateTime,
  humanizeLabel,
  maskPhone,
  todayLocal,
} from './format';
import MpesaReconciliationPanel from './MpesaReconciliationPanel';

const REMEMBER_FUND_KEY = 'tumsda-giving-last-fund';
const REMEMBER_METHOD_KEY = 'tumsda-giving-last-method';
const MPESA_CODE_REGEX = /^[A-Z0-9]{8,12}$/;

function rememberedFund(): string {
  const saved = localStorage.getItem(REMEMBER_FUND_KEY);
  return saved && FUND_OPTIONS.includes(saved as (typeof FUND_OPTIONS)[number]) ? saved : FUND_OPTIONS[0];
}

function rememberedMethod(): ContributionRecord['method'] {
  const saved = localStorage.getItem(REMEMBER_METHOD_KEY) as ContributionRecord['method'] | null;
  if (saved && ['CASH', 'MOBILE_MONEY', 'BANK_TRANSFER', 'CHEQUE', 'OTHER'].includes(saved)) return saved;
  return 'CASH';
}

function makeKey(): string {
  return typeof crypto !== 'undefined' && crypto.randomUUID
    ? crypto.randomUUID()
    : `key-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

interface BatchLineDraft {
  key: string;
  memberId: string;
  donorName: string;
  fund: string;
  method: ContributionRecord['method'];
  reference: string;
  amount: string;
  notes: string;
}

function emptyBatchLine(fund: string, method: ContributionRecord['method']): BatchLineDraft {
  return {
    key: makeKey(),
    memberId: '',
    donorName: '',
    fund,
    method,
    reference: '',
    amount: '',
    notes: '',
  };
}

type TableRow = ContributionRecord & { pending?: boolean };

export default function GivingWorkspace({
  token,
  canRead,
  canWrite,
  canReverse,
  canConfigureFinance = false,
  canReadMembers = false,
  canReadMinistries = false,
  onNavigate,
}: {
  token: string;
  canRead: boolean;
  canWrite: boolean;
  canReverse: boolean;
  canConfigureFinance?: boolean;
  canReadMembers?: boolean;
  canReadMinistries?: boolean;
  onNavigate?: (id: string) => void;
}) {
  const { pushToast } = useToast();
  const [activeTab, setActiveTab] = useState<'receipts' | 'mpesa'>('receipts');
  const [setupStatus, setSetupStatus] = useState<SetupStatus | null>(null);
  const [applyingTemplate, setApplyingTemplate] = useState(false);
  const [members, setMembers] = useState<Member[]>([]);
  const [ministries, setMinistries] = useState<MinistryRecord[]>([]);
  const [records, setRecords] = useState<ContributionRecord[]>([]);
  const [pendingRows, setPendingRows] = useState<TableRow[]>([]);
  const [summary, setSummary] = useState<ContributionSummary[]>([]);
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [appliedPeriod, setAppliedPeriod] = useState({ from: '', to: '' });
  const [nextBeforeId, setNextBeforeId] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [saving, setSaving] = useState(false);
  const [formOpen, setFormOpen] = useState(false);
  const [batchOpen, setBatchOpen] = useState(false);
  const [statementOpen, setStatementOpen] = useState(false);

  const [draft, setDraft] = useState<ContributionInput>(() => ({
    donorName: '',
    memberId: '',
    fund: rememberedFund(),
    receivedOn: todayLocal(),
    amount: '',
    currency: CHURCH_CURRENCY,
    method: rememberedMethod(),
    reference: '',
    notes: '',
    idempotencyKey: makeKey(),
  }));
  const [refCheck, setRefCheck] = useState<ReferenceCheckResult | null>(null);

  const [batchDate, setBatchDate] = useState(todayLocal());
  const [batchCurrency, setBatchCurrency] = useState(CHURCH_CURRENCY);
  const [batchDefaultFund, setBatchDefaultFund] = useState(rememberedFund());
  const [batchDefaultMethod, setBatchDefaultMethod] = useState<ContributionRecord['method']>(rememberedMethod());
  const [batchLines, setBatchLines] = useState<BatchLineDraft[]>(() => [
    emptyBatchLine(rememberedFund(), rememberedMethod()),
    emptyBatchLine(rememberedFund(), rememberedMethod()),
    emptyBatchLine(rememberedFund(), rememberedMethod()),
  ]);

  const [stmtYear, setStmtYear] = useState(new Date().getFullYear());
  const [stmtMemberId, setStmtMemberId] = useState('');
  const [stmtDonorName, setStmtDonorName] = useState('');
  const [stmtPreview, setStmtPreview] = useState<AnnualStatementResponse | null>(null);
  const [stmtBusy, setStmtBusy] = useState(false);
  const [stmtError, setStmtError] = useState('');

  const [reversalTarget, setReversalTarget] = useState<ContributionRecord | null>(null);
  const [reversalDate, setReversalDate] = useState(todayLocal());
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const requestGeneration = useRef(0);
  const fromInputRef = useRef<HTMLInputElement>(null);
  const amountInputRef = useRef<HTMLInputElement>(null);

  const openSingleEntry = () => {
    const currency = setupStatus?.defaultCurrency || CHURCH_CURRENCY;
    setDraft({
      donorName: '',
      memberId: '',
      fund: rememberedFund(),
      receivedOn: todayLocal(),
      amount: '',
      currency,
      method: rememberedMethod(),
      reference: '',
      notes: '',
      idempotencyKey: makeKey(),
    });
    setRefCheck(null);
    setDrawerError('');
    setFormOpen(true);
    window.setTimeout(() => amountInputRef.current?.focus(), 60);
  };

  useEffect(() => {
    const controller = new AbortController();
    getSetupStatus(token, controller.signal)
      .then((status) => {
        setSetupStatus(status);
        const cur = status.defaultCurrency || CHURCH_CURRENCY;
        setDraft((current) => ({ ...current, currency: cur }));
        setBatchCurrency(cur);
      })
      .catch(() => { /* optional setup banner */ });
    if (canReadMembers) {
      getMembers(token, '', controller.signal)
        .then(setMembers)
        .catch(() => { /* fallback to manual donor name */ });
    }
    if (canReadMinistries) {
      getMinistries(token, controller.signal).then(setMinistries).catch(() => {});
    }
    return () => controller.abort();
  }, [token, refreshKey, canReadMembers, canReadMinistries]);

  useEffect(() => {
    const onNew = () => { if (canWrite) openSingleEntry(); };
    const onSearch = () => fromInputRef.current?.focus();
    window.addEventListener('tumsda:new-record', onNew);
    window.addEventListener('tumsda:focus-search', onSearch);
    return () => {
      window.removeEventListener('tumsda:new-record', onNew);
      window.removeEventListener('tumsda:focus-search', onSearch);
    };
  }, [canWrite, setupStatus?.defaultCurrency]);

  useEffect(() => {
    if (!formOpen || draft.method !== 'MOBILE_MONEY') {
      setRefCheck(null);
      return;
    }
    const clean = (draft.reference ?? '').trim().toUpperCase();
    if (clean.length < 4) {
      setRefCheck(null);
      return;
    }
    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      checkContributionReference(token, 'MOBILE_MONEY', clean, controller.signal)
        .then(setRefCheck)
        .catch(() => { /* ignore transient check error */ });
    }, 260);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [token, formOpen, draft.method, draft.reference]);

  useEffect(() => {
    const generation = ++requestGeneration.current;
    if (!canRead) {
      setRecords([]);
      setSummary([]);
      setNextBeforeId(null);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError('');
    setNextBeforeId(null);
    Promise.all([
      getContributions(token, { ...appliedPeriod, limit: 50 }, controller.signal),
      getContributionSummary(token, appliedPeriod, controller.signal),
    ])
      .then(([page, totals]) => {
        if (requestGeneration.current !== generation) return;
        setRecords(page.records);
        setNextBeforeId(page.nextBeforeId);
        setSummary(totals);
      })
      .catch((loadError: unknown) => {
        if (!controller.signal.aborted && requestGeneration.current === generation) {
          setError(loadError instanceof Error ? loadError.message : 'Could not load contribution records.');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted && requestGeneration.current === generation) setLoading(false);
      });
    return () => {
      controller.abort();
      if (requestGeneration.current === generation) requestGeneration.current += 1;
    };
  }, [token, canRead, appliedPeriod, refreshKey]);

  const memberOptions = useMemo(
    () => members.map((m) => ({
      id: m.id,
      label: [m.firstName, m.middleName, m.lastName].filter(Boolean).join(' '),
      sublabel: [maskPhone(m.phone), m.membershipNumber].filter(Boolean).join(' · '),
    })),
    [members],
  );

  const applyTemplate = async () => {
    setApplyingTemplate(true);
    setError('');
    try {
      const result = await applyStandardChurchTemplate(token);
      pushToast({
        message: `Standard church template applied (${result.accountsCreated} accounts, ${result.mappingsCreated} mappings added).`,
        tone: 'success',
      });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not apply standard church template.');
    } finally {
      setApplyingTemplate(false);
    }
  };

  const applyPeriod = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (from && to && from > to) {
      setError('Start date cannot be after end date.');
      return;
    }
    setError('');
    setAppliedPeriod({ from, to });
  };

  const saveContribution = async (addAnother: boolean) => {
    const cleanRef = draft.reference?.trim().toUpperCase();
    if (draft.method === 'MOBILE_MONEY') {
      if (!cleanRef || !MPESA_CODE_REGEX.test(cleanRef)) {
        setDrawerError('Enter a valid 8-12 letter/digit M-Pesa reference code (e.g. UB12XYZ890).');
        return;
      }
    }

    const idempotencyKey = draft.idempotencyKey || makeKey();
    const pendingId = `pending-${idempotencyKey}`;
    const optimisticRow: TableRow = {
      id: pendingId,
      donorName: draft.donorName?.trim() || 'Unspecified giver',
      fund: draft.fund.trim(),
      receivedOn: draft.receivedOn,
      amount: Number(draft.amount || 0).toFixed(2),
      currency: draft.currency.trim().toUpperCase() || CHURCH_CURRENCY,
      method: draft.method,
      reference: cleanRef || null,
      notes: draft.notes?.trim() || null,
      entryType: 'RECEIPT',
      reversalOfId: null,
      reversalReason: null,
      reversed: false,
      createdAt: new Date().toISOString(),
      memberId: draft.memberId || null,
      idempotencyKey,
      pending: true,
    };

    localStorage.setItem(REMEMBER_FUND_KEY, draft.fund);
    localStorage.setItem(REMEMBER_METHOD_KEY, draft.method);

    setSaving(true);
    setDrawerError('');
    setPendingRows((curr) => [optimisticRow, ...curr]);
    try {
      await createContribution(token, {
        ...draft,
        donorName: draft.donorName?.trim() || undefined,
        memberId: draft.memberId || undefined,
        fund: draft.fund.trim(),
        currency: draft.currency.trim().toUpperCase() || CHURCH_CURRENCY,
        reference: cleanRef || undefined,
        notes: draft.notes?.trim() || undefined,
        ministryId: draft.ministryId || undefined,
        idempotencyKey,
      });

      setPendingRows((curr) => curr.filter((row) => row.id !== pendingId));
      setRefreshKey((k) => k + 1);
      pushToast({ message: 'Contribution recorded and posted to ledger.', tone: 'success' });

      if (addAnother) {
        setDraft((curr) => ({
          ...curr,
          donorName: '',
          memberId: '',
          amount: '',
          reference: '',
          notes: '',
          idempotencyKey: makeKey(),
        }));
        setRefCheck(null);
        window.setTimeout(() => amountInputRef.current?.focus(), 40);
      } else {
        setFormOpen(false);
      }
    } catch (submitError: unknown) {
      setPendingRows((curr) => curr.filter((row) => row.id !== pendingId));
      setDrawerError(submitError instanceof Error ? submitError.message : 'Could not record this contribution.');
    } finally {
      setSaving(false);
    }
  };

  const submitContribution = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    void saveContribution(false);
  };

  const handleDrawerKeyDown = (event: KeyboardEvent<HTMLFormElement>) => {
    if ((event.ctrlKey || event.metaKey) && event.key === 'Enter' && !saving) {
      event.preventDefault();
      if (event.currentTarget.reportValidity()) {
        void saveContribution(true);
      }
    }
  };

  const batchTotal = useMemo(
    () => batchLines.reduce((sum, row) => sum + (Number(row.amount) > 0 ? Number(row.amount) : 0), 0),
    [batchLines],
  );

  const submitBatch = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const nonEmpty = batchLines.filter((line) => Number(line.amount) > 0 || line.donorName.trim() || line.reference.trim());
    if (nonEmpty.length === 0) {
      setDrawerError('Enter at least one line with an amount before saving the batch.');
      return;
    }
    const payloads: ContributionInput[] = [];
    for (let i = 0; i < nonEmpty.length; i++) {
      const line = nonEmpty[i];
      if (!(Number(line.amount) > 0)) {
        setDrawerError(`Row ${i + 1}: enter a positive amount.`);
        return;
      }
      const cleanRef = line.reference.trim().toUpperCase();
      if (line.method === 'MOBILE_MONEY' && (!cleanRef || !MPESA_CODE_REGEX.test(cleanRef))) {
        setDrawerError(`Row ${i + 1}: enter an 8-12 character M-Pesa reference.`);
        return;
      }
      payloads.push({
        memberId: line.memberId || undefined,
        donorName: line.donorName.trim() || undefined,
        fund: line.fund,
        receivedOn: batchDate,
        amount: Number(line.amount).toFixed(2),
        currency: batchCurrency.trim().toUpperCase() || CHURCH_CURRENCY,
        method: line.method,
        reference: cleanRef || undefined,
        notes: line.notes.trim() || undefined,
        idempotencyKey: line.key,
      });
    }

    setSaving(true);
    setDrawerError('');
    try {
      const saved = await createContributionBatch(token, payloads);
      setBatchOpen(false);
      setBatchLines([
        emptyBatchLine(batchDefaultFund, batchDefaultMethod),
        emptyBatchLine(batchDefaultFund, batchDefaultMethod),
        emptyBatchLine(batchDefaultFund, batchDefaultMethod),
      ]);
      setRefreshKey((k) => k + 1);
      pushToast({ message: `Recorded ${saved.length} service contribution${saved.length === 1 ? '' : 's'}.`, tone: 'success' });
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not save service batch.');
    } finally {
      setSaving(false);
    }
  };

  const loadStatementPreview = async (event?: FormEvent<HTMLFormElement>) => {
    event?.preventDefault();
    if (!stmtMemberId && !stmtDonorName.trim()) {
      setStmtError('Select a church member or enter a giver name.');
      return;
    }
    setStmtBusy(true);
    setStmtError('');
    try {
      const data = await getMemberGivingStatement(token, stmtYear, {
        memberId: stmtMemberId || undefined,
        donorName: stmtDonorName.trim() || undefined,
      });
      setStmtPreview(data);
    } catch (failure: unknown) {
      setStmtError(failure instanceof Error ? failure.message : 'Could not load annual statement.');
    } finally {
      setStmtBusy(false);
    }
  };

  const confirmReversal = async (reason = '') => {
    if (!reversalTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await reverseContribution(token, reversalTarget.id, { reason, reversalDate });
      setReversalTarget(null);
      pushToast({ message: 'Reversal entry posted. Original receipt preserved.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (reverseError: unknown) {
      setDrawerError(reverseError instanceof Error ? reverseError.message : 'Could not reverse this contribution.');
    } finally {
      setSaving(false);
    }
  };

  const loadOlder = async () => {
    if (nextBeforeId === null || loadingMore) return;
    const generation = requestGeneration.current;
    setLoadingMore(true);
    setError('');
    try {
      const page = await getContributions(token, { ...appliedPeriod, beforeId: nextBeforeId, limit: 50 });
      if (requestGeneration.current !== generation) return;
      setRecords((current) => [...current, ...page.records]);
      setNextBeforeId(page.nextBeforeId);
    } catch (loadError: unknown) {
      if (requestGeneration.current === generation) {
        setError(loadError instanceof Error ? loadError.message : 'Could not load more entries.');
      }
    } finally {
      if (requestGeneration.current === generation) setLoadingMore(false);
    }
  };

  const displayedRows: TableRow[] = useMemo(() => [...pendingRows, ...records], [pendingRows, records]);

  const columns: DataColumn<TableRow>[] = useMemo(() => [
    {
      key: 'receivedOn',
      header: 'Date',
      sortValue: (row) => row.receivedOn,
      render: (row) => (
        <>
          <strong>{formatDate(row.receivedOn)}</strong>
          <span>{row.pending ? 'Confirming…' : formatDateTime(row.createdAt)}</span>
        </>
      ),
    },
    {
      key: 'donor',
      header: 'Member / Fund',
      sortValue: (row) => row.donorName || row.fund,
      render: (row) => (
        <>
          <strong>{row.donorName || 'Unspecified giver'}</strong>
          <span>{row.fund}</span>
        </>
      ),
    },
    {
      key: 'method',
      header: 'Method & Ref',
      sortValue: (row) => row.method,
      render: (row) => (
        <>
          <strong>{humanizeLabel(row.method)}</strong>
          <span>{row.reference || 'No reference'}</span>
        </>
      ),
    },
    {
      key: 'amount',
      header: 'Amount',
      numeric: true,
      align: 'right',
      sortValue: (row) => Number(row.amount),
      render: (row) => (
        <span className={row.entryType === 'REVERSAL' ? 'giving-negative-amount' : 'giving-positive-amount'}>
          {formatAmount(row.amount, row.currency)}
        </span>
      ),
    },
    {
      key: 'status',
      header: 'Entry',
      sortValue: (row) => (row.pending ? 'Pending' : row.entryType === 'REVERSAL' ? 'Reversal' : row.reversed ? 'Reversed' : 'Receipt'),
      render: (row) => (
        <>
          <StatusChip
            label={row.pending ? 'Pending…' : row.entryType === 'REVERSAL' ? 'Reversal' : row.reversed ? 'Reversed' : 'Receipt'}
            tone={row.pending ? 'warning' : row.entryType === 'REVERSAL' ? 'danger' : row.reversed ? 'warning' : 'success'}
          />
          {row.reversalReason && <span className="giving-reason">{row.reversalReason}</span>}
        </>
      ),
    },
  ], []);

  const rowActions: RowAction<TableRow>[] = useMemo(() => [
    {
      label: 'Print / view receipt (PDF)',
      icon: <Printer size={14} />,
      hidden: (row) => Boolean(row.pending),
      onClick: (row) => {
        void openReceiptPdf(token, row.id).catch((failure: unknown) => {
          pushToast({ message: failure instanceof Error ? failure.message : 'Could not open receipt PDF.', tone: 'error' });
        });
      },
    },
    ...(canReverse
      ? [{
          label: 'Reverse entry',
          icon: <RotateCcw size={14} />,
          danger: true,
          hidden: (row: TableRow) => Boolean(row.pending) || row.entryType !== 'RECEIPT' || row.reversed,
          onClick: (row: TableRow) => {
            setReversalTarget(row);
            setReversalDate(todayLocal());
            setDrawerError('');
          },
        }]
      : []),
  ], [canReverse, pushToast, token]);

  const today = todayLocal();

  return (
    <section className="members-workspace surface giving-workspace">
      <PageHeader
        eyebrow="MONEY"
        title="Giving"
        description="Record tithes and offerings, reconcile M-Pesa statements, print receipts and post reversals."
        actions={
          <div className="giving-toolbar-actions">
            {canRead && (
              <>
                <button type="button" className="secondary-button" onClick={() => setRefreshKey((key) => key + 1)} disabled={loading}>
                  <RefreshCw size={15} /> Refresh
                </button>
                <button type="button" className="secondary-button" onClick={() => { setStmtError(''); setStatementOpen(true); }}>
                  <FileText size={15} /> Annual statement
                </button>
              </>
            )}
            {canWrite && (
              <>
                <button
                  type="button"
                  className="secondary-button"
                  onClick={() => {
                    setDrawerError('');
                    setBatchDate(todayLocal());
                    setBatchCurrency(setupStatus?.defaultCurrency || CHURCH_CURRENCY);
                    setBatchOpen(true);
                  }}
                >
                  <FileSpreadsheet size={15} /> Service batch grid
                </button>
                <button type="button" className="primary-button" onClick={openSingleEntry}>
                  <Plus size={16} /> Record giving
                </button>
              </>
            )}
          </div>
        }
      />

      {setupStatus && !setupStatus.givingMappingsReady && (
        <div className="setup-callout" role="status">
          <div className="setup-callout-copy">
            <strong>Finish setup before recording giving</strong>
            <span>Funds and payment methods must be mapped to your chart of accounts before contributions can post.</span>
          </div>
          <div className="setup-callout-actions">
            {canConfigureFinance && (
              <button type="button" className="primary-button" disabled={applyingTemplate} onClick={() => void applyTemplate()}>
                <Sparkles size={14} /> {applyingTemplate ? 'Applying…' : 'Use standard church template'}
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

      <div className="ops-tabs" role="tablist" aria-label="Giving views">
        <button
          type="button"
          className={`ops-tab${activeTab === 'receipts' ? ' ops-tab-active' : ''}`}
          onClick={() => setActiveTab('receipts')}
        >
          Receipts &amp; Batches
        </button>
        <button
          type="button"
          className={`ops-tab${activeTab === 'mpesa' ? ' ops-tab-active' : ''}`}
          onClick={() => setActiveTab('mpesa')}
        >
          M-Pesa Statement Match
        </button>
      </div>

      {activeTab === 'mpesa' ? (
        <MpesaReconciliationPanel
          token={token}
          canRead={canRead}
          canWrite={canWrite}
          members={members}
          onMatched={() => setRefreshKey((k) => k + 1)}
        />
      ) : (
        <>
          {canRead && (
            <form className="giving-period-form" onSubmit={applyPeriod}>
              <label>From<input ref={fromInputRef} type="date" value={from} max={today} onChange={(event) => setFrom(event.target.value)} /></label>
              <label>Through<input type="date" value={to} max={today} onChange={(event) => setTo(event.target.value)} /></label>
              <button className="secondary-button" type="submit" disabled={loading}>Apply period</button>
              <span>Totals include all matching entries in the selected range.</span>
            </form>
          )}

          {canRead && (
            <div className="giving-summary-grid" aria-label="Contribution totals">
              {summary.length === 0 ? (
                <div className="giving-summary-empty">No contribution totals for this period.</div>
              ) : summary.map((total) => (
                <article className="giving-summary-card" key={total.currency}>
                  <span>Net recorded · {total.currency}</span>
                  <strong className="ui-tabular">{formatAmount(total.netAmount, total.currency)}</strong>
                  <small>{formatAmount(total.grossReceived, total.currency)} received · {formatAmount(total.reversedAmount, total.currency)} reversed</small>
                </article>
              ))}
            </div>
          )}

          {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

          {canRead ? (
            <DataTable
              rows={displayedRows}
              columns={columns}
              rowKey={(row) => row.id}
              loading={loading}
              emptyIcon={<HandCoins size={22} />}
              emptyTitle="No giving records yet"
              emptyMessage="Record a verified receipt or adjust the date filter."
              emptyAction={canWrite ? <button type="button" className="primary-button" onClick={openSingleEntry}><Plus size={15} /> Record giving</button> : undefined}
              rowActions={rowActions}
              minWidth={780}
            />
          ) : (
            <p className="giving-access-note">This account can record giving entries, while history viewing requires reading access.</p>
          )}

          {canRead && (
            <div className="audit-footer">
              <span>{records.length} displayed · summaries cover the entire selected period.</span>
              {nextBeforeId !== null && (
                <button type="button" className="secondary-button" onClick={() => void loadOlder()} disabled={loadingMore}>
                  {loadingMore ? 'Loading…' : 'Load older entries'}
                </button>
              )}
            </div>
          )}
        </>
      )}

      <FormDrawer
        open={formOpen}
        eyebrow="FAST ENTRY"
        title="Record contribution"
        description="Remembers your last fund and payment method. Press Ctrl+Enter to save and add another."
        error={drawerError}
        onClose={() => setFormOpen(false)}
      >
        <form className="member-form" onSubmit={submitContribution} onKeyDown={handleDrawerKeyDown}>
          <div className="member-form-grid giving-form-grid">
            <label>Fund *
              <select required value={draft.fund} onChange={(event) => setDraft({ ...draft, fund: event.target.value })}>
                {FUND_OPTIONS.map((fund) => <option key={fund} value={fund}>{fund}</option>)}
              </select>
            </label>
            <label>Amount *
              <input
                ref={amountInputRef}
                required
                type="number"
                min="0.01"
                max="9999999999999.99"
                step="0.01"
                inputMode="decimal"
                value={draft.amount}
                onChange={(event) => setDraft({ ...draft, amount: event.target.value })}
              />
            </label>
            <label>Payment method *
              <select required value={draft.method} onChange={(event) => setDraft({ ...draft, method: event.target.value as ContributionInput['method'] })}>
                <option value="CASH">Cash</option>
                <option value="MOBILE_MONEY">M-Pesa / Mobile</option>
                <option value="BANK_TRANSFER">Bank transfer</option>
                <option value="CHEQUE">Cheque</option>
                <option value="OTHER">Other</option>
              </select>
            </label>
            <label>Received on *
              <input required type="date" max={today} value={draft.receivedOn} onChange={(event) => setDraft({ ...draft, receivedOn: event.target.value })} />
            </label>
            <label>Currency *
              <input required maxLength={3} minLength={3} pattern="[A-Za-z]{3}" value={draft.currency} onChange={(event) => setDraft({ ...draft, currency: event.target.value.toUpperCase() })} />
            </label>
            {memberOptions.length > 0 && (
              <div className="ui-field">
                <span>Member (optional)</span>
                <MemberPicker
                  options={memberOptions}
                  value={draft.memberId ?? ''}
                  onChange={(selectedId) => {
                    const hit = memberOptions.find((m) => m.id === selectedId);
                    setDraft((curr) => ({ ...curr, memberId: selectedId, donorName: hit ? hit.label : curr.donorName }));
                  }}
                  placeholder="Link to member…"
                />
              </div>
            )}
            <label>Giver name
              <input maxLength={200} value={draft.donorName ?? ''} onChange={(event) => setDraft({ ...draft, donorName: event.target.value })} placeholder="Name on envelope or M-Pesa" />
            </label>
            <label>
              {draft.method === 'MOBILE_MONEY' ? 'M-Pesa reference *' : 'Reference'}
              <input
                maxLength={80}
                required={draft.method === 'MOBILE_MONEY'}
                value={draft.reference ?? ''}
                onChange={(event) => setDraft({
                  ...draft,
                  reference: draft.method === 'MOBILE_MONEY' ? event.target.value.toUpperCase() : event.target.value,
                })}
                placeholder={draft.method === 'MOBILE_MONEY' ? 'e.g. UB12XYZ890' : 'Optional receipt / slip no.'}
              />
            </label>
            {ministries.length > 0 && (
              <label>Ministry (optional)
                <select value={draft.ministryId ?? ''} onChange={(event) => setDraft({ ...draft, ministryId: event.target.value })}>
                  <option value="">General church</option>
                  {ministries.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                </select>
              </label>
            )}
            <label className="giving-notes">Notes
              <input maxLength={1000} value={draft.notes ?? ''} onChange={(event) => setDraft({ ...draft, notes: event.target.value })} />
            </label>
          </div>

          {draft.method === 'MOBILE_MONEY' && refCheck && (refCheck.duplicate || !refCheck.validFormat) && (
            <div className={`mpesa-warning-banner${refCheck.duplicate ? ' danger' : ''}`} role="alert">
              {refCheck.duplicate
                ? `Duplicate warning: ${refCheck.normalizedReference} was already recorded on ${formatDate(refCheck.existingDate)} (${formatAmount(refCheck.existingAmount, refCheck.existingCurrency ?? 'KES')}).`
                : 'M-Pesa reference should be 8-12 uppercase letters/digits with no spaces.'}
            </div>
          )}

          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setFormOpen(false)}>Cancel</button>
            <button
              type="button"
              className="secondary-button"
              disabled={saving}
              onClick={(e) => {
                const form = e.currentTarget.form;
                if (form && form.reportValidity()) void saveContribution(true);
              }}
            >
              Save &amp; add another (Ctrl+Enter)
            </button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : 'Record receipt'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={batchOpen}
        wide
        eyebrow="SERVICE COLLECTION"
        title="Batch contribution grid"
        description="Enter multiple tithe and offering envelopes for one service and save them atomically."
        error={drawerError}
        onClose={() => setBatchOpen(false)}
      >
        <form className="member-form" onSubmit={submitBatch}>
          <div className="member-form-grid ops-form-grid">
            <label>Service date *<input type="date" required max={today} value={batchDate} onChange={(e) => setBatchDate(e.target.value)} /></label>
            <label>Currency *<input required maxLength={3} minLength={3} pattern="[A-Za-z]{3}" value={batchCurrency} onChange={(e) => setBatchCurrency(e.target.value.toUpperCase())} /></label>
            <label>Default fund
              <select value={batchDefaultFund} onChange={(e) => setBatchDefaultFund(e.target.value)}>
                {FUND_OPTIONS.map((f) => <option key={f} value={f}>{f}</option>)}
              </select>
            </label>
            <label>Default method
              <select value={batchDefaultMethod} onChange={(e) => setBatchDefaultMethod(e.target.value as ContributionRecord['method'])}>
                <option value="CASH">Cash</option>
                <option value="MOBILE_MONEY">M-Pesa / Mobile</option>
                <option value="BANK_TRANSFER">Bank transfer</option>
                <option value="CHEQUE">Cheque</option>
                <option value="OTHER">Other</option>
              </select>
            </label>
          </div>

          <div className="batch-grid-wrap">
            <table className="batch-grid-table">
              <thead>
                <tr>
                  <th>Giver / Member</th>
                  <th>Fund</th>
                  <th>Method</th>
                  <th>Reference</th>
                  <th className="ui-col-right">Amount</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {batchLines.map((line, index) => (
                  <tr key={line.key}>
                    <td>
                      <input
                        value={line.donorName}
                        maxLength={200}
                        placeholder={`Giver #${index + 1}`}
                        onChange={(e) => setBatchLines((curr) => curr.map((r) => r.key === line.key ? { ...r, donorName: e.target.value } : r))}
                      />
                    </td>
                    <td>
                      <select
                        value={line.fund}
                        onChange={(e) => setBatchLines((curr) => curr.map((r) => r.key === line.key ? { ...r, fund: e.target.value } : r))}
                      >
                        {FUND_OPTIONS.map((f) => <option key={f} value={f}>{f}</option>)}
                      </select>
                    </td>
                    <td>
                      <select
                        value={line.method}
                        onChange={(e) => setBatchLines((curr) => curr.map((r) => r.key === line.key ? { ...r, method: e.target.value as ContributionRecord['method'] } : r))}
                      >
                        <option value="CASH">Cash</option>
                        <option value="MOBILE_MONEY">M-Pesa</option>
                        <option value="BANK_TRANSFER">Bank</option>
                        <option value="CHEQUE">Cheque</option>
                        <option value="OTHER">Other</option>
                      </select>
                    </td>
                    <td>
                      <input
                        value={line.reference}
                        maxLength={80}
                        placeholder={line.method === 'MOBILE_MONEY' ? 'M-Pesa code *' : 'Ref'}
                        onChange={(e) => setBatchLines((curr) => curr.map((r) => r.key === line.key ? { ...r, reference: line.method === 'MOBILE_MONEY' ? e.target.value.toUpperCase() : e.target.value } : r))}
                      />
                    </td>
                    <td>
                      <input
                        type="number"
                        min="0"
                        step="0.01"
                        className="batch-amount-input"
                        value={line.amount}
                        placeholder="0.00"
                        onChange={(e) => setBatchLines((curr) => curr.map((r) => r.key === line.key ? { ...r, amount: e.target.value } : r))}
                      />
                    </td>
                    <td>
                      {batchLines.length > 1 && (
                        <button
                          type="button"
                          className="icon-button"
                          aria-label="Remove row"
                          onClick={() => setBatchLines((curr) => curr.filter((r) => r.key !== line.key))}
                        >
                          <Trash2 size={14} />
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="batch-toolbar">
            <button
              type="button"
              className="secondary-button"
              onClick={() => setBatchLines((curr) => [...curr, emptyBatchLine(batchDefaultFund, batchDefaultMethod)])}
              disabled={batchLines.length >= 50}
            >
              <Plus size={14} /> Add row
            </button>
            <strong className="ui-tabular">Batch total: {formatAmount(batchTotal, batchCurrency)}</strong>
          </div>

          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setBatchOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving batch…' : 'Save batch'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={statementOpen}
        wide
        eyebrow="ANNUAL STATEMENT"
        title="Annual member giving statement"
        description="Preview year-to-date stewardship totals by fund and export an official PDF statement."
        error={stmtError}
        onClose={() => setStatementOpen(false)}
      >
        <form className="member-form" onSubmit={loadStatementPreview}>
          <div className="member-form-grid ops-form-grid">
            <label>Year *<input type="number" min={2000} max={2100} required value={stmtYear} onChange={(e) => setStmtYear(Number(e.target.value))} /></label>
            {memberOptions.length > 0 && (
              <div className="ui-field">
                <span>Member</span>
                <MemberPicker
                  options={memberOptions}
                  value={stmtMemberId}
                  onChange={(id) => {
                    setStmtMemberId(id);
                    const hit = memberOptions.find((m) => m.id === id);
                    if (hit) setStmtDonorName(hit.label);
                  }}
                  placeholder="Select church member…"
                />
              </div>
            )}
            <label>Or donor name
              <input maxLength={200} value={stmtDonorName} onChange={(e) => setStmtDonorName(e.target.value)} placeholder="Exact name on receipts" />
            </label>
          </div>
          <div className="import-helper-row">
            <button type="submit" className="secondary-button" disabled={stmtBusy}>
              {stmtBusy ? 'Loading…' : 'Preview statement'}
            </button>
            <button
              type="button"
              className="primary-button"
              disabled={stmtBusy || (!stmtMemberId && !stmtDonorName.trim())}
              onClick={() => {
                setStmtError('');
                void downloadStatementPdf(token, stmtYear, {
                  memberId: stmtMemberId || undefined,
                  donorName: stmtDonorName.trim() || undefined,
                }).catch((failure: unknown) => {
                  setStmtError(failure instanceof Error ? failure.message : 'Could not download statement PDF.');
                });
              }}
            >
              <FileText size={14} /> Download PDF statement
            </button>
          </div>

          {stmtPreview && (
            <div className="statement-preview">
              <div className="giving-summary-grid">
                <article className="giving-summary-card">
                  <span>{stmtPreview.donorName} · {stmtPreview.year}</span>
                  <strong className="ui-tabular">{formatAmount(stmtPreview.netAmount, stmtPreview.currency)}</strong>
                  <small>
                    Gross {formatAmount(stmtPreview.grossReceived, stmtPreview.currency)} · Reversed {formatAmount(stmtPreview.reversedAmount, stmtPreview.currency)}
                  </small>
                </article>
              </div>
              {stmtPreview.fundTotals.length > 0 && (
                <div className="statement-funds">
                  {stmtPreview.fundTotals.map((f) => (
                    <div key={f.fund} className="statement-fund-row">
                      <span>{f.fund} ({f.count})</span>
                      <strong className="ui-tabular">{formatAmount(f.netAmount, stmtPreview.currency)}</strong>
                    </div>
                  ))}
                </div>
              )}
            </div>
          )}
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(reversalTarget)}
        eyebrow="REVERSAL"
        title={`Reverse receipt ${reversalTarget ? reversalTarget.id.slice(0, 8) : ''}`}
        message="This posts an equal negative entry without erasing the original record."
        confirmLabel="Post reversal"
        tone="danger"
        requireReason
        busy={saving}
        error={drawerError}
        onCancel={() => setReversalTarget(null)}
        onConfirm={confirmReversal}
      />
    </section>
  );
}
