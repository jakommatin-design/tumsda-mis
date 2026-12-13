export const CHURCH_CURRENCY = 'KES';

export const FUND_OPTIONS = [
  'Tithe',
  'Combined Offering',
  'Local Church Budget',
  'Building Fund',
  'Missions',
  'Welfare & Benevolence',
  'Youth Ministry',
  'Sabbath School',
  'Other',
] as const;

export const EXPENSE_CATEGORIES = [
  'Utilities',
  'Maintenance & Repairs',
  'Ministry Supplies',
  'Welfare & Benevolence',
  'Travel & Transport',
  'Equipment & Sound',
  'Administration',
  'Events & Hospitality',
  'Other',
] as const;

export const ASSET_CATEGORIES = [
  'Audio & Visual',
  'Furniture & Seating',
  'Musical Instruments',
  'IT & Office Equipment',
  'Vehicles',
  'Buildings & Grounds',
  'Kitchen & Hospitality',
  'Other',
] as const;

export const EVENT_CATEGORIES = [
  'Worship Service',
  'Prayer Meeting',
  'Board & Business',
  'Youth & Pathfinder',
  'Ministry Activity',
  'Training & Seminar',
  'Outreach & Evangelism',
  'Other',
] as const;

export const DOCUMENT_CATEGORIES = [
  { value: 'GOVERNANCE', label: 'Governance & Minutes' },
  { value: 'BAPTISM_RECORD', label: 'Baptism Record' },
  { value: 'FINANCIAL_RECORD', label: 'Financial Record' },
  { value: 'MINISTRY_RECORD', label: 'Ministry Plan' },
  { value: 'ROSTER', label: 'Roster' },
  { value: 'BUDGET', label: 'Budget' },
  { value: 'POLICY_LEGAL', label: 'Policy & Legal' },
  { value: 'OTHER', label: 'Other' },
] as const;

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'] as const;

export function formatDate(value: string | Date | null | undefined): string {
  if (!value) return '—';
  const parsed = typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
    ? new Date(`${value}T12:00:00`)
    : new Date(value);
  if (Number.isNaN(parsed.getTime())) return String(value);
  const day = String(parsed.getDate()).padStart(2, '0');
  const month = MONTHS[parsed.getMonth()];
  const year = parsed.getFullYear();
  return `${day} ${month} ${year}`;
}

export function formatDateTime(value: string | Date | null | undefined): string {
  if (!value) return '—';
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return String(value);
  const datePart = formatDate(parsed);
  const hours = String(parsed.getHours()).padStart(2, '0');
  const minutes = String(parsed.getMinutes()).padStart(2, '0');
  return `${datePart}, ${hours}:${minutes}`;
}

export function formatAmount(amount: string | number | null | undefined, currency = CHURCH_CURRENCY): string {
  if (amount === null || amount === undefined || amount === '') return '—';
  const raw = typeof amount === 'number' ? amount.toFixed(2) : String(amount).trim();
  const [whole, fraction = '00'] = raw.split('.');
  const sign = whole.startsWith('-') ? '-' : '';
  const absWhole = sign ? whole.slice(1) : whole;
  const grouped = absWhole.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  const code = (currency || CHURCH_CURRENCY).toUpperCase();
  return `${code} ${sign}${grouped}.${fraction.padEnd(2, '0').slice(0, 2)}`;
}

export function todayLocal(): string {
  const date = new Date();
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

const STATUS_LABELS: Record<string, string> = {
  ACTIVE: 'Active',
  ARCHIVED: 'Archived',
  BAPTIZED: 'Baptized',
  NOT_BAPTIZED: 'Not baptized',
  UNCONFIRMED: 'Unconfirmed',
  RECEIPT: 'Receipt',
  REVERSAL: 'Reversal',
  REVERSED: 'Reversed',
  CASH: 'Cash',
  BANK_TRANSFER: 'Bank transfer',
  MOBILE_MONEY: 'M-Pesa / Mobile',
  CHEQUE: 'Cheque',
  OTHER: 'Other',
  DRAFT: 'Draft',
  SCHEDULED: 'Scheduled',
  CANCELLED: 'Cancelled',
  COMPLETED: 'Completed',
  POSTED: 'Posted',
  PENDING: 'Pending',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
  PAID: 'Paid',
  PRESENT: 'Present',
  ABSENT: 'Absent',
  EXCUSED: 'Excused',
  NEW: 'New',
  GOOD: 'Good',
  NEEDS_REPAIR: 'Needs repair',
  RETIRED: 'Retired',
  PUBLISHED: 'Published',
  ASSET: 'Asset',
  LIABILITY: 'Liability',
  EQUITY: 'Equity',
  INCOME: 'Income',
  EXPENSE: 'Expense',
  MINISTRY: 'Ministry',
  DEPARTMENT: 'Department',
  FUND_CREDIT: 'Giving fund',
  PAYMENT_METHOD_ASSET: 'Payment account',
  EXPENSE_CATEGORY_DEBIT: 'Expense category',
  HOME: 'Home',
  ABOUT: 'About',
  MINISTRIES: 'Ministries',
  EVENTS: 'Events',
  GIVING: 'Giving',
  CONTACT: 'Contact',
  NEWS: 'News',
  STANDARD: 'Standard page',
  TEXT: 'Story / text',
  HIGHLIGHT: 'Image highlight',
  IMAGE: 'Image feature',
  CALL_TO_ACTION: 'Call to action',
  QUOTE: 'Testimony / quote',
  GOVERNANCE: 'Governance & Minutes',
  BAPTISM_RECORD: 'Baptism Record',
  FINANCIAL_RECORD: 'Financial Record',
  MINISTRY_RECORD: 'Ministry Plan',
  ROSTER: 'Roster',
  BUDGET: 'Budget',
  POLICY_LEGAL: 'Policy & Legal',
  MEETING_MINUTES: 'Meeting Minutes',
  UNMATCHED: 'Unmatched',
  MATCHED: 'Matched',
  IGNORED: 'Ignored',
  PERIOD_CLOSED: 'Period closed',
  PERIOD_REOPENED: 'Period reopened',
  MEMBER_PII_REVEALED: 'Contact details revealed',
};

export function maskPhone(value: string | null | undefined): string {
  if (!value || !value.trim()) return 'Not provided';
  const clean = value.trim();
  const tail = clean.length <= 4 ? clean : clean.slice(-4);
  return `••• ${tail}`;
}

export function maskIdNumber(value: string | null | undefined): string {
  if (!value || !value.trim()) return 'Not assigned';
  const clean = value.trim();
  if (clean.length <= 3) return `••${clean}`;
  return `•••${clean.slice(-3)}`;
}

export function humanizeLabel(value: string | null | undefined, fallback = '—'): string {
  if (!value) return fallback;
  if (STATUS_LABELS[value]) return STATUS_LABELS[value];
  return value
    .toLowerCase()
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (char) => char.toUpperCase());
}
