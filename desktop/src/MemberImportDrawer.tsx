import { useEffect, useMemo, useState, type ChangeEvent } from 'react';
import {
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  Download,
  FileSpreadsheet,
  RotateCcw,
  Upload,
} from 'lucide-react';
import {
  commitMemberImport,
  getMemberImportBatches,
  parseMemberImport,
  previewMemberImport,
  undoMemberImportBatch,
  type ImportBatchSummary,
  type ImportPreviewResponse,
  type ImportPreviewRow,
  type ParsedImportSheet,
} from './api';
import DataTable, { type DataColumn } from './components/DataTable';
import { ConfirmDialog, FormDrawer, StatusChip, useToast } from './components/ui';
import { formatDate, formatDateTime } from './format';

const FIELD_DEFINITIONS: Array<{ key: string; label: string; hint: string }> = [
  { key: 'firstName', label: 'First name', hint: 'Required unless Full name is mapped' },
  { key: 'lastName', label: 'Last name', hint: 'Required unless Full name is mapped' },
  { key: 'fullName', label: 'Full name (auto-split)', hint: 'Splits into first, middle and last name' },
  { key: 'middleName', label: 'Middle name', hint: 'Optional' },
  { key: 'preferredName', label: 'Preferred name', hint: 'Optional' },
  { key: 'phone', label: 'Phone number', hint: 'Used with name for duplicate detection' },
  { key: 'email', label: 'Email address', hint: 'Optional' },
  { key: 'address', label: 'Address / residence', hint: 'Optional' },
  { key: 'membershipNumber', label: 'Membership no.', hint: 'Must be unique if provided' },
  { key: 'membershipDate', label: 'Membership date', hint: 'YYYY-MM-DD or DD/MM/YYYY' },
  { key: 'baptismStatus', label: 'Baptism status', hint: 'Baptized, Not baptized, or Unconfirmed' },
  { key: 'baptismDate', label: 'Baptism date', hint: 'Optional' },
];

export default function MemberImportDrawer({
  open,
  token,
  onClose,
  onImported,
}: {
  open: boolean;
  token: string;
  onClose: () => void;
  onImported: () => void;
}) {
  const { pushToast } = useToast();
  const [step, setStep] = useState<'upload' | 'map' | 'preview'>('upload');
  const [parsed, setParsed] = useState<ParsedImportSheet | null>(null);
  const [columnMapping, setColumnMapping] = useState<Record<string, number>>({});
  const [preview, setPreview] = useState<ImportPreviewResponse | null>(null);
  const [skipDuplicates, setSkipDuplicates] = useState(true);
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'VALID' | 'DUPLICATE' | 'ERROR'>('ALL');
  const [batches, setBatches] = useState<ImportBatchSummary[]>([]);
  const [undoTarget, setUndoTarget] = useState<ImportBatchSummary | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!open) return;
    setError('');
    const controller = new AbortController();
    getMemberImportBatches(token, controller.signal)
      .then(setBatches)
      .catch(() => { /* ignore non-fatal batch history load */ });
    return () => controller.abort();
  }, [open, token]);

  const resetWizard = () => {
    setStep('upload');
    setParsed(null);
    setColumnMapping({});
    setPreview(null);
    setStatusFilter('ALL');
    setError('');
  };

  const handleClose = () => {
    resetWizard();
    onClose();
  };

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;
    setBusy(true);
    setError('');
    try {
      const sheet = await parseMemberImport(token, file);
      setParsed(sheet);
      setColumnMapping(sheet.suggestedMapping ?? {});
      setPreview(null);
      setStep('map');
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not read spreadsheet.');
    } finally {
      setBusy(false);
    }
  };

  const runPreview = async () => {
    if (!parsed) return;
    const hasNameMapping = columnMapping.fullName !== undefined
      || (columnMapping.firstName !== undefined && columnMapping.lastName !== undefined);
    if (!hasNameMapping) {
      setError('Map either Full name or both First name and Last name before previewing.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const result = await previewMemberImport(token, columnMapping, parsed.rows);
      setPreview(result);
      setStatusFilter('ALL');
      setStep('preview');
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not validate import rows.');
    } finally {
      setBusy(false);
    }
  };

  const readyToImportCount = useMemo(() => {
    if (!preview) return 0;
    return skipDuplicates ? preview.validCount : preview.validCount + preview.duplicateCount;
  }, [preview, skipDuplicates]);

  const filteredPreviewRows = useMemo(() => {
    if (!preview) return [];
    if (statusFilter === 'ALL') return preview.rows;
    return preview.rows.filter((row) => row.status === statusFilter);
  }, [preview, statusFilter]);

  const handleCommit = async () => {
    if (!parsed || readyToImportCount === 0) return;
    setBusy(true);
    setError('');
    try {
      const result = await commitMemberImport(token, {
        filename: parsed.filename,
        skipDuplicates,
        columnMapping,
        rows: parsed.rows,
      });
      onImported();
      handleClose();
      pushToast({
        message: `Imported ${result.importedCount} member${result.importedCount === 1 ? '' : 's'} from ${result.filename}.${
          result.skippedDuplicates > 0 ? ` ${result.skippedDuplicates} duplicate(s) skipped.` : ''
        }`,
        tone: 'success',
        onUndo: () => {
          void undoMemberImportBatch(token, result.batchId)
            .then((undone) => {
              onImported();
              pushToast({ message: `Undid import batch (${undone.removedCount} member records removed).`, tone: 'info' });
            })
            .catch((undoFailure: unknown) => {
              pushToast({
                message: undoFailure instanceof Error ? undoFailure.message : 'Could not undo this import batch.',
                tone: 'error',
              });
            });
        },
      });
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not import member records.');
    } finally {
      setBusy(false);
    }
  };

  const confirmUndoBatch = async () => {
    if (!undoTarget) return;
    setBusy(true);
    setError('');
    try {
      const undone = await undoMemberImportBatch(token, undoTarget.id);
      setUndoTarget(null);
      const updated = await getMemberImportBatches(token);
      setBatches(updated);
      onImported();
      pushToast({ message: `Undid import batch (${undone.removedCount} member records removed).`, tone: 'info' });
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not undo this import batch.');
      setUndoTarget(null);
    } finally {
      setBusy(false);
    }
  };

  const downloadSampleCsv = () => {
    const csv = [
      'First Name,Middle Name,Last Name,Phone,Email,Address,Membership No,Membership Date,Baptism Status,Baptism Date',
      'Grace,Wanjiku,Mwangi,0712345678,grace@example.org,Nairobi,TUM-001,2024-02-10,Baptized,2020-08-15',
    ].join('\r\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'members-import-template.csv';
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const downloadErrorReport = () => {
    if (!preview) return;
    const issues = preview.rows.filter((r) => r.status !== 'VALID');
    if (issues.length === 0) return;
    const escape = (val: string) => `"${val.replace(/"/g, '""')}"`;
    const lines = [
      'Row,Status,Name,Phone,Membership No,Reason',
      ...issues.map((row) => [
        String(row.rowNumber),
        row.status,
        escape([row.firstName, row.middleName, row.lastName].filter(Boolean).join(' ')),
        escape(row.phone ?? ''),
        escape(row.membershipNumber ?? ''),
        escape(row.message),
      ].join(',')),
    ];
    const blob = new Blob([lines.join('\r\n')], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'member-import-issues.csv';
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const previewColumns: DataColumn<ImportPreviewRow>[] = useMemo(() => [
    { key: 'rowNumber', header: 'Row', numeric: true, align: 'right', sortValue: (r) => r.rowNumber, render: (r) => r.rowNumber },
    {
      key: 'name',
      header: 'Member & contact',
      sortValue: (r) => `${r.lastName} ${r.firstName}`,
      render: (r) => (
        <>
          <strong>{[r.firstName, r.middleName, r.lastName].filter(Boolean).join(' ') || 'Unnamed'}</strong>
          <span>{[r.phone, r.email].filter(Boolean).join(' · ') || 'No phone or email'}</span>
        </>
      ),
    },
    {
      key: 'membership',
      header: 'Membership',
      sortValue: (r) => r.membershipNumber ?? '',
      render: (r) => (
        <>
          <strong>{r.membershipNumber || 'Not assigned'}</strong>
          <span>{r.membershipDate ? `Joined ${formatDate(r.membershipDate)}` : r.baptismStatus === 'BAPTIZED' ? 'Baptized' : 'Unconfirmed'}</span>
        </>
      ),
    },
    {
      key: 'status',
      header: 'Check',
      sortValue: (r) => r.status,
      render: (r) => (
        <StatusChip
          label={r.status === 'VALID' ? 'Ready' : r.status === 'DUPLICATE' ? 'Duplicate' : 'Error'}
          tone={r.status === 'VALID' ? 'success' : r.status === 'DUPLICATE' ? 'warning' : 'danger'}
        />
      ),
    },
    {
      key: 'message',
      header: 'Details',
      sortValue: (r) => r.message,
      render: (r) => <span className={r.status === 'ERROR' ? 'import-issue-text' : undefined}>{r.message}</span>,
    },
  ], []);

  return (
    <>
      <FormDrawer
        open={open}
        wide
        eyebrow="MEMBER IMPORT"
        title={step === 'upload' ? 'Import members from CSV or Excel' : step === 'map' ? 'Match spreadsheet columns' : 'Preview & confirm import'}
        description="Upload a .csv, .xlsx, or .xls roster, map columns, review duplicates by name and phone, and undo an entire batch if needed."
        error={error}
        onClose={handleClose}
      >
        <div className="import-steps" role="tablist" aria-label="Import progress">
          <span className={`import-step${step === 'upload' ? ' import-step-active' : ' import-step-done'}`}>1. Upload file</span>
          <span className={`import-step${step === 'map' ? ' import-step-active' : step === 'preview' ? ' import-step-done' : ''}`}>2. Map columns</span>
          <span className={`import-step${step === 'preview' ? ' import-step-active' : ''}`}>3. Preview &amp; import</span>
        </div>

        {step === 'upload' && (
          <div className="import-stage">
            <label className="import-dropzone">
              <Upload size={24} />
              <strong>{busy ? 'Reading spreadsheet…' : 'Choose a CSV or Excel file (.csv, .xlsx, .xls)'}</strong>
              <span>Up to 2,000 members per batch, 5 MB maximum.</span>
              <input type="file" accept=".csv,.xlsx,.xls,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/vnd.ms-excel" hidden disabled={busy} onChange={handleFileChange} />
            </label>

            <div className="import-helper-row">
              <span>Need a clean starting format?</span>
              <button type="button" className="secondary-button" onClick={downloadSampleCsv}>
                <Download size={14} /> Download CSV template
              </button>
            </div>

            {batches.length > 0 && (
              <div className="import-batches">
                <h3>Recent imports</h3>
                <div className="import-batch-list">
                  {batches.slice(0, 6).map((batch) => (
                    <div key={batch.id} className="import-batch-row">
                      <div className="import-batch-copy">
                        <strong><FileSpreadsheet size={14} /> {batch.filename}</strong>
                        <span>{batch.importedCount} imported · {batch.skippedCount} skipped · {formatDateTime(batch.createdAt)}</span>
                      </div>
                      <div className="import-batch-actions">
                        <StatusChip label={batch.status === 'COMPLETED' ? 'Completed' : 'Undone'} tone={batch.status === 'COMPLETED' ? 'success' : 'neutral'} />
                        {batch.status === 'COMPLETED' && (
                          <button type="button" className="secondary-button" disabled={busy} onClick={() => setUndoTarget(batch)}>
                            <RotateCcw size={13} /> Undo batch
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}

        {step === 'map' && parsed && (
          <div className="import-stage">
            <p className="import-file-summary">
              Loaded <strong>{parsed.filename}</strong> · {parsed.rows.length} row{parsed.rows.length === 1 ? '' : 's'} detected across {parsed.headers.length} column{parsed.headers.length === 1 ? '' : 's'}.
            </p>

            <div className="import-mapping-grid">
              {FIELD_DEFINITIONS.map((field) => (
                <label key={field.key} className="import-mapping-field">
                  <span>{field.label}</span>
                  <select
                    value={columnMapping[field.key] ?? ''}
                    onChange={(event) => {
                      const next = { ...columnMapping };
                      if (event.target.value === '') {
                        delete next[field.key];
                      } else {
                        next[field.key] = Number(event.target.value);
                      }
                      setColumnMapping(next);
                    }}
                  >
                    <option value="">Not in file</option>
                    {parsed.headers.map((header, index) => (
                      <option key={`${header}-${index}`} value={index}>
                        {header}{parsed.rows[0]?.[index] ? ` (e.g. "${parsed.rows[0][index].slice(0, 24)}")` : ''}
                      </option>
                    ))}
                  </select>
                  <small>{field.hint}</small>
                </label>
              ))}
            </div>

            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={resetWizard} disabled={busy}>
                <ArrowLeft size={14} /> Choose another file
              </button>
              <button type="button" className="primary-button" onClick={() => void runPreview()} disabled={busy}>
                {busy ? 'Checking rows…' : 'Preview & check duplicates'}
              </button>
            </div>
          </div>
        )}

        {step === 'preview' && preview && parsed && (
          <div className="import-stage">
            <div className="import-summary-strip">
              <button type="button" className={`import-filter-pill${statusFilter === 'ALL' ? ' active' : ''}`} onClick={() => setStatusFilter('ALL')}>
                All rows ({preview.totalRows})
              </button>
              <button type="button" className={`import-filter-pill import-pill-good${statusFilter === 'VALID' ? ' active' : ''}`} onClick={() => setStatusFilter('VALID')}>
                <CheckCircle2 size={14} /> Ready ({preview.validCount})
              </button>
              <button type="button" className={`import-filter-pill import-pill-warn${statusFilter === 'DUPLICATE' ? ' active' : ''}`} onClick={() => setStatusFilter('DUPLICATE')}>
                <AlertTriangle size={14} /> Duplicates ({preview.duplicateCount})
              </button>
              <button type="button" className={`import-filter-pill import-pill-bad${statusFilter === 'ERROR' ? ' active' : ''}`} onClick={() => setStatusFilter('ERROR')}>
                Errors ({preview.errorCount})
              </button>
              {(preview.errorCount > 0 || preview.duplicateCount > 0) && (
                <button type="button" className="secondary-button" onClick={downloadErrorReport}>
                  <Download size={14} /> Error report CSV
                </button>
              )}
            </div>

            {preview.duplicateCount > 0 && (
              <label className="import-duplicate-toggle">
                <input type="checkbox" checked={skipDuplicates} onChange={(event) => setSkipDuplicates(event.target.checked)} />
                <span>Skip rows matching an existing member by name + phone ({preview.duplicateCount} detected)</span>
              </label>
            )}

            <DataTable
              rows={filteredPreviewRows}
              columns={previewColumns}
              rowKey={(row) => String(row.rowNumber)}
              emptyIcon={<FileSpreadsheet size={22} />}
              emptyTitle="No matching rows"
              emptyMessage="Adjust the filter above to view other rows in this file."
            />

            <div className="member-form-actions">
              <button type="button" className="secondary-button" onClick={() => setStep('map')} disabled={busy}>
                <ArrowLeft size={14} /> Adjust mapping
              </button>
              <button type="button" className="primary-button" onClick={() => void handleCommit()} disabled={busy || readyToImportCount === 0}>
                {busy ? 'Importing…' : `Import ${readyToImportCount} member${readyToImportCount === 1 ? '' : 's'}`}
              </button>
            </div>
          </div>
        )}
      </FormDrawer>

      <ConfirmDialog
        open={undoTarget !== null}
        eyebrow="UNDO IMPORT"
        title="Undo entire import batch"
        message={
          undoTarget
            ? `Remove the ${undoTarget.importedCount} member records imported from "${undoTarget.filename}"? This succeeds only if those members do not yet have attendance, ministry, or document records.`
            : ''
        }
        confirmLabel="Undo import"
        tone="danger"
        busy={busy}
        error={error}
        onCancel={() => setUndoTarget(null)}
        onConfirm={() => void confirmUndoBatch()}
      />
    </>
  );
}
