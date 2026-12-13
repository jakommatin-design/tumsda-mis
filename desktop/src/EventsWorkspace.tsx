import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { CalendarDays, CalendarPlus, ChevronLeft, ChevronRight, Clock3, MapPin, Pencil, RefreshCw, X } from 'lucide-react';
import {
  cancelEvent,
  createEvent,
  getEvents,
  getMinistries,
  updateEvent,
  type EventInput,
  type EventRecord,
  type EventStatus,
  type MinistryRecord,
} from './api';
import DataTable, { type DataColumn, type RowAction } from './components/DataTable';
import { ConfirmDialog, ErrorPanel, FormDrawer, PageHeader, StatusChip, useToast } from './components/ui';
import { EVENT_CATEGORIES, formatDate, formatDateTime, humanizeLabel } from './format';

const initialRange = currentMonthRange();
const emptyDraft: EventInput = {
  title: '',
  description: '',
  category: EVENT_CATEGORIES[0],
  startsAt: localDateTimeValue(new Date()),
  endsAt: '',
  venue: '',
  status: 'SCHEDULED',
  ministryId: '',
};

export default function EventsWorkspace({
  token,
  canRead,
  canWrite,
  canReadMinistries = false,
}: {
  token: string;
  canRead: boolean;
  canWrite: boolean;
  canReadMinistries?: boolean;
}) {
  const { pushToast } = useToast();
  const [events, setEvents] = useState<EventRecord[]>([]);
  const [ministries, setMinistries] = useState<MinistryRecord[]>([]);
  const [calendarMonth, setCalendarMonth] = useState(() => new Date(new Date().getFullYear(), new Date().getMonth(), 1));
  const [selectedDay, setSelectedDay] = useState(localDateValue());
  const [viewMode, setViewMode] = useState<'month' | 'week' | 'list'>('month');
  const [from, setFrom] = useState(initialRange.from);
  const [to, setTo] = useState(initialRange.to);
  const [status, setStatus] = useState<EventStatus | ''>('');
  const [appliedFilters, setAppliedFilters] = useState({ from: initialRange.from, to: initialRange.to, status: '' as EventStatus | '' });
  const [nextStartsAt, setNextStartsAt] = useState<string | null>(null);
  const [nextSequenceId, setNextSequenceId] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [saving, setSaving] = useState(false);
  const [formOpen, setFormOpen] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [draft, setDraft] = useState<EventInput>({ ...emptyDraft });
  const [cancelTarget, setCancelTarget] = useState<EventRecord | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);
  const [error, setError] = useState('');
  const [drawerError, setDrawerError] = useState('');
  const requestGeneration = useRef(0);
  const fromInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const onNew = () => {
      if (canWrite) {
        setEditingId(null);
        setDraft({ ...emptyDraft, startsAt: localDateTimeValue(new Date()), endsAt: '' });
        setDrawerError('');
        setFormOpen(true);
      }
    };
    const onSearch = () => fromInputRef.current?.focus();
    window.addEventListener('tumsda:new-record', onNew);
    window.addEventListener('tumsda:focus-search', onSearch);
    return () => {
      window.removeEventListener('tumsda:new-record', onNew);
      window.removeEventListener('tumsda:focus-search', onSearch);
    };
  }, [canWrite]);

  useEffect(() => {
    const generation = ++requestGeneration.current;
    if (!canRead) {
      setEvents([]);
      setNextStartsAt(null);
      setNextSequenceId(null);
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError('');
    setNextStartsAt(null);
    setNextSequenceId(null);
    const options = {
      from: appliedFilters.from,
      to: appliedFilters.to,
      status: appliedFilters.status || undefined,
      limit: 50,
    };
    void getEvents(token, options, controller.signal)
      .then((page) => {
        if (requestGeneration.current !== generation) return;
        setEvents(page.events);
        setNextStartsAt(page.nextStartsAt);
        setNextSequenceId(page.nextSequenceId);
      })
      .catch((loadError: unknown) => {
        if (!controller.signal.aborted && requestGeneration.current === generation) {
          setError(loadError instanceof Error ? loadError.message : 'Could not load events.');
        }
      })
      .finally(() => {
        if (!controller.signal.aborted && requestGeneration.current === generation) setLoading(false);
      });
    if (canReadMinistries) {
      getMinistries(token, controller.signal).then(setMinistries).catch(() => {});
    }
    return () => {
      controller.abort();
      if (requestGeneration.current === generation) requestGeneration.current += 1;
    };
  }, [token, canRead, canReadMinistries, appliedFilters, refreshKey]);

  const applyFilters = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (from && to && from > to) {
      setError('Start date cannot be after end date.');
      return;
    }
    setError('');
    setAppliedFilters({ from, to, status });
  };

  const moveMonth = (amount: number) => {
    const nextMonth = new Date(calendarMonth.getFullYear(), calendarMonth.getMonth() + amount, 1);
    const range = monthRange(nextMonth);
    setCalendarMonth(nextMonth);
    setSelectedDay(range.from);
    setFrom(range.from);
    setTo(range.to);
    setAppliedFilters((current) => ({ ...current, ...range }));
  };

  const showCurrentMonth = () => {
    const now = new Date();
    const currentMonth = new Date(now.getFullYear(), now.getMonth(), 1);
    const range = monthRange(currentMonth);
    setCalendarMonth(currentMonth);
    setSelectedDay(localDateValue(now));
    setFrom(range.from);
    setTo(range.to);
    setAppliedFilters((current) => ({ ...current, ...range }));
  };

  const calendarDays = monthGridDays(calendarMonth);
  const selectedDayEvents = events.filter((record) => localDateValue(new Date(record.startsAt)) === selectedDay);

  const startCreate = () => {
    setEditingId(null);
    setDraft({ ...emptyDraft, startsAt: localDateTimeValue(new Date()), endsAt: '' });
    setFormOpen(true);
    setDrawerError('');
  };

  const startEdit = (record: EventRecord) => {
    setEditingId(record.id);
    setDraft({
      title: record.title,
      description: record.description ?? '',
      category: record.category ?? EVENT_CATEGORIES[0],
      startsAt: record.startsAt.slice(0, 16),
      endsAt: record.endsAt?.slice(0, 16) ?? '',
      venue: record.venue ?? '',
      status: record.status,
    });
    setFormOpen(true);
    setDrawerError('');
  };

  const confirmCancelEvent = async () => {
    if (!cancelTarget) return;
    setSaving(true);
    setDrawerError('');
    try {
      await cancelEvent(token, cancelTarget.id);
      setCancelTarget(null);
      pushToast({ message: 'Event cancelled; history retained.', tone: 'info' });
      setRefreshKey((key) => key + 1);
    } catch (failure) {
      setDrawerError(failure instanceof Error ? failure.message : 'Could not cancel this event.');
    } finally {
      setSaving(false);
    }
  };

  const submitEvent = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setDrawerError('');
    const payload: EventInput = {
      ...draft,
      title: draft.title.trim(),
      description: draft.description?.trim() || undefined,
      category: draft.category?.trim() || undefined,
      endsAt: draft.endsAt || undefined,
      venue: draft.venue?.trim() || undefined,
    };
    try {
      if (editingId) {
        await updateEvent(token, editingId, payload);
        pushToast({ message: 'Event updated.', tone: 'success' });
      } else {
        await createEvent(token, payload);
        pushToast({ message: 'Event scheduled.', tone: 'success' });
      }
      setFormOpen(false);
      setEditingId(null);
      setRefreshKey((key) => key + 1);
    } catch (saveError) {
      setDrawerError(saveError instanceof Error ? saveError.message : 'Could not save this event.');
    } finally {
      setSaving(false);
    }
  };

  const loadMore = async () => {
    if (nextStartsAt === null || nextSequenceId === null || loadingMore) return;
    const generation = requestGeneration.current;
    setLoadingMore(true);
    setError('');
    try {
      const page = await getEvents(token, {
        from: appliedFilters.from,
        to: appliedFilters.to,
        status: appliedFilters.status || undefined,
        afterStartsAt: nextStartsAt,
        afterSequenceId: nextSequenceId,
        limit: 50,
      });
      if (requestGeneration.current !== generation) return;
      setEvents((current) => [...current, ...page.events]);
      setNextStartsAt(page.nextStartsAt);
      setNextSequenceId(page.nextSequenceId);
    } catch (loadError) {
      if (requestGeneration.current === generation) {
        setError(loadError instanceof Error ? loadError.message : 'Could not load more events.');
      }
    } finally {
      if (requestGeneration.current === generation) setLoadingMore(false);
    }
  };

  const columns: DataColumn<EventRecord>[] = useMemo(() => [
    {
      key: 'startsAt',
      header: 'Date & time',
      sortValue: (row) => row.startsAt,
      render: (row) => (
        <>
          <strong>{formatDateTime(row.startsAt)}</strong>
          {row.endsAt && <span>Ends {formatDateTime(row.endsAt)}</span>}
        </>
      ),
    },
    {
      key: 'title',
      header: 'Event',
      sortValue: (row) => row.title,
      render: (row) => (
        <>
          <strong className="event-title-with-dot">
            {row.ministryName && <span className={`org-dot org-dot-${row.ministryColor || 'coral'}`} aria-hidden="true" />}
            {row.title}
          </strong>
          <span>
            {row.category || 'General'}
            {row.ministryName ? ` · ${row.ministryName}` : ''}
            {row.description ? ` · ${row.description}` : ''}
          </span>
        </>
      ),
    },
    {
      key: 'venue',
      header: 'Venue',
      sortValue: (row) => row.venue ?? '',
      render: (row) => row.venue || 'Not specified',
    },
    {
      key: 'status',
      header: 'Status',
      sortValue: (row) => row.status,
      render: (row) => (
        <StatusChip
          label={humanizeLabel(row.status)}
          tone={row.status === 'SCHEDULED' ? 'success' : row.status === 'CANCELLED' ? 'danger' : row.status === 'DRAFT' ? 'warning' : 'neutral'}
        />
      ),
    },
  ], []);

  const rowActions: RowAction<EventRecord>[] = useMemo(() => (
    canWrite
      ? [
          { label: 'Edit event', icon: <Pencil size={14} />, onClick: startEdit },
          {
            label: 'Cancel event',
            icon: <X size={14} />,
            danger: true,
            hidden: (row) => row.status === 'COMPLETED' || row.status === 'CANCELLED',
            onClick: (row) => {
              setDrawerError('');
              setCancelTarget(row);
            },
          },
        ]
      : []
  ), [canWrite]);

  return (
    <section className="members-workspace surface events-workspace">
      <PageHeader
        eyebrow="ACTIVITIES"
        title="Events"
        description="Schedule church services, meetings and activities."
        actions={
          <div className="giving-toolbar-actions">
            {canRead && (
              <button type="button" className="secondary-button" onClick={() => setRefreshKey((key) => key + 1)} disabled={loading}>
                <RefreshCw size={15} /> Refresh
              </button>
            )}
            {canWrite && (
              <button type="button" className="primary-button" onClick={startCreate}>
                <CalendarPlus size={16} /> Schedule event
              </button>
            )}
          </div>
        }
      />

      {canRead && (
        <form className="giving-period-form event-filter-form" onSubmit={applyFilters}>
          <label>From<input ref={fromInputRef} type="date" value={from} max="9999-12-31" onChange={(event) => setFrom(event.target.value)} /></label>
          <label>Through<input type="date" value={to} max="9999-12-31" onChange={(event) => setTo(event.target.value)} /></label>
          <label>Status<select value={status} onChange={(event) => setStatus(event.target.value as EventStatus | '')}>
            <option value="">All statuses</option>
            <option value="DRAFT">Draft</option>
            <option value="SCHEDULED">Scheduled</option>
            <option value="CANCELLED">Cancelled</option>
            <option value="COMPLETED">Completed</option>
          </select></label>
          <button className="secondary-button" type="submit" disabled={loading}>Apply filters</button>
        </form>
      )}

      {error && <ErrorPanel message={error} onRetry={() => setRefreshKey((k) => k + 1)} />}

      <FormDrawer
        open={formOpen}
        eyebrow="EVENT"
        title={editingId ? 'Edit event' : 'Schedule event'}
        description="Set the date, time, venue and status."
        error={drawerError}
        onClose={() => setFormOpen(false)}
      >
        <form className="member-form" onSubmit={submitEvent}>
          <div className="member-form-grid event-form-grid">
            <label>Event title *<input required maxLength={200} value={draft.title} onChange={(event) => setDraft({ ...draft, title: event.target.value })} /></label>
            <label>Category
              <select value={draft.category || EVENT_CATEGORIES[0]} onChange={(event) => setDraft({ ...draft, category: event.target.value })}>
                {EVENT_CATEGORIES.map((category) => (
                  <option key={category} value={category}>{category}</option>
                ))}
              </select>
            </label>
            <label>Starts *<input required type="datetime-local" value={draft.startsAt} onChange={(event) => setDraft({ ...draft, startsAt: event.target.value })} /></label>
            <label>Ends<input type="datetime-local" value={draft.endsAt ?? ''} onChange={(event) => setDraft({ ...draft, endsAt: event.target.value })} /></label>
            <label>Venue<input maxLength={200} value={draft.venue ?? ''} onChange={(event) => setDraft({ ...draft, venue: event.target.value })} /></label>
            <label>Status<select value={draft.status} onChange={(event) => setDraft({ ...draft, status: event.target.value as EventStatus })}>
              <option value="DRAFT">Draft</option>
              <option value="SCHEDULED">Scheduled</option>
              <option value="CANCELLED">Cancelled</option>
              <option value="COMPLETED">Completed</option>
            </select></label>
            {ministries.length > 0 && (
              <label>Ministry (optional)
                <select value={draft.ministryId ?? ''} onChange={(event) => setDraft({ ...draft, ministryId: event.target.value })}>
                  <option value="">Church-wide</option>
                  {ministries.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
                </select>
              </label>
            )}
            <label className="event-description">Description<textarea maxLength={2000} rows={3} value={draft.description ?? ''} onChange={(event) => setDraft({ ...draft, description: event.target.value })} /></label>
          </div>
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={() => setFormOpen(false)}>Cancel</button>
            <button type="submit" className="primary-button" disabled={saving}>{saving ? 'Saving…' : editingId ? 'Save changes' : 'Create event'}</button>
          </div>
        </form>
      </FormDrawer>

      <ConfirmDialog
        open={Boolean(cancelTarget)}
        eyebrow="CANCEL EVENT"
        title={`Cancel "${cancelTarget?.title ?? ''}"?`}
        message="Its record will remain in the calendar history as Cancelled."
        confirmLabel="Cancel event"
        tone="danger"
        busy={saving}
        error={drawerError}
        onCancel={() => setCancelTarget(null)}
        onConfirm={confirmCancelEvent}
      />

      {canRead && (
        <div className="event-view-bar">
          <div className="ops-tabs" role="tablist" aria-label="Event view mode">
            <button type="button" role="tab" aria-selected={viewMode === 'month'} className={viewMode === 'month' ? 'ops-tab ops-tab-active' : 'ops-tab'} onClick={() => setViewMode('month')}>Month</button>
            <button type="button" role="tab" aria-selected={viewMode === 'week'} className={viewMode === 'week' ? 'ops-tab ops-tab-active' : 'ops-tab'} onClick={() => setViewMode('week')}>Week</button>
            <button type="button" role="tab" aria-selected={viewMode === 'list'} className={viewMode === 'list' ? 'ops-tab ops-tab-active' : 'ops-tab'} onClick={() => setViewMode('list')}>List</button>
          </div>
        </div>
      )}

      {canRead && viewMode !== 'list' && (
        <section className="event-calendar-panel" aria-label="Events calendar">
          <div className="event-calendar-toolbar">
            <div className="event-calendar-title">
              <span className="calendar-icon-tile"><CalendarDays size={18} /></span>
              <div>
                <span className="section-overline">{viewMode === 'week' ? 'WEEK VIEW' : 'CALENDAR'}</span>
                <h3>{calendarMonth.toLocaleDateString('en-GB', { month: 'long', year: 'numeric' })}</h3>
              </div>
            </div>
            <div className="calendar-navigation">
              <button type="button" className="icon-button" onClick={() => moveMonth(-1)} aria-label="Previous month"><ChevronLeft size={17} /></button>
              <button type="button" className="secondary-button" onClick={showCurrentMonth}>Today</button>
              <button type="button" className="icon-button" onClick={() => moveMonth(1)} aria-label="Next month"><ChevronRight size={17} /></button>
            </div>
          </div>
          <div className="event-calendar-layout">
            {viewMode === 'month' ? (
              <div className="event-calendar-grid" role="grid" aria-label="Calendar days">
                {['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].map((day) => <span className="calendar-weekday" key={day}>{day}</span>)}
                {calendarDays.map((day) => {
                  const date = localDateValue(day);
                  const inMonth = day.getMonth() === calendarMonth.getMonth();
                  const dayItems = events.filter((record) => localDateValue(new Date(record.startsAt)) === date);
                  return (
                    <button
                      type="button"
                      role="gridcell"
                      key={date}
                      aria-label={`${date}${dayItems.length ? `, ${dayItems.length} event${dayItems.length === 1 ? '' : 's'}` : ''}`}
                      aria-pressed={selectedDay === date}
                      className={`event-calendar-day${inMonth ? '' : ' event-calendar-day-muted'}${selectedDay === date ? ' event-calendar-day-selected' : ''}${date === localDateValue() ? ' event-calendar-day-today' : ''}`}
                      onClick={() => setSelectedDay(date)}
                    >
                      <span>{day.getDate()}</span>
                      {dayItems.length > 0 && (
                        <span className="calendar-day-dots">
                          {dayItems.slice(0, 3).map((item) => (
                            <span key={item.id} className={`org-dot org-dot-${item.ministryColor || 'coral'}`} />
                          ))}
                          <span className="calendar-day-count">{dayItems.length}</span>
                        </span>
                      )}
                    </button>
                  );
                })}
              </div>
            ) : (
              <div className="event-week-grid" role="grid" aria-label="Week days">
                {(() => {
                  const anchor = new Date(`${selectedDay}T00:00:00`);
                  const offset = (anchor.getDay() + 6) % 7;
                  const monday = new Date(anchor.getFullYear(), anchor.getMonth(), anchor.getDate() - offset);
                  return Array.from({ length: 7 }, (_, i) => {
                    const day = new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + i);
                    const date = localDateValue(day);
                    const dayItems = events.filter((record) => localDateValue(new Date(record.startsAt)) === date);
                    return (
                      <div
                        key={date}
                        role="gridcell"
                        className={`event-week-col${selectedDay === date ? ' event-calendar-day-selected' : ''}`}
                        onClick={() => setSelectedDay(date)}
                      >
                        <div className="event-week-col-head">
                          <span>{day.toLocaleDateString('en-GB', { weekday: 'short' })}</span>
                          <strong>{day.getDate()}</strong>
                        </div>
                        {dayItems.length === 0 ? (
                          <span className="agenda-empty">—</span>
                        ) : dayItems.map((item) => (
                          <div key={item.id} className={`event-week-chip event-week-chip-${item.ministryColor || 'coral'}`}>
                            <strong>{item.title}</strong>
                            <small>{new Date(item.startsAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</small>
                          </div>
                        ))}
                      </div>
                    );
                  });
                })()}
              </div>
            )}
            <aside className="event-day-agenda">
              <div className="agenda-heading">
                <span className="section-overline">SELECTED DAY</span>
                <strong>{formatDate(selectedDay)}</strong>
              </div>
              {selectedDayEvents.length === 0 ? (
                <p className="agenda-empty">No activities scheduled for this date.</p>
              ) : selectedDayEvents.map((record) => (
                <article className="agenda-event" key={record.id}>
                  <StatusChip
                    label={humanizeLabel(record.status)}
                    tone={record.status === 'SCHEDULED' ? 'success' : record.status === 'CANCELLED' ? 'danger' : record.status === 'DRAFT' ? 'warning' : 'neutral'}
                  />
                  <strong className="event-title-with-dot">
                    {record.ministryName && <span className={`org-dot org-dot-${record.ministryColor || 'coral'}`} aria-hidden="true" />}
                    {record.title}
                  </strong>
                  <span><Clock3 size={13} /> {new Date(record.startsAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span>
                  {record.ministryName && <span>{record.ministryName}</span>}
                  {record.venue && <span><MapPin size={13} /> {record.venue}</span>}
                  {canWrite && (
                    <button type="button" className="text-action" onClick={() => startEdit(record)}>
                      <Pencil size={13} /> Edit
                    </button>
                  )}
                </article>
              ))}
            </aside>
          </div>
        </section>
      )}

      {canRead ? (
        <DataTable
          rows={events}
          columns={columns}
          rowKey={(row) => row.id}
          loading={loading}
          emptyIcon={<CalendarDays size={22} />}
          emptyTitle="No events in this range"
          emptyMessage="Schedule an event or widen the selected dates."
          emptyAction={canWrite ? <button type="button" className="primary-button" onClick={startCreate}><CalendarPlus size={15} /> Schedule event</button> : undefined}
          rowActions={rowActions}
          minWidth={760}
        />
      ) : (
        <p className="giving-access-note">This account can schedule events, while viewing the list requires read access.</p>
      )}

      {canRead && (
        <div className="audit-footer">
          <span>{events.length} displayed · ordered by start time.</span>
          {nextStartsAt !== null && (
            <button type="button" className="secondary-button" onClick={() => void loadMore()} disabled={loadingMore}>
              {loadingMore ? 'Loading…' : 'Load more events'}
            </button>
          )}
        </div>
      )}
    </section>
  );
}

function localDateValue(date = new Date()) {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

function localDateTimeValue(date: Date) {
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 16);
}

function currentMonthRange() {
  const now = new Date();
  return monthRange(new Date(now.getFullYear(), now.getMonth(), 1));
}

function monthRange(date: Date) {
  const start = new Date(date.getFullYear(), date.getMonth(), 1);
  const end = new Date(date.getFullYear(), date.getMonth() + 1, 0);
  return { from: localDateValue(start), to: localDateValue(end) };
}

function monthGridDays(date: Date) {
  const first = new Date(date.getFullYear(), date.getMonth(), 1);
  const mondayOffset = (first.getDay() + 6) % 7;
  const gridStart = new Date(first.getFullYear(), first.getMonth(), 1 - mondayOffset);
  return Array.from({ length: 42 }, (_, index) => new Date(gridStart.getFullYear(), gridStart.getMonth(), gridStart.getDate() + index));
}
