import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { ArrowDown, ArrowUp, ArrowUpDown, MoreHorizontal } from 'lucide-react';
import { EmptyState, Skeleton } from './ui';

export interface DataColumn<T> {
  key: string;
  header: string;
  align?: 'left' | 'right';
  numeric?: boolean;
  sortValue?: (row: T) => string | number;
  render: (row: T) => ReactNode;
  width?: string;
}

export interface RowAction<T> {
  label: string;
  icon?: ReactNode;
  danger?: boolean;
  hidden?: (row: T) => boolean;
  onClick: (row: T) => void;
}

export default function DataTable<T>({
  rows,
  columns,
  rowKey,
  loading = false,
  emptyIcon,
  emptyTitle = 'No records yet',
  emptyMessage = 'No matching entries found.',
  emptyAction,
  onRowClick,
  rowActions,
  rowClassName,
  minWidth,
}: {
  rows: T[];
  columns: DataColumn<T>[];
  rowKey: (row: T) => string;
  loading?: boolean;
  emptyIcon: ReactNode;
  emptyTitle?: string;
  emptyMessage?: string;
  emptyAction?: ReactNode;
  onRowClick?: (row: T) => void;
  rowActions?: RowAction<T>[];
  rowClassName?: (row: T) => string;
  minWidth?: number;
}) {
  const [sortKey, setSortKey] = useState<string | null>(null);
  const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('asc');
  const [menuState, setMenuState] = useState<{ rowId: string; x: number; y: number } | null>(null);

  useEffect(() => {
    if (!menuState) return;
    const close = () => setMenuState(null);
    window.addEventListener('mousedown', close);
    window.addEventListener('scroll', close, true);
    return () => {
      window.removeEventListener('mousedown', close);
      window.removeEventListener('scroll', close, true);
    };
  }, [menuState]);

  const sortedRows = useMemo(() => {
    if (!sortKey) return rows;
    const col = columns.find((item) => item.key === sortKey);
    if (!col?.sortValue) return rows;
    const getter = col.sortValue;
    return [...rows].sort((left, right) => {
      const a = getter(left);
      const b = getter(right);
      const cmp =
        typeof a === 'number' && typeof b === 'number'
          ? a - b
          : String(a).localeCompare(String(b), undefined, { numeric: true, sensitivity: 'base' });
      return sortDirection === 'asc' ? cmp : -cmp;
    });
  }, [rows, columns, sortKey, sortDirection]);

  const toggleSort = (column: DataColumn<T>) => {
    if (!column.sortValue) return;
    if (sortKey === column.key) {
      setSortDirection((current) => (current === 'asc' ? 'desc' : 'asc'));
    } else {
      setSortKey(column.key);
      setSortDirection('asc');
    }
  };

  if (loading) {
    return <Skeleton rows={5} variant="table" />;
  }

  if (rows.length === 0) {
    return <EmptyState icon={emptyIcon} title={emptyTitle} message={emptyMessage} action={emptyAction} />;
  }

  const hasActions = Boolean(rowActions && rowActions.length > 0);
  const activeMenuRow = menuState ? sortedRows.find((row) => rowKey(row) === menuState.rowId) : undefined;
  const activeActions = activeMenuRow && rowActions
    ? rowActions.filter((action) => !action.hidden?.(activeMenuRow))
    : [];

  return (
    <div className="ui-table-wrap">
      <table className="ui-table" style={minWidth ? { minWidth: `${minWidth}px` } : undefined}>
        <thead>
          <tr>
            {columns.map((column) => {
              const sortable = Boolean(column.sortValue);
              const isSorted = sortKey === column.key;
              const alignRight = column.align === 'right' || column.numeric;
              return (
                <th
                  key={column.key}
                  className={alignRight ? 'ui-col-right' : undefined}
                  style={column.width ? { width: column.width } : undefined}
                >
                  {sortable ? (
                    <button
                      type="button"
                      className={`ui-sort-btn${isSorted ? ' ui-sort-active' : ''}`}
                      onClick={() => toggleSort(column)}
                    >
                      <span>{column.header}</span>
                      {isSorted ? (
                        sortDirection === 'asc' ? <ArrowUp size={12} /> : <ArrowDown size={12} />
                      ) : (
                        <ArrowUpDown size={12} />
                      )}
                    </button>
                  ) : (
                    column.header
                  )}
                </th>
              );
            })}
            {hasActions && <th className="ui-col-actions"><span className="visually-hidden">Actions</span></th>}
          </tr>
        </thead>
        <tbody>
          {sortedRows.map((row) => {
            const id = rowKey(row);
            const visibleActions = rowActions?.filter((action) => !action.hidden?.(row)) ?? [];
            const customClass = rowClassName?.(row) ?? '';
            return (
              <tr
                key={id}
                className={`${onRowClick ? 'ui-row-clickable ' : ''}${customClass}`.trim()}
                onClick={onRowClick ? () => onRowClick(row) : undefined}
                onContextMenu={
                  visibleActions.length > 0
                    ? (event) => {
                        event.preventDefault();
                        setMenuState({ rowId: id, x: event.clientX, y: event.clientY });
                      }
                    : undefined
                }
              >
                {columns.map((column) => {
                  const classes = [
                    column.align === 'right' || column.numeric ? 'ui-col-right' : '',
                    column.numeric ? 'ui-tabular' : '',
                  ]
                    .filter(Boolean)
                    .join(' ');
                  return (
                    <td key={column.key} className={classes || undefined}>
                      {column.render(row)}
                    </td>
                  );
                })}
                {hasActions && (
                  <td className="ui-col-actions" onClick={(event) => event.stopPropagation()}>
                    {visibleActions.length > 0 && (
                      <button
                        type="button"
                        className="icon-button"
                        aria-label="Row actions"
                        onClick={(event) => {
                          const rect = event.currentTarget.getBoundingClientRect();
                          setMenuState({
                            rowId: id,
                            x: rect.right,
                            y: rect.bottom + 4,
                          });
                        }}
                      >
                        <MoreHorizontal size={16} />
                      </button>
                    )}
                  </td>
                )}
              </tr>
            );
          })}
        </tbody>
      </table>
      {menuState && activeMenuRow && activeActions.length > 0 && (
        <div
          className="ui-context-menu"
          style={{
            top: `${Math.min(menuState.y, window.innerHeight - 160)}px`,
            left: `${Math.min(Math.max(12, menuState.x - 160), window.innerWidth - 190)}px`,
          }}
          role="menu"
          onMouseDown={(event) => event.stopPropagation()}
        >
          {activeActions.map((action) => (
            <button
              type="button"
              role="menuitem"
              key={action.label}
              className={`ui-context-item${action.danger ? ' ui-context-item-danger' : ''}`}
              onClick={() => {
                setMenuState(null);
                action.onClick(activeMenuRow);
              }}
            >
              {action.icon}
              <span>{action.label}</span>
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
