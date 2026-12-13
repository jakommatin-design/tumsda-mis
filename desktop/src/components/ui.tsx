import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from 'react';
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  Info,
  RefreshCw,
  RotateCcw,
  Search,
  X,
} from 'lucide-react';
import { useI18n } from '../i18n';

export function PageHeader({
  eyebrow,
  title,
  description,
  actions,
}: {
  eyebrow?: string;
  title: string;
  description?: string;
  actions?: ReactNode;
}) {
  return (
    <header className="ui-page-header">
      <div className="ui-page-header-copy">
        {eyebrow && <p className="ui-eyebrow">{eyebrow}</p>}
        <h1>{title}</h1>
        {description && <p className="ui-page-description">{description}</p>}
      </div>
      {actions && <div className="ui-page-header-actions">{actions}</div>}
    </header>
  );
}

export type ChipTone = 'neutral' | 'success' | 'warning' | 'danger' | 'info' | 'coral' | 'violet';

export function StatusChip({
  label,
  tone = 'neutral',
}: {
  label: string;
  tone?: ChipTone;
}) {
  return <span className={`ui-chip ui-chip-${tone}`}>{label}</span>;
}

export function EmptyState({
  icon,
  title,
  message,
  action,
}: {
  icon: ReactNode;
  title: string;
  message: string;
  action?: ReactNode;
}) {
  return (
    <div className="ui-empty-state">
      <div className="ui-empty-icon">{icon}</div>
      <h3>{title}</h3>
      <p>{message}</p>
      {action && <div className="ui-empty-action">{action}</div>}
    </div>
  );
}

export function ErrorPanel({
  message,
  onRetry,
  onDismiss,
}: {
  message: string;
  onRetry?: () => void;
  onDismiss?: () => void;
}) {
  const { t } = useI18n();
  return (
    <div className="ui-error-panel" role="alert">
      <AlertCircle size={17} />
      <span>{message}</span>
      <div className="ui-error-actions">
        {onRetry && (
          <button type="button" className="secondary-button ui-btn-sm" onClick={onRetry}>
            <RefreshCw size={13} /> {t('common.retry')}
          </button>
        )}
        {onDismiss && (
          <button type="button" className="icon-button" onClick={onDismiss} aria-label={t('common.close')}>
            <X size={15} />
          </button>
        )}
      </div>
    </div>
  );
}

export function Skeleton({
  rows = 5,
  variant = 'table',
}: {
  rows?: number;
  variant?: 'table' | 'cards';
}) {
  if (variant === 'cards') {
    return (
      <div className="ui-skeleton-cards" aria-busy="true" aria-label="Loading">
        {Array.from({ length: rows }, (_, i) => (
          <div className="ui-skeleton-card" key={i}>
            <span className="ui-skeleton-line ui-skeleton-sm" />
            <span className="ui-skeleton-line ui-skeleton-lg" />
            <span className="ui-skeleton-line ui-skeleton-md" />
          </div>
        ))}
      </div>
    );
  }
  return (
    <div className="ui-skeleton-table" aria-busy="true" aria-label="Loading">
      {Array.from({ length: rows }, (_, i) => (
        <div className="ui-skeleton-row" key={i}>
          <span className="ui-skeleton-line ui-skeleton-md" />
          <span className="ui-skeleton-line ui-skeleton-lg" />
          <span className="ui-skeleton-line ui-skeleton-sm" />
        </div>
      ))}
    </div>
  );
}

export function FormDrawer({
  open,
  eyebrow,
  title,
  description,
  onClose,
  error,
  wide = false,
  children,
}: {
  open: boolean;
  eyebrow?: string;
  title: string;
  description?: string;
  onClose: () => void;
  error?: string;
  wide?: boolean;
  children: ReactNode;
}) {
  const { t } = useI18n();
  useEffect(() => {
    if (!open) return;
    const handleKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.stopPropagation();
        onClose();
      }
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      className="ui-drawer-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <aside
        className={`ui-drawer${wide ? ' ui-drawer-wide' : ''}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby="drawer-title"
      >
        <header className="ui-drawer-header">
          <div>
            {eyebrow && <span className="ui-drawer-eyebrow">{eyebrow}</span>}
            <h2 id="drawer-title">{title}</h2>
            {description && <p>{description}</p>}
          </div>
          <button type="button" className="icon-button" onClick={onClose} aria-label={t('common.close')}>
            <X size={18} />
          </button>
        </header>
        <div className="ui-drawer-body">
          {error && <ErrorPanel message={error} />}
          {children}
        </div>
      </aside>
    </div>
  );
}

export function ConfirmDialog({
  open,
  eyebrow = 'CONFIRM ACTION',
  title,
  message,
  confirmLabel = 'Confirm',
  tone = 'warning',
  requireText,
  requireReason,
  busy = false,
  error,
  onCancel,
  onConfirm,
}: {
  open: boolean;
  eyebrow?: string;
  title: string;
  message: string;
  confirmLabel?: string;
  tone?: 'warning' | 'danger' | 'primary';
  requireText?: string;
  requireReason?: boolean;
  busy?: boolean;
  error?: string;
  onCancel: () => void;
  onConfirm: (reason?: string) => void | Promise<void>;
}) {
  const { t } = useI18n();
  const [typed, setTyped] = useState('');
  const [reason, setReason] = useState('');

  useEffect(() => {
    if (open) {
      setTyped('');
      setReason('');
    }
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onCancel();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onCancel]);

  if (!open) return null;

  const textValid = !requireText || typed.trim() === requireText;
  const reasonValid = !requireReason || reason.trim().length > 0;
  const canConfirm = textValid && reasonValid && !busy;

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!canConfirm) return;
    void onConfirm(requireReason ? reason.trim() : undefined);
  };

  return (
    <div
      className="dialog-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onCancel();
      }}
    >
      <section className="dialog-card ui-confirm-dialog" role="alertdialog" aria-modal="true" aria-labelledby="confirm-title">
        <header className="dialog-card-header">
          <div>
            <span className="dialog-eyebrow">{eyebrow}</span>
            <h2 id="confirm-title">{title}</h2>
            <p>{message}</p>
          </div>
          <button type="button" className="icon-button" onClick={onCancel} aria-label={t('common.close')}>
            <X size={18} />
          </button>
        </header>
        <form className="dialog-form ui-confirm-form" onSubmit={submit}>
          {requireText && (
            <label className="ui-field">
              <span>Type <strong>{requireText}</strong> to continue</span>
              <input
                value={typed}
                onChange={(event) => setTyped(event.target.value)}
                placeholder={requireText}
                autoFocus
              />
            </label>
          )}
          {requireReason && (
            <label className="ui-field">
              <span>Reason *</span>
              <input
                required
                maxLength={500}
                value={reason}
                onChange={(event) => setReason(event.target.value)}
                placeholder="Enter a short reason"
              />
            </label>
          )}
          {error && <ErrorPanel message={error} />}
          <div className="member-form-actions">
            <button type="button" className="secondary-button" onClick={onCancel} disabled={busy}>
              {t('common.cancel')}
            </button>
            <button
              type="submit"
              className={`primary-button${tone === 'danger' ? ' ui-btn-danger' : ''}`}
              disabled={!canConfirm}
            >
              {busy ? t('common.saving') : confirmLabel}
            </button>
          </div>
        </form>
      </section>
    </div>
  );
}

export interface PickerOption {
  id: string;
  label: string;
  sublabel?: string;
}

export function MemberPicker({
  options,
  value,
  onChange,
  placeholder = 'Search member…',
  emptyLabel = 'No members found',
  allowEmpty = false,
  emptyOptionLabel = 'Not assigned',
  name,
  required = false,
}: {
  options: PickerOption[];
  value: string;
  onChange: (id: string) => void;
  placeholder?: string;
  emptyLabel?: string;
  allowEmpty?: boolean;
  emptyOptionLabel?: string;
  name?: string;
  required?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const containerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const close = (event: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    window.addEventListener('mousedown', close);
    return () => window.removeEventListener('mousedown', close);
  }, []);

  const selected = options.find((item) => item.id === value);
  const filtered = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    if (!normalized) return options.slice(0, 80);
    return options.filter(
      (item) =>
        item.label.toLowerCase().includes(normalized) ||
        item.sublabel?.toLowerCase().includes(normalized),
    ).slice(0, 80);
  }, [options, query]);

  return (
    <div className="ui-picker" ref={containerRef}>
      {name && (
        <input
          type="text"
          name={name}
          value={value}
          required={required}
          onChange={() => {}}
          className="ui-picker-hidden-input"
          tabIndex={-1}
          aria-hidden="true"
        />
      )}
      <button
        type="button"
        className="ui-picker-trigger"
        onClick={() => setOpen((current) => !current)}
        aria-expanded={open}
      >
        <span className={selected ? '' : 'ui-picker-placeholder'}>
          {selected ? selected.label : allowEmpty ? emptyOptionLabel : placeholder}
        </span>
        <ChevronDown size={15} />
      </button>
      {open && (
        <div className="ui-picker-popover">
          <div className="ui-picker-search">
            <Search size={14} />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder={placeholder}
              autoFocus
            />
          </div>
          <div className="ui-picker-list" role="listbox">
            {allowEmpty && (
              <button
                type="button"
                className={`ui-picker-option${value === '' ? ' ui-picker-option-active' : ''}`}
                onClick={() => {
                  onChange('');
                  setOpen(false);
                  setQuery('');
                }}
              >
                <span>{emptyOptionLabel}</span>
              </button>
            )}
            {filtered.length === 0 ? (
              <p className="ui-picker-empty">{emptyLabel}</p>
            ) : (
              filtered.map((item) => (
                <button
                  type="button"
                  key={item.id}
                  className={`ui-picker-option${item.id === value ? ' ui-picker-option-active' : ''}`}
                  onClick={() => {
                    onChange(item.id);
                    setOpen(false);
                    setQuery('');
                  }}
                >
                  <strong>{item.label}</strong>
                  {item.sublabel && <small>{item.sublabel}</small>}
                </button>
              ))
            )}
          </div>
        </div>
      )}
    </div>
  );
}

export interface ToastItem {
  id: string;
  message: string;
  tone?: 'success' | 'info' | 'warning' | 'error';
  onUndo?: () => void | Promise<void>;
}

interface ToastContextValue {
  pushToast: (toast: Omit<ToastItem, 'id'>) => void;
}

const ToastContext = createContext<ToastContextValue>({
  pushToast: () => {},
});

export function ToastProvider({ children }: { children: ReactNode }) {
  const { t } = useI18n();
  const [toasts, setToasts] = useState<ToastItem[]>([]);

  const dismiss = useCallback((id: string) => {
    setToasts((current) => current.filter((item) => item.id !== id));
  }, []);

  const pushToast = useCallback(
    (toast: Omit<ToastItem, 'id'>) => {
      const id = `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
      setToasts((current) => [...current.slice(-3), { ...toast, id }]);
      window.setTimeout(() => dismiss(id), toast.onUndo ? 7000 : 4200);
    },
    [dismiss],
  );

  return (
    <ToastContext.Provider value={{ pushToast }}>
      {children}
      <div className="ui-toast-stack" aria-live="polite" aria-atomic="true">
        {toasts.map((toast) => (
          <div className={`ui-toast ui-toast-${toast.tone ?? 'success'}`} key={toast.id}>
            <span className="ui-toast-icon">
              {toast.tone === 'error' || toast.tone === 'warning' ? (
                <AlertCircle size={16} />
              ) : toast.tone === 'info' ? (
                <Info size={16} />
              ) : (
                <CheckCircle2 size={16} />
              )}
            </span>
            <span className="ui-toast-message">{toast.message}</span>
            {toast.onUndo && (
              <button
                type="button"
                className="ui-toast-undo"
                onClick={() => {
                  const undo = toast.onUndo;
                  dismiss(toast.id);
                  if (undo) void undo();
                }}
              >
                <RotateCcw size={13} /> {t('common.undo')}
              </button>
            )}
            <button
              type="button"
              className="icon-button ui-toast-close"
              onClick={() => dismiss(toast.id)}
              aria-label={t('common.close')}
            >
              <X size={14} />
            </button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

export function useToast() {
  return useContext(ToastContext);
}
