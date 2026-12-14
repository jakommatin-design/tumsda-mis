import type { LucideIcon } from 'lucide-react';
import {
  BarChart3,
  Building2,
  CalendarDays,
  ClipboardCheck,
  Files,
  Globe2,
  HandCoins,
  LayoutDashboard,
  Mail,
  ReceiptText,
  Settings2,
  ShieldCheck,
  UserCog,
  UsersRound,
  WalletCards,
  Waypoints,
} from 'lucide-react';

export type NavGroup = 'Home' | 'People' | 'Money' | 'Activities' | 'Resources' | 'Insights' | 'System';

export interface NavigationItem {
  id: string;
  labelKey: string;
  label: string;
  group: NavGroup;
  description: string;
  icon: LucideIcon;
  permissions?: string[];
}

export const navigationItems: NavigationItem[] = [
  {
    id: 'overview',
    labelKey: 'nav.overview',
    label: 'Overview',
    group: 'Home',
    description: 'Church summary, readiness checks and daily shortcuts.',
    icon: LayoutDashboard,
  },
  {
    id: 'membership',
    labelKey: 'nav.membership',
    label: 'Members',
    group: 'People',
    description: 'Member directory, contact details, baptism records and photos.',
    icon: UsersRound,
    permissions: ['members.read'],
  },
  {
    id: 'ministries',
    labelKey: 'nav.ministries',
    label: 'Ministries',
    group: 'People',
    description: 'Ministries, departments, leadership assignments and rosters.',
    icon: Waypoints,
    permissions: ['ministries.read', 'ministries.write'],
  },
  {
    id: 'giving',
    labelKey: 'nav.giving',
    label: 'Giving',
    group: 'Money',
    description: 'Record tithes and offerings, review receipts and post reversals.',
    icon: HandCoins,
    permissions: ['giving.read', 'giving.write'],
  },
  {
    id: 'finance',
    labelKey: 'nav.finance',
    label: 'Accounts & Ledger',
    group: 'Money',
    description: 'Chart of accounts, giving/expense mappings, journals and ledger.',
    icon: WalletCards,
    permissions: ['finance.read', 'finance.write', 'finance.post'],
  },
  {
    id: 'expenses',
    labelKey: 'nav.expenses',
    label: 'Expenses',
    group: 'Money',
    description: 'Expense claims, approvals and cash-basis payments.',
    icon: ReceiptText,
    permissions: ['expenses.read', 'expenses.write', 'expenses.approve', 'expenses.pay'],
  },
  {
    id: 'attendance',
    labelKey: 'nav.attendance',
    label: 'Attendance',
    group: 'Activities',
    description: 'Service registers and participation marks.',
    icon: ClipboardCheck,
    permissions: ['attendance.read', 'attendance.write'],
  },
  {
    id: 'events',
    labelKey: 'nav.events',
    label: 'Events',
    group: 'Activities',
    description: 'Church calendar, schedules and venue planning.',
    icon: CalendarDays,
    permissions: ['events.read', 'events.write'],
  },
  {
    id: 'communications',
    labelKey: 'nav.communications',
    label: 'Communications',
    group: 'Activities',
    description: 'Send church-wide or ministry announcements via SMTP Email and SMS.',
    icon: Mail,
    permissions: ['ministries.read', 'members.read', 'users.manage'],
  },
  {
    id: 'assets',
    labelKey: 'nav.assets',
    label: 'Assets',
    group: 'Resources',
    description: 'Church property, equipment register and condition tracking.',
    icon: Building2,
    permissions: ['assets.read', 'assets.write'],
  },
  {
    id: 'documents',
    labelKey: 'nav.documents',
    label: 'Documents',
    group: 'Resources',
    description: 'Protected church files, minutes and certificates.',
    icon: Files,
    permissions: ['documents.read', 'documents.write'],
  },
  {
    id: 'website',
    labelKey: 'nav.website',
    label: 'Website Pages',
    group: 'Resources',
    description: 'Church website page drafts, sections and layouts.',
    icon: Globe2,
    permissions: ['cms.read', 'cms.write', 'cms.publish'],
  },
  {
    id: 'reports',
    labelKey: 'nav.reports',
    label: 'Reports',
    group: 'Insights',
    description: 'Financial and operational summaries with date filters and exports.',
    icon: BarChart3,
    permissions: ['reports.read'],
  },
  {
    id: 'audit',
    labelKey: 'nav.audit',
    label: 'Activity Log',
    group: 'System',
    description: 'Church-scoped audit trail and security events.',
    icon: ShieldCheck,
    permissions: ['audit.read'],
  },
  {
    id: 'administration',
    labelKey: 'nav.administration',
    label: 'Users & Access',
    group: 'System',
    description: 'Staff accounts, roles and granular permissions.',
    icon: UserCog,
    permissions: ['users.manage'],
  },
  {
    id: 'settings',
    labelKey: 'nav.settings',
    label: 'Settings',
    group: 'System',
    description: 'Display theme, language, density and server address.',
    icon: Settings2,
  },
];

export function canAccessNavItem(item: NavigationItem, permissions: string[]): boolean {
  if (!item.permissions || item.permissions.length === 0) return true;
  return item.permissions.some((permission) => permissions.includes(permission));
}
