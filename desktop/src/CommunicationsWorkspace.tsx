import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { Mail, MessageSquare, RefreshCw, Send } from 'lucide-react';
import {
  getCommunicationLogs,
  getCommunicationStatus,
  getOrgTree,
  sendCommunication,
  type CommunicationLog,
  type CommunicationStatus,
  type OrgUnitView,
} from './api';
import DataTable, { type DataColumn } from './components/DataTable';
import { ErrorPanel, PageHeader, StatusChip, useToast } from './components/ui';
import { formatDateTime, humanizeLabel } from './format';

export default function CommunicationsWorkspace({
  token,
  permissions,
}: {
  token: string;
  permissions: string[];
}) {
  const { pushToast } = useToast();
  const canSend = permissions.some((p) => p === 'ministries.write' || p === 'members.write' || p === 'users.manage');
  const canReadMinistries = permissions.includes('ministries.read');

  const [status, setStatus] = useState<CommunicationStatus | null>(null);
  const [logs, setLogs] = useState<CommunicationLog[]>([]);
  const [units, setUnits] = useState<OrgUnitView[]>([]);
  const [channel, setChannel] = useState<'EMAIL' | 'SMS'>('EMAIL');
  const [audience, setAudience] = useState<'ALL_MEMBERS' | 'MINISTRY' | 'CUSTOM'>('ALL_MEMBERS');
  const [orgUnitId, setOrgUnitId] = useState('');
  const [subject, setSubject] = useState('');
  const [body, setBody] = useState('');
  const [customText, setCustomText] = useState('');
  const [loading, setLoading] = useState(true);
  const [sending, setSending] = useState(false);
  const [error, setError] = useState('');
  const [refreshKey, setRefreshKey] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    Promise.all([
      getCommunicationStatus(token, controller.signal),
      getCommunicationLogs(token, controller.signal),
      canReadMinistries ? getOrgTree(token, controller.signal).then((t) => t.units).catch(() => []) : Promise.resolve([]),
    ])
      .then(([st, nextLogs, nextUnits]) => {
        setStatus(st);
        setLogs(nextLogs);
        setUnits(nextUnits);
        setOrgUnitId((cur) => cur || nextUnits[0]?.id || '');
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : 'Could not load communications.');
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canReadMinistries, refreshKey]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!canSend || sending) return;
    setSending(true);
    setError('');
    try {
      const customRecipients = audience === 'CUSTOM'
        ? customText.split(/[\n,;]+/).map((s) => s.trim()).filter(Boolean)
        : undefined;
      const result = await sendCommunication(token, {
        channel,
        audience,
        orgUnitId: audience === 'MINISTRY' ? orgUnitId : undefined,
        subject: channel === 'EMAIL' ? subject.trim() : undefined,
        body: body.trim(),
        customRecipients,
      });
      pushToast({ message: result.detail, tone: 'success' });
      setSubject('');
      setBody('');
      setCustomText('');
      setRefreshKey((k) => k + 1);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not send message.');
    } finally {
      setSending(false);
    }
  };

  const logColumns: DataColumn<CommunicationLog>[] = useMemo(() => [
    { key: 'createdAt', header: 'Sent', sortValue: (r) => r.createdAt, render: (r) => formatDateTime(r.createdAt) },
    {
      key: 'channel',
      header: 'Channel',
      sortValue: (r) => r.channel,
      render: (r) => <StatusChip label={r.channel} tone={r.channel === 'EMAIL' ? 'info' : 'coral'} />,
    },
    {
      key: 'subject',
      header: 'Message',
      render: (r) => (
        <>
          <strong>{r.subject || 'SMS Broadcast'}</strong>
          <span>{r.body.length > 90 ? `${r.body.slice(0, 90)}…` : r.body}</span>
        </>
      ),
    },
    { key: 'recipientCount', header: 'Recipients', numeric: true, align: 'right', render: (r) => r.recipientCount },
    { key: 'sentByName', header: 'Sent by', render: (r) => r.sentByName },
    { key: 'status', header: 'Status', render: (r) => <StatusChip label={humanizeLabel(r.status)} tone="success" /> },
  ], []);

  return (
    <section className="members-workspace surface ops-workspace">
      <PageHeader
        eyebrow="ACTIVITIES"
        title="Communications"
        description="Send church-wide or ministry announcements via SMTP Email and SMS."
        actions={
          <button type="button" className="secondary-button" onClick={() => setRefreshKey((k) => k + 1)} disabled={loading}>
            <RefreshCw size={14} /> Refresh
          </button>
        }
      />

      {status && (
        <div className="communications-status-row">
          <StatusChip
            label={status.smtpConfigured ? `SMTP ready (${status.fromAddress || 'configured'})` : 'SMTP not configured'}
            tone={status.smtpConfigured ? 'success' : 'warning'}
          />
          <StatusChip
            label={status.smsConfigured ? `SMS ready (${humanizeLabel(status.smsProvider)})` : 'SMS gateway not configured'}
            tone={status.smsConfigured ? 'success' : 'warning'}
          />
        </div>
      )}

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      {canSend && (
        <form className="member-form" onSubmit={submit}>
          <div className="member-form-heading">
            <div>
              <strong>Compose announcement</strong>
              <span>Emails send via SMTP; SMS sends via your configured gateway (Africa's Talking or Twilio).</span>
            </div>
            <div className="ops-tabs" role="tablist" aria-label="Communication channel">
              <button type="button" className={`ops-tab${channel === 'EMAIL' ? ' ops-tab-active' : ''}`} onClick={() => setChannel('EMAIL')}>
                <Mail size={14} /> Email (SMTP)
              </button>
              <button type="button" className={`ops-tab${channel === 'SMS' ? ' ops-tab-active' : ''}`} onClick={() => setChannel('SMS')}>
                <MessageSquare size={14} /> SMS
              </button>
            </div>
          </div>

          <div className="member-form-grid ops-form-grid">
            <label>Audience *
              <select value={audience} onChange={(e) => setAudience(e.target.value as typeof audience)}>
                <option value="ALL_MEMBERS">All active church members</option>
                {units.length > 0 && <option value="MINISTRY">Specific ministry / structure unit</option>}
                <option value="CUSTOM">Custom {channel === 'EMAIL' ? 'email addresses' : 'phone numbers'}</option>
              </select>
            </label>

            {audience === 'MINISTRY' && (
              <label>Ministry / Unit *
                <select value={orgUnitId} onChange={(e) => setOrgUnitId(e.target.value)}>
                  {units.map((u) => <option key={u.id} value={u.id}>{u.name}</option>)}
                </select>
              </label>
            )}

            {channel === 'EMAIL' && (
              <label className="ops-wide-field">Subject *
                <input required maxLength={200} value={subject} onChange={(e) => setSubject(e.target.value)} placeholder="e.g. Sabbath Divine Service & Fellowship" />
              </label>
            )}

            {audience === 'CUSTOM' && (
              <label className="ops-wide-field">
                {channel === 'EMAIL' ? 'Email addresses (comma or newline separated) *' : 'Phone numbers (comma or newline separated) *'}
                <textarea rows={2} required value={customText} onChange={(e) => setCustomText(e.target.value)} placeholder={channel === 'EMAIL' ? 'member@example.org, elder@example.org' : '0712345678, +254712345679'} />
              </label>
            )}

            <label className="ops-wide-field">Message *
              <textarea rows={4} required maxLength={4000} value={body} onChange={(e) => setBody(e.target.value)} placeholder="Write your message here…" />
            </label>
          </div>

          <div className="member-form-actions">
            <button type="submit" className="primary-button" disabled={sending || !body.trim()}>
              <Send size={14} /> {sending ? 'Sending…' : channel === 'EMAIL' ? 'Send emails' : 'Send SMS'}
            </button>
          </div>
        </form>
      )}

      <DataTable
        rows={logs}
        columns={logColumns}
        rowKey={(r) => r.id}
        loading={loading}
        emptyIcon={<Mail size={22} />}
        emptyTitle="No messages sent yet"
        emptyMessage="Sent emails and SMS broadcasts will appear here."
        minWidth={640}
      />
    </section>
  );
}
