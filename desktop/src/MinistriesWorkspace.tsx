import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  AlertTriangle,
  ArrowRightLeft,
  Check,
  Copy,
  Crown,
  Download,
  ExternalLink,
  FileText,
  FolderTree,
  MessageSquare,
  Pencil,
  Plus,
  RefreshCw,
  ShieldCheck,
  Sparkles,
  Trash2,
  Upload,
  UserPlus,
  UsersRound,
} from 'lucide-react';
import {
  addMinistryMember,
  applyOrgStarterTemplate,
  approveOrgNomination,
  archiveDocument,
  archiveOrgUnit,
  createOrgAssignment,
  createOrgPosition,
  createOrgUnit,
  downloadDocument,
  getDocuments,
  getMembers,
  getMinistryDirectory,
  getMinistryMembers,
  getOrgTree,
  handoverOrgAssignment,
  removeMinistryMember,
  updateMinistryMember,
  updateOrgUnit,
  uploadDocument,
  type DocumentRecord,
  type Member,
  type MinistryMemberRecord,
  type OperationsPerson,
  type OrgAssignmentView,
  type OrgPositionView,
  type OrgTreeResponse,
  type OrgUnitType,
  type OrgUnitView,
} from './api';
import DataTable, { type DataColumn, type RowAction } from './components/DataTable';
import { ConfirmDialog, ErrorPanel, FormDrawer, MemberPicker, PageHeader, StatusChip, useToast } from './components/ui';
import { DOCUMENT_CATEGORIES, formatDate, formatDateTime, humanizeLabel, todayLocal } from './format';

const UNIT_TYPES: Array<{ value: OrgUnitType; label: string }> = [
  { value: 'CHURCH', label: 'Church' },
  { value: 'BOARD', label: 'Church Board' },
  { value: 'DEPARTMENT', label: 'Department' },
  { value: 'MINISTRY', label: 'Ministry' },
  { value: 'TEAM', label: 'Team' },
];

const COLOR_OPTIONS: Array<{ value: OrgUnitView['colorToken']; label: string }> = [
  { value: 'coral', label: 'Coral (Ministry)' },
  { value: 'violet', label: 'Violet (Leadership / Music)' },
  { value: 'teal', label: 'Teal (Administration)' },
  { value: 'amber', label: 'Amber (Youth / Outreach)' },
];

function buildOrderedUnits(units: OrgUnitView[]): Array<{ unit: OrgUnitView; depth: number }> {
  const byParent = new Map<string | null, OrgUnitView[]>();
  const validIds = new Set(units.map((u) => u.id));
  for (const unit of units) {
    const parent = unit.parentId && validIds.has(unit.parentId) ? unit.parentId : null;
    const list = byParent.get(parent) ?? [];
    list.push(unit);
    byParent.set(parent, list);
  }
  const result: Array<{ unit: OrgUnitView; depth: number }> = [];
  const visit = (parentId: string | null, depth: number) => {
    for (const unit of byParent.get(parentId) ?? []) {
      result.push({ unit, depth });
      visit(unit.id, depth + 1);
    }
  };
  visit(null, 0);
  return result;
}

export default function MinistriesWorkspace({ token, permissions }: { token: string; permissions: string[] }) {
  const { pushToast } = useToast();
  const canRead = permissions.includes('ministries.read');
  const canWrite = permissions.includes('ministries.write');

  const [tab, setTab] = useState<'structure' | 'leadership' | 'roster' | 'reports'>('structure');
  const [tree, setTree] = useState<OrgTreeResponse | null>(null);
  const [directory, setDirectory] = useState<OperationsPerson[]>([]);
  const [selectedUnitId, setSelectedUnitId] = useState('');
  const [roster, setRoster] = useState<MinistryMemberRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const [messageDrawerOpen, setMessageDrawerOpen] = useState(false);
  const [messageText, setMessageText] = useState('');
  const [messageConfirmed, setMessageConfirmed] = useState(false);
  const [memberContacts, setMemberContacts] = useState<Member[]>([]);
  const [docsUnit, setDocsUnit] = useState<OrgUnitView | null>(null);
  const [unitDocs, setUnitDocs] = useState<DocumentRecord[]>([]);
  const [docsLoading, setDocsLoading] = useState(false);
  const [docTitle, setDocTitle] = useState('');
  const [docCategory, setDocCategory] = useState('GOVERNANCE');
  const [docFile, setDocFile] = useState<File | null>(null);
  const [rosterSearch, setRosterSearch] = useState('');
  const [quickAddSearch, setQuickAddSearch] = useState('');
  const canReadDocs = permissions.includes('documents.read');
  const canWriteDocs = permissions.includes('documents.write');

  const [unitDrawerOpen, setUnitDrawerOpen] = useState(false);
  const [editingUnit, setEditingUnit] = useState<OrgUnitView | null>(null);
  const [archiveTarget, setArchiveTarget] = useState<OrgUnitView | null>(null);

  const [positionUnitId, setPositionUnitId] = useState('');
  const [positionDrawerOpen, setPositionDrawerOpen] = useState(false);

  const [assignmentDrawerOpen, setAssignmentDrawerOpen] = useState(false);
  const [assignPositionId, setAssignPositionId] = useState('');
  const [assignPersonId, setAssignPersonId] = useState('');
  const [assignNominated, setAssignNominated] = useState(false);
  const [assignStart, setAssignStart] = useState(todayLocal());
  const [assignEnd, setAssignEnd] = useState('');

  const [handoverTarget, setHandoverTarget] = useState<OrgAssignmentView | null>(null);
  const [handoverNotes, setHandoverNotes] = useState('');
  const [successorPersonId, setSuccessorPersonId] = useState('');
  const [successorStart, setSuccessorStart] = useState(todayLocal());
  const [successorEnd, setSuccessorEnd] = useState('');

  const [rosterDrawerOpen, setRosterDrawerOpen] = useState(false);
  const [rosterPersonId, setRosterPersonId] = useState('');
  const [editingRoster, setEditingRoster] = useState<MinistryMemberRecord | null>(null);
  const [removeMemberTarget, setRemoveMemberTarget] = useState<MinistryMemberRecord | null>(null);

  useEffect(() => {
    if (!canRead) {
      setTree(null);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    Promise.all([
      getOrgTree(token, controller.signal),
      getMinistryDirectory(token, controller.signal),
    ])
      .then(([orgTree, people]) => {
        setTree(orgTree);
        setDirectory(people);
        setSelectedUnitId((curr) => (curr && orgTree.units.some((u) => u.id === curr) ? curr : orgTree.units[0]?.id ?? ''));
        setError('');
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) {
          setError(failure instanceof Error ? failure.message : 'Could not load ministry structure.');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [token, canRead, refreshKey]);

  useEffect(() => {
    if (!canRead || !selectedUnitId) {
      setRoster([]);
      return;
    }
    const controller = new AbortController();
    getMinistryMembers(token, selectedUnitId, controller.signal)
      .then(setRoster)
      .catch(() => { /* fallback handled by main error */ });
    return () => controller.abort();
  }, [token, canRead, selectedUnitId, refreshKey]);

  const writableSet = useMemo(() => new Set(tree?.writableUnitIds ?? []), [tree]);
  const orderedUnits = useMemo(() => buildOrderedUnits(tree?.units ?? []), [tree?.units]);
  const memberOptions = useMemo(() => directory.map((p) => ({ id: p.id, label: p.name })), [directory]);

  const positionsByUnit = useMemo(() => {
    const map = new Map<string, OrgPositionView[]>();
    for (const pos of tree?.positions ?? []) {
      const list = map.get(pos.orgUnitId) ?? [];
      list.push(pos);
      map.set(pos.orgUnitId, list);
    }
    return map;
  }, [tree?.positions]);

  const canEditUnit = (unitId: string) => canWrite && writableSet.has(unitId);

  const applyStarter = async () => {
    setSaving(true);
    setError('');
    try {
      const res = await applyOrgStarterTemplate(token);
      pushToast({
        message: `SDA starter structure applied (${res.unitsCreated} units, ${res.positionsCreated} positions created).`,
        tone: 'success',
      });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setError(failure instanceof Error ? failure.message : 'Could not apply SDA starter template.');
    } finally {
      setSaving(false);
    }
  };

  const submitUnit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    const payload = {
      name: String(form.get('name') ?? '').trim(),
      unitType: String(form.get('unitType') ?? 'MINISTRY') as OrgUnitType,
      parentId: String(form.get('parentId') ?? '').trim() || undefined,
      description: String(form.get('description') ?? '').trim() || undefined,
      colorToken: String(form.get('colorToken') ?? 'coral'),
    };
    try {
      if (editingUnit) {
        await updateOrgUnit(token, editingUnit.id, payload);
        pushToast({ message: 'Unit updated.', tone: 'success' });
      } else {
        await createOrgUnit(token, payload);
        pushToast({ message: 'Organizational unit created.', tone: 'success' });
      }
      setUnitDrawerOpen(false);
      setEditingUnit(null);
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not save unit.');
    } finally {
      setSaving(false);
    }
  };

  const confirmArchiveUnit = async () => {
    if (!archiveTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await archiveOrgUnit(token, archiveTarget.id);
      setArchiveTarget(null);
      pushToast({ message: 'Organizational unit archived.', tone: 'info' });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not archive unit.');
    } finally {
      setSaving(false);
    }
  };

  const submitPosition = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setDrawerError('');
    try {
      await createOrgPosition(token, {
        orgUnitId: positionUnitId,
        title: String(form.get('title') ?? '').trim(),
        isLeader: form.get('isLeader') === 'on',
        nominatingRequired: form.get('nominatingRequired') === 'on',
        termMonths: Number(form.get('termMonths') || 12),
      });
      setPositionDrawerOpen(false);
      pushToast({ message: 'Position added.', tone: 'success' });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not create position.');
    } finally {
      setSaving(false);
    }
  };

  const submitAssignment = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setDrawerError('');
    try {
      const res = await createOrgAssignment(token, {
        positionId: assignPositionId,
        personId: assignPersonId,
        termStart: assignStart,
        termEnd: assignEnd || undefined,
        nominated: assignNominated,
      });
      setAssignmentDrawerOpen(false);
      pushToast({
        message: res.multiRoleWarning
          ? `${assignNominated ? 'Nomination' : 'Term'} saved. ${res.multiRoleWarning}`
          : `${assignNominated ? 'Nomination recorded' : 'Leadership term activated'}.`,
        tone: res.multiRoleWarning ? 'warning' : 'success',
      });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not save leadership assignment.');
    } finally {
      setSaving(false);
    }
  };

  const submitHandover = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!handoverTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      const res = await handoverOrgAssignment(token, handoverTarget.id, {
        handoverNotes: handoverNotes.trim() || undefined,
        successorPersonId: successorPersonId || undefined,
        successorTermStart: successorPersonId ? successorStart : undefined,
        successorTermEnd: successorPersonId && successorEnd ? successorEnd : undefined,
      });
      setHandoverTarget(null);
      pushToast({
        message: res.multiRoleWarning
          ? `Handover completed. ${res.multiRoleWarning}`
          : res.successorAssignment
            ? 'Handover completed and successor term started.'
            : 'Role handed over and marked complete.',
        tone: res.multiRoleWarning ? 'warning' : 'success',
      });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not complete handover.');
    } finally {
      setSaving(false);
    }
  };

  const submitRosterMember = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!selectedUnitId) return;
    const form = new FormData(event.currentTarget);
    const role = String(form.get('role') ?? '').trim();
    const joinedAt = String(form.get('joinedAt') ?? todayLocal());
    setSaving(true);
    setDrawerError('');
    try {
      if (editingRoster) {
        await updateMinistryMember(token, selectedUnitId, editingRoster.personId, {
          role,
          joinedAt,
        });
        pushToast({ message: 'Roster member updated.', tone: 'success' });
      } else {
        await addMinistryMember(token, selectedUnitId, {
          personId: rosterPersonId,
          role,
          joinedAt,
        });
        pushToast({ message: 'Member added to roster.', tone: 'success' });
      }
      setRosterDrawerOpen(false);
      setEditingRoster(null);
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not save roster member.');
    } finally {
      setSaving(false);
    }
  };

  const confirmRemoveRoster = async () => {
    if (!removeMemberTarget || !selectedUnitId) return;
    setSaving(true);
    setDrawerError('');
    try {
      await removeMinistryMember(token, selectedUnitId, removeMemberTarget.personId);
      setRemoveMemberTarget(null);
      pushToast({ message: 'Member removed from unit roster.', tone: 'info' });
      setRefreshKey((k) => k + 1);
    } catch (failure: unknown) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not remove member.');
    } finally {
      setSaving(false);
    }
  };

  const exportLeadershipCsv = () => {
    if (!tree) return;
    const escape = (v: string) => `"${v.replaceAll('"', '""')}"`;
    const rows = [
      'Unit,Type,Members,Vacant Positions,Active Leaders',
      ...tree.units.map((u) => {
        const activeCount = tree.assignments.filter((a) => a.orgUnitId === u.id && a.status === 'ACTIVE').length;
        return [escape(u.name), u.unitType, String(u.memberCount), String(u.vacantPositionCount), String(activeCount)].join(',');
      }),
    ];
    const blob = new Blob([`\uFEFF${rows.join('\r\n')}`], { type: 'text/csv;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'ministries-structure-report.csv';
    link.click();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const leadershipColumns: DataColumn<OrgAssignmentView>[] = useMemo(() => [
    {
      key: 'personName',
      header: 'Leader / Member',
      sortValue: (r) => r.personName,
      render: (r) => (
        <>
          <strong>{r.personName}</strong>
          <span>{r.unitName} · {r.positionTitle}</span>
        </>
      ),
    },
    {
      key: 'term',
      header: 'Term',
      sortValue: (r) => r.termStart,
      render: (r) => (
        <>
          <strong>{formatDate(r.termStart)}</strong>
          <span>{r.termEnd ? `Ends ${formatDate(r.termEnd)}` : 'Open term'}</span>
        </>
      ),
    },
    {
      key: 'status',
      header: 'Status & alerts',
      sortValue: (r) => r.status,
      render: (r) => (
        <div className="org-chip-row">
          <StatusChip
            label={humanizeLabel(r.status)}
            tone={r.status === 'ACTIVE' ? 'success' : r.status === 'NOMINATED' ? 'info' : 'neutral'}
          />
          {r.expiring14 && <StatusChip label="Expiring <=14d" tone="danger" />}
          {r.expiring60 && <StatusChip label="Expiring <=60d" tone="warning" />}
          {r.graduatingSoon && <StatusChip label="Graduating soon" tone="warning" />}
          {r.multiRole && <StatusChip label={`${r.activeRoleCount} active roles`} tone="violet" />}
        </div>
      ),
    },
  ], []);

  const leadershipActions: RowAction<OrgAssignmentView>[] = useMemo(() => [
    {
      label: 'Confirm nomination',
      icon: <Check size={14} />,
      hidden: (r) => !canEditUnit(r.orgUnitId) || r.status !== 'NOMINATED',
      onClick: (r) => {
        void approveOrgNomination(token, r.id)
          .then(() => { pushToast({ message: `${r.personName} confirmed as ${r.positionTitle}.`, tone: 'success' }); setRefreshKey((k) => k + 1); })
          .catch((failure: unknown) => setError(failure instanceof Error ? failure.message : 'Could not confirm nomination.'));
      },
    },
    {
      label: 'Handover role',
      icon: <ArrowRightLeft size={14} />,
      hidden: (r) => !canEditUnit(r.orgUnitId) || r.status !== 'ACTIVE',
      onClick: (r) => {
        setHandoverTarget(r);
        setHandoverNotes('');
        setSuccessorPersonId('');
        setSuccessorStart(todayLocal());
        setSuccessorEnd('');
        setDrawerError('');
      },
    },
  ], [token, writableSet, canWrite]);

  const openUnitDocs = (unit: OrgUnitView) => {
    setDocsUnit(unit);
    setDocTitle('');
    setDocCategory('GOVERNANCE');
    setDocFile(null);
    setDrawerError('');
    if (!canReadDocs) {
      setUnitDocs([]);
      return;
    }
    setDocsLoading(true);
    void getDocuments(token, { ministryId: unit.id })
      .then(setUnitDocs)
      .catch((failure: unknown) => setDrawerError(failure instanceof Error ? failure.message : 'Could not load documents.'))
      .finally(() => setDocsLoading(false));
  };

  const submitUnitDoc = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!docsUnit || !docFile) return;
    setSaving(true);
    setDrawerError('');
    try {
      const created = await uploadDocument(token, docTitle.trim(), docCategory, docFile, { ministryId: docsUnit.id });
      setUnitDocs((prev) => [created, ...prev]);
      setDocTitle('');
      setDocFile(null);
      pushToast({ message: `Uploaded "${created.title}" to ${docsUnit.name}.`, tone: 'success' });
    } catch (failure) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not upload document.');
    } finally {
      setSaving(false);
    }
  };

  const openUnitMessage = (unitId: string) => {
    setSelectedUnitId(unitId);
    setMessageText('');
    setMessageConfirmed(false);
    setMessageDrawerOpen(true);
    if (permissions.includes('members.read') && memberContacts.length === 0) {
      void getMembers(token, '').then(setMemberContacts).catch(() => {});
    }
  };

  const quickAddMember = async (personId: string) => {
    if (!selectedUnitId || saving) return;
    setSaving(true);
    setDrawerError('');
    try {
      await addMinistryMember(token, selectedUnitId, { personId, role: 'Member', joinedAt: todayLocal() });
      const updated = await getMinistryMembers(token, selectedUnitId);
      setRoster(updated);
      pushToast({ message: 'Member added to unit roster.', tone: 'success' });
      setRefreshKey((k) => k + 1);
    } catch (failure) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not add member to roster.');
    } finally {
      setSaving(false);
    }
  };

  const rosterPersonIds = useMemo(() => new Set(roster.map((r) => r.personId)), [roster]);

  const filteredRoster = useMemo(() => {
    const q = rosterSearch.trim().toLowerCase();
    if (!q) return roster;
    return roster.filter((r) => r.personName.toLowerCase().includes(q) || r.role.toLowerCase().includes(q));
  }, [roster, rosterSearch]);

  const quickAddCandidates = useMemo(() => {
    const q = quickAddSearch.trim().toLowerCase();
    const list = q ? directory.filter((p) => p.name.toLowerCase().includes(q)) : directory;
    return list.slice(0, 25);
  }, [directory, quickAddSearch]);

  const rosterColumns: DataColumn<MinistryMemberRecord>[] = useMemo(() => [
    { key: 'personName', header: 'Member', sortValue: (r) => r.personName, render: (r) => <strong>{r.personName}</strong> },
    { key: 'role', header: 'Role', sortValue: (r) => r.role, render: (r) => r.role },
    { key: 'joinedAt', header: 'Joined', sortValue: (r) => r.joinedAt, render: (r) => formatDate(r.joinedAt) },
  ], []);

  const rosterActions: RowAction<MinistryMemberRecord>[] = useMemo(() => (
    canEditUnit(selectedUnitId)
      ? [
          {
            label: 'Edit role',
            icon: <Pencil size={14} />,
            onClick: (r) => { setEditingRoster(r); setDrawerError(''); setRosterDrawerOpen(true); },
          },
          {
            label: 'Remove from roster',
            icon: <Trash2 size={14} />,
            danger: true,
            onClick: (r) => { setDrawerError(''); setRemoveMemberTarget(r); },
          },
        ]
      : []
  ), [selectedUnitId, writableSet, canWrite]);

  return (
    <section className="members-workspace surface ops-workspace">
      <PageHeader
        eyebrow="ACTIVITIES"
        title="Ministries & Structure"
        description="Church organizational tree, leadership terms, nominating, handovers, and unit rosters."
        actions={
          <div className="giving-toolbar-actions">
            <button type="button" className="secondary-button" onClick={() => setRefreshKey((k) => k + 1)} disabled={loading}>
              <RefreshCw size={14} /> Refresh
            </button>
            {canWrite && !tree?.ministryScoped && (
              <>
                <button type="button" className="secondary-button" disabled={saving} onClick={() => void applyStarter()}>
                  <Sparkles size={14} /> SDA starter template
                </button>
                <button
                  type="button"
                  className="primary-button"
                  onClick={() => { setEditingUnit(null); setDrawerError(''); setUnitDrawerOpen(true); }}
                >
                  <Plus size={15} /> Add unit
                </button>
              </>
            )}
          </div>
        }
      />

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      {!canRead ? (
        <p className="ops-access-hint"><ShieldCheck size={14} /> Viewing ministries requires the ministries.read permission.</p>
      ) : (
        <>
          {tree && (
            <div className="org-alerts-bar">
              <StatusChip label={`${tree.alerts.vacantPositions} vacant`} tone={tree.alerts.vacantPositions > 0 ? 'warning' : 'success'} />
              <StatusChip label={`${tree.alerts.expiring14Days} expiring <=14d`} tone={tree.alerts.expiring14Days > 0 ? 'danger' : 'neutral'} />
              <StatusChip label={`${tree.alerts.expiring60Days} expiring <=60d`} tone={tree.alerts.expiring60Days > 0 ? 'warning' : 'neutral'} />
              <StatusChip label={`${tree.alerts.graduatingSoon} graduating soon`} tone={tree.alerts.graduatingSoon > 0 ? 'warning' : 'neutral'} />
              <StatusChip label={`${tree.alerts.multiRolePeople} multi-role leaders`} tone={tree.alerts.multiRolePeople > 0 ? 'violet' : 'neutral'} />
              {tree.ministryScoped && <StatusChip label="Leader scope: own subtree only" tone="info" />}
            </div>
          )}

          <div className="ops-tabs" role="tablist" aria-label="Ministry sections">
            <button type="button" className={`ops-tab${tab === 'structure' ? ' ops-tab-active' : ''}`} onClick={() => setTab('structure')}>Structure</button>
            <button type="button" className={`ops-tab${tab === 'leadership' ? ' ops-tab-active' : ''}`} onClick={() => setTab('leadership')}>Leadership</button>
            <button type="button" className={`ops-tab${tab === 'roster' ? ' ops-tab-active' : ''}`} onClick={() => setTab('roster')}>Roster</button>
            <button type="button" className={`ops-tab${tab === 'reports' ? ' ops-tab-active' : ''}`} onClick={() => setTab('reports')}>Reports</button>
          </div>

          {tab === 'structure' && (
            <div className="org-tree-list">
              {orderedUnits.length === 0 ? (
                <div className="setup-callout">
                  <div className="setup-callout-copy">
                    <strong>No church structure units yet</strong>
                    <span>Create your church board, departments, and ministries or apply the SDA starter template.</span>
                  </div>
                  {canWrite && !tree?.ministryScoped && (
                    <button type="button" className="primary-button" disabled={saving} onClick={() => void applyStarter()}>
                      <Sparkles size={14} /> Apply SDA starter template
                    </button>
                  )}
                </div>
              ) : orderedUnits.map(({ unit, depth }) => {
                const positions = positionsByUnit.get(unit.id) ?? [];
                const editable = canEditUnit(unit.id);
                return (
                  <article key={unit.id} className={`org-unit-card org-color-${unit.colorToken}`} style={{ marginLeft: `${Math.min(depth, 4) * 24}px` }}>
                    <div className="org-unit-head">
                      <div>
                        <div className="org-unit-title">
                          <span className={`org-color-dot org-dot-${unit.colorToken}`} />
                          <strong>{unit.name}</strong>
                          <StatusChip label={humanizeLabel(unit.unitType)} tone={unit.colorToken === 'violet' ? 'violet' : 'coral'} />
                          {unit.vacantPositionCount > 0 && <StatusChip label={`${unit.vacantPositionCount} Vacant`} tone="warning" />}
                        </div>
                        {unit.description && <p className="org-unit-desc">{unit.description}</p>}
                      </div>
                      <div className="org-unit-actions">
                        <span className="document-count-badge">{unit.memberCount} members</span>
                        <button
                          type="button"
                          className="secondary-button step-action-btn"
                          onClick={() => { setSelectedUnitId(unit.id); setTab('roster'); }}
                        >
                          <UsersRound size={13} /> Members
                        </button>
                        {(canReadDocs || canWriteDocs) && (
                          <button
                            type="button"
                            className="secondary-button step-action-btn"
                            onClick={() => openUnitDocs(unit)}
                          >
                            <FileText size={13} /> Documents
                          </button>
                        )}
                        <button
                          type="button"
                          className="secondary-button step-action-btn"
                          onClick={() => openUnitMessage(unit.id)}
                        >
                          <MessageSquare size={13} /> Message
                        </button>
                        {editable && (
                          <>
                            <button
                              type="button"
                              className="secondary-button step-action-btn"
                              onClick={() => { setPositionUnitId(unit.id); setDrawerError(''); setPositionDrawerOpen(true); }}
                            >
                              <Plus size={13} /> Position
                            </button>
                            <button
                              type="button"
                              className="icon-button"
                              title="Edit unit"
                              onClick={() => { setEditingUnit(unit); setDrawerError(''); setUnitDrawerOpen(true); }}
                            >
                              <Pencil size={14} />
                            </button>
                            <button
                              type="button"
                              className="icon-button"
                              title="Archive unit"
                              onClick={() => { setDrawerError(''); setArchiveTarget(unit); }}
                            >
                              <Trash2 size={14} />
                            </button>
                          </>
                        )}
                      </div>
                    </div>

                    {positions.length > 0 && (
                      <div className="org-positions-strip">
                        {positions.map((pos) => {
                          const holder = (tree?.assignments ?? []).find((a) => a.positionId === pos.id && a.status === 'ACTIVE');
                          return (
                            <div key={pos.id} className="org-position-pill">
                              <span>{pos.title}</span>
                              {holder ? (
                                <strong>{holder.personName}</strong>
                              ) : (
                                <button
                                  type="button"
                                  className="org-vacant-btn"
                                  disabled={!editable}
                                  onClick={() => {
                                    setAssignPositionId(pos.id);
                                    setAssignPersonId('');
                                    setAssignNominated(pos.nominatingRequired);
                                    setAssignStart(todayLocal());
                                    setAssignEnd('');
                                    setDrawerError('');
                                    setAssignmentDrawerOpen(true);
                                  }}
                                >
                                  Vacant {editable ? '· Assign' : ''}
                                </button>
                              )}
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </article>
                );
              })}
            </div>
          )}

          {tab === 'leadership' && (
            <>
              <div className="ops-subheading">
                <div><strong>Leadership terms &amp; nominations</strong><span>Track active terms, expiring appointments, graduation notices, and handovers.</span></div>
                {canWrite && (tree?.positions.length ?? 0) > 0 && (
                  <button
                    type="button"
                    className="primary-button"
                    onClick={() => {
                      const firstWritable = (tree?.positions ?? []).find((p) => canEditUnit(p.orgUnitId));
                      setAssignPositionId(firstWritable?.id ?? '');
                      setAssignPersonId('');
                      setAssignNominated(Boolean(firstWritable?.nominatingRequired));
                      setAssignStart(todayLocal());
                      setAssignEnd('');
                      setDrawerError('');
                      setAssignmentDrawerOpen(true);
                    }}
                  >
                    <Crown size={14} /> New term / nominate
                  </button>
                )}
              </div>
              <DataTable
                rows={tree?.assignments ?? []}
                columns={leadershipColumns}
                rowKey={(r) => r.id}
                loading={loading}
                emptyIcon={<Crown size={22} />}
                emptyTitle="No leadership assignments yet"
                emptyMessage="Assign leaders to ministry or board positions to start tracking terms."
                rowActions={leadershipActions}
                minWidth={700}
              />
            </>
          )}

          {tab === 'roster' && (
            <>
              <div className="ops-subheading">
                <div><strong>Unit roster</strong><span>Select a unit to trace and manage its assigned members.</span></div>
                <div className="giving-toolbar-actions">
                  <input
                    type="search"
                    value={rosterSearch}
                    onChange={(e) => setRosterSearch(e.target.value)}
                    placeholder="Filter roster…"
                    style={{ minWidth: 160 }}
                  />
                  <select className="ops-inline-select" value={selectedUnitId} onChange={(e) => setSelectedUnitId(e.target.value)}>
                    {orderedUnits.map(({ unit, depth }) => (
                      <option key={unit.id} value={unit.id}>{'— '.repeat(depth)}{unit.name}</option>
                    ))}
                  </select>
                  <button
                    type="button"
                    className="secondary-button"
                    disabled={roster.length === 0}
                    onClick={() => openUnitMessage(selectedUnitId)}
                  >
                    <MessageSquare size={14} /> Message group
                  </button>
                  {(canReadDocs || canWriteDocs) && selectedUnitId && (
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => {
                        const unit = orderedUnits.find((u) => u.unit.id === selectedUnitId)?.unit;
                        if (unit) openUnitDocs(unit);
                      }}
                    >
                      <FileText size={14} /> Documents
                    </button>
                  )}
                  {canEditUnit(selectedUnitId) && (
                    <button
                      type="button"
                      className="primary-button"
                      onClick={() => {
                        setEditingRoster(null);
                        setRosterPersonId('');
                        setDrawerError('');
                        setRosterDrawerOpen(true);
                      }}
                    >
                      <UserPlus size={14} /> Add member
                    </button>
                  )}
                </div>
              </div>
              <DataTable
                rows={filteredRoster}
                columns={rosterColumns}
                rowKey={(r) => r.personId}
                loading={loading}
                emptyIcon={<UsersRound size={22} />}
                emptyTitle="No members in this unit"
                emptyMessage="Add church members to build this unit's active roster."
                rowActions={rosterActions}
                minWidth={520}
              />
            </>
          )}

          {tab === 'reports' && (
            <>
              <div className="ops-subheading">
                <div><strong>Structure &amp; leadership readiness</strong><span>Vacancies, headcount, and expiring terms across all active units.</span></div>
                <button type="button" className="secondary-button" onClick={exportLeadershipCsv} disabled={!tree}>
                  <Download size={14} /> Export CSV
                </button>
              </div>
              <DataTable
                rows={tree?.units ?? []}
                columns={[
                  { key: 'name', header: 'Unit', render: (u) => <><strong>{u.name}</strong><span>{humanizeLabel(u.unitType)}</span></> },
                  { key: 'members', header: 'Roster', numeric: true, align: 'right', render: (u) => u.memberCount },
                  { key: 'vacant', header: 'Vacant roles', numeric: true, align: 'right', render: (u) => u.vacantPositionCount },
                  {
                    key: 'activeLeaders',
                    header: 'Active leaders',
                    numeric: true,
                    align: 'right',
                    render: (u) => (tree?.assignments ?? []).filter((a) => a.orgUnitId === u.id && a.status === 'ACTIVE').length,
                  },
                ]}
                rowKey={(u) => u.id}
                loading={loading}
                emptyIcon={<FolderTree size={20} />}
                emptyTitle="No units to report"
                emptyMessage="Create units or apply the starter template to view structure reports."
                minWidth={540}
              />
            </>
          )}
        </>
      )}

      <FormDrawer
        open={messageDrawerOpen}
        eyebrow="MINISTRY MESSAGING"
        title={`Message ${orderedUnits.find((u) => u.unit.id === selectedUnitId)?.unit.name ?? 'unit'}`}
        description="Compose an announcement and open SMS or WhatsApp links after review."
        onClose={() => setMessageDrawerOpen(false)}
      >
        {(() => {
          const phoneMap = new Map(memberContacts.map((m) => [m.id, m.phone ?? '']));
          const recipients = roster.map((r) => ({
            personId: r.personId,
            name: r.personName,
            phone: (phoneMap.get(r.personId) ?? '').trim(),
          }));
          const withPhones = recipients.filter((r) => r.phone.length > 0);
          const cleanDigits = (phone: string) => phone.replace(/[^\d]/g, '').replace(/^0(\d{9})$/, '254$1');
          const encoded = encodeURIComponent(messageText.trim());
          const smsHref = withPhones.length > 0 ? `sms:${withPhones.map((r) => r.phone).join(',')}?body=${encoded}` : '';
          return (
            <div className="member-form">
              <label className="ui-field">
                <span>Message *</span>
                <textarea
                  rows={4}
                  maxLength={600}
                  value={messageText}
                  onChange={(e) => setMessageText(e.target.value)}
                  placeholder="Write a clear announcement for this unit's members…"
                />
              </label>
              <p className="ops-access-hint">
                {permissions.includes('members.read')
                  ? `${withPhones.length} of ${recipients.length} roster member${recipients.length === 1 ? '' : 's'} have a phone number on file.`
                  : 'Member phone lookup requires members.read permission.'}
              </p>
              <label className="ui-checkbox-row">
                <input
                  type="checkbox"
                  checked={messageConfirmed}
                  onChange={(e) => setMessageConfirmed(e.target.checked)}
                />
                <span>I confirm I want to send this message to {withPhones.length} recipient{withPhones.length === 1 ? '' : 's'}.</span>
              </label>
              {messageConfirmed && messageText.trim().length > 0 && withPhones.length > 0 && (
                <div className="message-links-panel">
                  <div className="giving-toolbar-actions">
                    <a className="primary-button" href={smsHref}>
                      <MessageSquare size={14} /> Open SMS app ({withPhones.length})
                    </a>
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => {
                        void navigator.clipboard?.writeText(withPhones.map((r) => r.phone).join(', '))
                          .then(() => pushToast({ message: `Copied ${withPhones.length} phone numbers.`, tone: 'info' }));
                      }}
                    >
                      <Copy size={13} /> Copy numbers
                    </button>
                    <button
                      type="button"
                      className="secondary-button"
                      onClick={() => {
                        void navigator.clipboard?.writeText(messageText.trim())
                          .then(() => pushToast({ message: 'Copied message text.', tone: 'info' }));
                      }}
                    >
                      <Copy size={13} /> Copy message
                    </button>
                  </div>
                  <div className="message-wa-list">
                    {withPhones.map((r) => (
                      <a
                        key={r.personId}
                        className="secondary-button"
                        href={`https://wa.me/${cleanDigits(r.phone)}?text=${encoded}`}
                        target="_blank"
                        rel="noreferrer"
                      >
                        <ExternalLink size={13} /> WhatsApp {r.name}
                      </a>
                    ))}
                  </div>
                </div>
              )}
              <div className="member-form-actions">
                <button type="button" className="secondary-button" onClick={() => setMessageDrawerOpen(false)}>Close</button>
              </div>
            </div>
          );
        })()}
      </FormDrawer>

      <FormDrawer
        open={Boolean(docsUnit)}
        wide
        eyebrow="UNIT DOCUMENTS"
        title={docsUnit ? `${docsUnit.name} · Documents` : 'Unit documents'}
        description="Upload, download, or manage files attached to this structure unit."
        error={drawerError}
        onClose={() => setDocsUnit(null)}
      >
        <div className="member-form">
          {canWriteDocs && docsUnit && (
            <form className="member-form" onSubmit={submitUnitDoc}>
              <div className="member-form-grid ops-form-grid">
                <label>Document title *<input required maxLength={200} value={docTitle} onChange={(e) => setDocTitle(e.target.value)} placeholder="e.g. Q4 Ministry Plan" /></label>
                <label>Category *
                  <select value={docCategory} onChange={(e) => setDocCategory(e.target.value)}>
                    {DOCUMENT_CATEGORIES.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
                  </select>
                </label>
                <label className="ops-wide-field">File *<input type="file" required onChange={(e) => setDocFile(e.target.files?.[0] ?? null)} /></label>
              </div>
              <div className="member-form-actions">
                <button type="submit" className="primary-button" disabled={saving || !docFile || !docTitle.trim()}>
                  <Upload size={14} /> {saving ? 'Uploading…' : 'Upload to unit'}
                </button>
              </div>
            </form>
          )}

          {canReadDocs ? (
            docsLoading ? (
              <p className="ops-access-hint">Loading unit documents…</p>
            ) : unitDocs.length === 0 ? (
              <p className="ops-access-hint">No documents uploaded for {docsUnit?.name} yet.</p>
            ) : (
              <div className="member-roles-list">
                {unitDocs.map((doc) => (
                  <div key={doc.id} className="attendance-fast-row">
                    <div>
                      <strong>{doc.title}</strong>
                      <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                        {humanizeLabel(doc.category)} · {(doc.fileSize / 1024).toFixed(0)} KB · {formatDateTime(doc.createdAt)}
                      </div>
                    </div>
                    <div className="giving-toolbar-actions">
                      <button
                        type="button"
                        className="secondary-button step-action-btn"
                        onClick={() => void downloadDocument(token, doc.id, doc.filename).catch((f: unknown) => setDrawerError(f instanceof Error ? f.message : 'Download failed.'))}
                      >
                        <Download size={13} /> Download
                      </button>
                      {canWriteDocs && (
                        <button
                          type="button"
                          className="icon-button"
                          title="Archive document"
                          onClick={() => {
                            void archiveDocument(token, doc.id)
                              .then(() => {
                                setUnitDocs((prev) => prev.filter((item) => item.id !== doc.id));
                                pushToast({ message: `Archived "${doc.title}".`, tone: 'info' });
                              })
                              .catch((f: unknown) => setDrawerError(f instanceof Error ? f.message : 'Could not archive document.'));
                          }}
                        >
                          <Trash2 size={13} />
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )
          ) : (
            <p className="ops-access-hint">Viewing unit documents requires documents.read permission.</p>
          )}
        </div>
      </FormDrawer>

      <FormDrawer
        open={unitDrawerOpen}
        eyebrow="ORGANIZATIONAL UNIT"
        title={editingUnit ? `Edit ${editingUnit.name}` : 'Create organizational unit'}
        description="Organize your church into boards, departments, ministries, and teams."
        error={drawerError}
        onClose={() => { setUnitDrawerOpen(false); setEditingUnit(null); }}
      >
        <form className="member-form" onSubmit={submitUnit}>
          <div className="member-form-grid ops-form-grid">
            <label>Unit name *<input name="name" required maxLength={160} defaultValue={editingUnit?.name ?? ''} /></label>
            <label>Type *
              <select name="unitType" required defaultValue={editingUnit?.unitType ?? 'MINISTRY'}>
                {UNIT_TYPES.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
              </select>
            </label>
            <label>Parent unit
              <select name="parentId" defaultValue={editingUnit?.parentId ?? ''}>
                <option value="">Top-level (no parent)</option>
                {orderedUnits
                  .filter(({ unit }) => unit.id !== editingUnit?.id)
                  .map(({ unit, depth }) => (
                    <option key={unit.id} value={unit.id}>{'— '.repeat(depth)}{unit.name}</option>
                  ))}
              </select>
            </label>
            <label>Accent colour
              <select name="colorToken" defaultValue={editingUnit?.colorToken ?? 'coral'}>
                {COLOR_OPTIONS.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
              </select>
            </label>
            <label className="ops-wide-field">Description<input name="description" maxLength={1000} defaultValue={editingUnit?.description ?? ''} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setUnitDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : 'Save unit'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={positionDrawerOpen}
        eyebrow="POSITION DEFINITION"
        title="Add leadership position"
        description="Define a role inside this organizational unit."
        error={drawerError}
        onClose={() => setPositionDrawerOpen(false)}
      >
        <form className="member-form" onSubmit={submitPosition}>
          <div className="member-form-grid ops-form-grid">
            <label>Role title *<input name="title" required maxLength={120} placeholder="e.g. Youth Leader" /></label>
            <label>Term length (months) *<input name="termMonths" type="number" min={1} max={120} defaultValue={12} required /></label>
            <label className="import-duplicate-toggle"><input name="isLeader" type="checkbox" defaultChecked /><span>Unit leader (grants subtree management if scoped)</span></label>
            <label className="import-duplicate-toggle"><input name="nominatingRequired" type="checkbox" defaultChecked /><span>Requires nominating committee approval</span></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setPositionDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : 'Add position'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={assignmentDrawerOpen}
        eyebrow="NEW-TERM WIZARD"
        title="Assign or nominate leader"
        description="Start a new term or submit a nomination for church confirmation."
        error={drawerError}
        onClose={() => setAssignmentDrawerOpen(false)}
      >
        <form className="member-form" onSubmit={submitAssignment}>
          <div className="member-form-grid ops-form-grid">
            <label>Position *
              <select required value={assignPositionId} onChange={(e) => setAssignPositionId(e.target.value)}>
                {(tree?.positions ?? [])
                  .filter((p) => canEditUnit(p.orgUnitId))
                  .map((p) => {
                    const unitName = tree?.units.find((u) => u.id === p.orgUnitId)?.name ?? '';
                    return <option key={p.id} value={p.id}>{unitName} — {p.title}{p.vacant ? ' (Vacant)' : ''}</option>;
                  })}
              </select>
            </label>
            <div className="ui-field">
              <span>Member *</span>
              <MemberPicker options={memberOptions} value={assignPersonId} onChange={setAssignPersonId} required placeholder="Select church member…" />
            </div>
            <label>Term start *<input type="date" required value={assignStart} onChange={(e) => setAssignStart(e.target.value)} /></label>
            <label>Term end<input type="date" value={assignEnd} onChange={(e) => setAssignEnd(e.target.value)} /></label>
            <label className="import-duplicate-toggle ops-wide-field">
              <input type="checkbox" checked={assignNominated} onChange={(e) => setAssignNominated(e.target.checked)} />
              <span>Record as Nomination first (requires confirmation before activating)</span>
            </label>
          </div>
          {assignPersonId && (tree?.assignments ?? []).some((a) => a.personId === assignPersonId && a.status === 'ACTIVE') && (
            <div className="mpesa-warning-banner" role="status">
              <AlertTriangle size={14} /> This member already holds an active leadership role.
            </div>
          )}
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setAssignmentDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : assignNominated ? 'Submit nomination' : 'Activate term'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={Boolean(handoverTarget)}
        eyebrow="HANDOVER WIZARD"
        title={handoverTarget ? `Handover: ${handoverTarget.positionTitle}` : 'Handover'}
        description={handoverTarget ? `Outgoing leader: ${handoverTarget.personName} (${handoverTarget.unitName}).` : ''}
        error={drawerError}
        onClose={() => setHandoverTarget(null)}
      >
        <form className="member-form" onSubmit={submitHandover}>
          <div className="member-form-grid ops-form-grid">
            <label className="ops-wide-field">Handover notes<input maxLength={1000} value={handoverNotes} onChange={(e) => setHandoverNotes(e.target.value)} placeholder="Key files, plans, or equipment handed over" /></label>
            <div className="ui-field ops-wide-field">
              <span>Incoming successor (optional — leave blank to mark Vacant)</span>
              <MemberPicker options={memberOptions} value={successorPersonId} onChange={setSuccessorPersonId} placeholder="Select incoming leader…" />
            </div>
            {successorPersonId && (
              <>
                <label>Successor term start *<input type="date" required value={successorStart} onChange={(e) => setSuccessorStart(e.target.value)} /></label>
                <label>Successor term end<input type="date" value={successorEnd} onChange={(e) => setSuccessorEnd(e.target.value)} /></label>
              </>
            )}
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setHandoverTarget(null)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Completing…' : 'Complete handover'}</button>
          </div>
        </form>
      </FormDrawer>

      <FormDrawer
        open={rosterDrawerOpen}
        eyebrow="UNIT ROSTER"
        title={editingRoster ? `Edit ${editingRoster.personName}` : 'Add member to roster'}
        description="Assign a church member to this ministry or team."
        error={drawerError}
        onClose={() => { setRosterDrawerOpen(false); setEditingRoster(null); }}
      >
        <form className="member-form" onSubmit={submitRosterMember}>
          <div className="member-form-grid ops-form-grid">
            {!editingRoster && (
              <div className="ui-field">
                <span>Member *</span>
                <MemberPicker options={memberOptions} value={rosterPersonId} onChange={setRosterPersonId} required placeholder="Search member…" />
              </div>
            )}
            <label>Role *<input name="role" required maxLength={100} defaultValue={editingRoster?.role ?? 'Member'} /></label>
            <label>Joined on *<input name="joinedAt" type="date" required max={todayLocal()} defaultValue={editingRoster?.joinedAt ?? todayLocal()} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setRosterDrawerOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : 'Save member'}</button>
          </div>
          {!editingRoster && (
            <section className="attendance-fast-panel" style={{ marginTop: 12 }}>
              <div className="member-form-heading">
                <div>
                  <strong>Quick-add multiple members</strong>
                  <span>Tap + Add to assign members immediately; already-assigned members are marked below.</span>
                </div>
              </div>
              <div className="attendance-fast-search">
                <input
                  type="search"
                  value={quickAddSearch}
                  onChange={(e) => setQuickAddSearch(e.target.value)}
                  placeholder="Search directory to quick-add…"
                />
              </div>
              <div className="attendance-fast-list">
                {quickAddCandidates.map((person) => {
                  const alreadyAdded = rosterPersonIds.has(person.id);
                  return (
                    <div className="attendance-fast-row" key={person.id}>
                      <strong>{person.name}</strong>
                      {alreadyAdded ? (
                        <StatusChip label="In unit" tone="success" />
                      ) : (
                        <button type="button" className="secondary-button step-action-btn" disabled={saving} onClick={() => void quickAddMember(person.id)}>
                          <Plus size={13} /> Add
                        </button>
                      )}
                    </div>
                  );
                })}
              </div>
            </section>
          )}
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(archiveTarget)}
        eyebrow="ARCHIVE UNIT"
        title={`Archive ${archiveTarget?.name ?? ''}?`}
        message="This hides the unit from active structure views. Child units must be moved or archived first."
        confirmLabel="Archive unit"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setArchiveTarget(null)}
        onConfirm={confirmArchiveUnit}
      />

      <ConfirmDialog
        open={Boolean(removeMemberTarget)}
        eyebrow="REMOVE MEMBER"
        title={`Remove ${removeMemberTarget?.personName ?? ''} from roster?`}
        message="They remain in the church member directory."
        confirmLabel="Remove"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setRemoveMemberTarget(null)}
        onConfirm={confirmRemoveRoster}
      />
    </section>
  );
}
