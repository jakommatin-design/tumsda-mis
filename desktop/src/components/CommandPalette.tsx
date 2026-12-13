import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { ArrowRight, Command, Search } from 'lucide-react';
import { useI18n } from '../i18n';

export interface PaletteEntry {
  id: string;
  label: string;
  group: string;
  hint?: string;
  icon: ReactNode;
  onSelect: () => void;
}

export default function CommandPalette({
  open,
  entries,
  onClose,
}: {
  open: boolean;
  entries: PaletteEntry[];
  onClose: () => void;
}) {
  const { t } = useI18n();
  const [query, setQuery] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);

  useEffect(() => {
    if (open) {
      setQuery('');
      setActiveIndex(0);
    }
  }, [open]);

  const matches = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return entries;
    return entries.filter(
      (entry) =>
        entry.label.toLowerCase().includes(q) ||
        entry.group.toLowerCase().includes(q) ||
        entry.hint?.toLowerCase().includes(q),
    );
  }, [entries, query]);

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        onClose();
      } else if (event.key === 'ArrowDown') {
        event.preventDefault();
        setActiveIndex((index) => (matches.length ? (index + 1) % matches.length : 0));
      } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        setActiveIndex((index) => (matches.length ? (index - 1 + matches.length) % matches.length : 0));
      } else if (event.key === 'Enter' && matches[activeIndex]) {
        event.preventDefault();
        const item = matches[activeIndex];
        onClose();
        item.onSelect();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, matches, activeIndex, onClose]);

  if (!open) return null;

  return (
    <div
      className="dialog-backdrop"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <section className="ui-palette" role="dialog" aria-modal="true" aria-label="Command palette">
        <div className="ui-palette-search">
          <Search size={16} />
          <input
            value={query}
            onChange={(event) => {
              setQuery(event.target.value);
              setActiveIndex(0);
            }}
            placeholder={t('palette.placeholder')}
            autoFocus
          />
          <kbd className="ui-kbd">Esc</kbd>
        </div>
        <div className="ui-palette-list">
          {matches.length === 0 ? (
            <p className="ui-palette-empty">{t('palette.empty')}</p>
          ) : (
            matches.map((entry, index) => (
              <button
                type="button"
                key={entry.id}
                className={`ui-palette-item${index === activeIndex ? ' ui-palette-item-active' : ''}`}
                onMouseEnter={() => setActiveIndex(index)}
                onClick={() => {
                  onClose();
                  entry.onSelect();
                }}
              >
                <span className="ui-palette-icon">{entry.icon}</span>
                <span className="ui-palette-copy">
                  <strong>{entry.label}</strong>
                  <small>{entry.hint ?? entry.group}</small>
                </span>
                <span className="ui-palette-group">{entry.group}</span>
                <ArrowRight size={14} />
              </button>
            ))
          )}
        </div>
        <footer className="ui-palette-footer">
          <span><Command size={12} /> Ctrl+K Quick jump</span>
          <span>Ctrl+N New record</span>
          <span>Ctrl+F Search</span>
        </footer>
      </section>
    </div>
  );
}
