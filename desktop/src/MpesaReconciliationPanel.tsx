import { useEffect, useMemo, useState, type ChangeEvent, type FormEvent } from 'react';
import { Check, FileSpreadsheet, Link2, RefreshCw, Upload, XCircle } from 'lucide-react';
import {
  getMpesaLines,
  ignoreMpesaLine,
  importMpesaCsv,
  matchMpesaLine,
  type Member,
  type MpesaLineRecord,
} from './api';
import DataTable, { type DataColumn } from './components/DataTable';
import { ErrorPanel, FormDrawer, MemberPicker, StatusChip, useToast } from './components/ui';
import { FUND_OPTIONS, formatAmount, formatDate, humanizeLabel, maskPhone } from './format';

export default function MpesaReconciliationPanel({
  token,
  canRead,
  canWrite,
  members,
  onMatched,
}: {
  token: string;
  canRead: boolean;
  canWrite: boolean;
  members: Member[];
  onMatched: () => void;
}) {
  const { pushToast } = useToast();
  const [lines, setLines] = useState<MpesaLineRecord[]>([]);
  const [statusFilter, setStatusFilter] = useState<'UNMATCHED' | 'MATCHED' | 'IGNORED' | 'ALL'>('UNMATCHED');
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [refreshKey, setRefreshKey] = useState(0);
  const [createMatchLine, setCreateMatchLine] = useState<MpesaLineRecord | null>(null);
  const [fund, setFund] = useState<string>(FUND_OPTIONS[0]);
  const [memberId, setMemberId] = useState('');
  const [donorName, setDonorName] = useState('');
  const [notes, setNotes] = useState('');
  const [drawerError, setDrawerError] = useState('');

  useEffect(() => {
    if (!canRead) {
      setLines([]);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError('');
    getMpesaLines(token, statusFilter, controller.signal)
      .then(setLines)
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setError(failure instanceof Error ? failure.message : 'Could not load M-Pesa statement lines.');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, statusFilter, refreshKey]);

  const handleUpload = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setBusy(true);
    setError('');
    try {
      const res = await importMpesaCsv(token, file);
      pushToast({
        message: `Imported ${res.importedCount} M-Pesa line(s) (${res.autoMatchedCount} auto-matched, ${res.skippedCount} skipped).`,
        tone: 'success',
      });
      setRefreshKey((k) => k + 1);
      onMatched();
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not import M-Pesa CSV.');
    } finally {
      setBusy(false);
    }
  };

  const confirmSuggested = async (line: MpesaLineRecord) => {
    if (!line.suggestedContributionId) return;
    setBusy(true);
    setError('');
    try {
      await matchMpesaLine(token, line.id, { contributionId: line.suggestedContributionId });
      pushToast({ message: `Matched ${line.receiptNo} to existing receipt.`, tone: 'success' });
      setRefreshKey((k) => k + 1);
      onMatched();
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not match line.');
    } finally {
      setBusy(false);
    }
  };

  const ignoreLine = async (line: MpesaLineRecord) => {
    setBusy(true);
    setError('');
    try {
      await ignoreMpesaLine(token, line.id);
      pushToast({ message: `${line.receiptNo} marked ignored.`, tone: 'info' });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not ignore line.');
    } finally {
      setBusy(false);
    }
  };

  const openRecordDrawer = (line: MpesaLineRecord) => {
    setCreateMatchLine(line);
    setFund(FUND_OPTIONS[0]);
    setMemberId('');
    setDonorName(line.payerName ?? '');
    setNotes(line.details ?? '');
    setDrawerError('');
  };

  const submitCreateMatch = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!createMatchLine) return;
    setBusy(true);
    setDrawerError('');
    try {
      await matchMpesaLine(token, createMatchLine.id, {
        fund,
        memberId: memberId || undefined,
        donorName: donorName.trim() || undefined,
        notes: notes.trim() || undefined,
      });
      setCreateMatchLine(null);
      pushToast({ message: `Recorded and matched M-Pesa receipt ${createMatchLine.receiptNo}.`, tone: 'success' });
      setRefreshKey((k) => k + 1);
      onMatched();
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not create matched contribution.');
    } finally {
      setBusy(false);
    }
  };

  const memberOptions = useMemo(
    () => members.map((m) => ({
      id: m.id,
      label: [m.firstName, m.middleName, m.lastName].filter(Boolean).join(' '),
      sublabel: [maskPhone(m.phone), m.membershipNumber].filter(Boolean).join(' · '),
    })),
    [members],
  );

  const columns: DataColumn<MpesaLineRecord>[] = useMemo(() => [
    {
      key: 'receiptNo',
      header: 'M-Pesa Ref / Date',
      sortValue: (r) => r.receivedOn,
      render: (r) => (
        <>
          <strong>{r.receiptNo}</strong>
          <span>{formatDate(r.receivedOn)}{r.completedAt ? ` · ${r.completedAt}` : ''}</span>
        </>
      ),
    },
    {
      key: 'payer',
      header: 'Sender / Details',
      sortValue: (r) => r.payerName ?? '',
      render: (r) => (
        <>
          <strong>{r.payerName || 'M-Pesa Sender'}</strong>
          <span>{[r.payerPhone ? maskPhone(r.payerPhone) : '', r.details ?? ''].filter(Boolean).join(' · ') || 'No details'}</span>
        </>
      ),
    },
    {
      key: 'amount',
      header: 'Paid In',
      numeric: true,
      align: 'right',
      sortValue: (r) => Number(r.amount),
      render: (r) => <span className="giving-positive-amount">{formatAmount(r.amount, r.currency)}</span>,
    },
    {
      key: 'status',
      header: 'Status',
      sortValue: (r) => r.matchStatus,
      render: (r) => (
        <>
          <StatusChip
            label={humanizeLabel(r.matchStatus)}
            tone={r.matchStatus === 'MATCHED' ? 'success' : r.matchStatus === 'UNMATCHED' ? 'warning' : 'neutral'}
          />
          {r.matchedContributionId && (
            <span>Matched · {r.matchedDonor || 'Unspecified'} · {r.matchedFund}</span>
          )}
          {r.matchStatus === 'UNMATCHED' && r.suggestedLabel && (
            <span>Suggested: {r.suggestedLabel}</span>
          )}
        </>
      ),
    },
    {
      key: 'actions',
      header: 'Match action',
      render: (r) => (
        r.matchStatus === 'UNMATCHED' && canWrite ? (
          <div className="mpesa-row-actions">
            {r.suggestedContributionId && (
              <button type="button" className="secondary-button step-action-btn" disabled={busy} onClick={(e) => { e.stopPropagation(); void confirmSuggested(r); }}>
                <Check size={13} /> Confirm match
              </button>
            )}
            <button type="button" className="primary-button step-action-btn" disabled={busy} onClick={(e) => { e.stopPropagation(); openRecordDrawer(r); }}>
              <Link2 size={13} /> Record giving
            </button>
            <button type="button" className="secondary-button step-action-btn" disabled={busy} onClick={(e) => { e.stopPropagation(); void ignoreLine(r); }}>
              <XCircle size={13} /> Ignore
            </button>
          </div>
        ) : (
          <span>{r.matchStatus === 'MATCHED' ? 'Reconciled' : '—'}</span>
        )
      ),
    },
  ], [busy, canWrite]);

  return (
    <div className="mpesa-panel">
      <div className="mpesa-toolbar">
        <div className="import-summary-strip">
          {(['UNMATCHED', 'MATCHED', 'IGNORED', 'ALL'] as const).map((status) => (
            <button
              key={status}
              type="button"
              className={`import-filter-pill${statusFilter === status ? ' active' : ''}`}
              onClick={() => setStatusFilter(status)}
            >
              {status === 'ALL' ? 'All lines' : humanizeLabel(status)}
            </button>
          ))}
        </div>
        <div className="giving-toolbar-actions">
          <button type="button" className="secondary-button" disabled={loading} onClick={() => setRefreshKey((k) => k + 1)}>
            <RefreshCw size={14} /> Refresh
          </button>
          {canWrite && (
            <label className="primary-button mpesa-upload-btn">
              <Upload size={14} /> {busy ? 'Uploading…' : 'Upload M-Pesa CSV'}
              <input type="file" accept=".csv,text/csv" hidden disabled={busy} onChange={handleUpload} />
            </label>
          )}
        </div>
      </div>

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      <DataTable
        rows={lines}
        columns={columns}
        rowKey={(r) => r.id}
        loading={loading}
        emptyIcon={<FileSpreadsheet size={22} />}
        emptyTitle="No M-Pesa statement lines"
        emptyMessage="Upload an M-Pesa statement CSV to auto-match receipts and record unmatched inflows."
        minWidth={780}
      />

      <FormDrawer
        open={Boolean(createMatchLine)}
        eyebrow="M-PESA RECONCILIATION"
        title={createMatchLine ? `Record giving for ${createMatchLine.receiptNo}` : 'Record giving'}
        description={
          createMatchLine
            ? `Creates a verified M-Pesa contribution for ${formatAmount(createMatchLine.amount, createMatchLine.currency)} on ${formatDate(createMatchLine.receivedOn)}.`
            : ''
        }
        error={drawerError}
        onClose={() => setCreateMatchLine(null)}
      >
        <form className="member-form" onSubmit={submitCreateMatch}>
          <div className="member-form-grid giving-form-grid">
            <label>Fund *
              <select required value={fund} onChange={(e) => setFund(e.target.value)}>
                {FUND_OPTIONS.map((item) => <option key={item} value={item}>{item}</option>)}
              </select>
            </label>
            <div className="ui-field">
              <span>Link church member (optional)</span>
              <MemberPicker
                options={memberOptions}
                value={memberId}
                onChange={(selectedId) => {
                  setMemberId(selectedId);
                  const found = memberOptions.find((m) => m.id === selectedId);
                  if (found) setDonorName(found.label);
                }}
                placeholder="Search member directory…"
              />
            </div>
            <label>Giver name
              <input maxLength={200} value={donorName} onChange={(e) => setDonorName(e.target.value)} />
            </label>
            <label className="giving-notes">Notes
              <input maxLength={1000} value={notes} onChange={(e) => setNotes(e.target.value)} />
            </label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setCreateMatchLine(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={busy}>{busy ? 'Matching…' : 'Record & match'}</button>
          </div>
        </form>
      </FormDrawer>
    </div>
  );
}
