import { createContext, useContext, useState, type ReactNode } from 'react';

export type Language = 'en' | 'sw';

const STORAGE_KEY = 'tumsda-language';

const TRANSLATIONS: Record<Language, Record<string, string>> = {
  en: {
    'app.title': 'TUMSDA',
    'app.subtitle': 'Church Management',
    'nav.group.Home': 'Home',
    'nav.group.People': 'People',
    'nav.group.Money': 'Money',
    'nav.group.Activities': 'Activities',
    'nav.group.Resources': 'Resources',
    'nav.group.Insights': 'Insights',
    'nav.group.System': 'System',
    'nav.overview': 'Overview',
    'nav.membership': 'Members',
    'nav.ministries': 'Ministries',
    'nav.giving': 'Giving',
    'nav.finance': 'Accounts & Ledger',
    'nav.expenses': 'Expenses',
    'nav.attendance': 'Attendance',
    'nav.events': 'Events',
    'nav.assets': 'Assets',
    'nav.documents': 'Documents',
    'nav.website': 'Website Pages',
    'nav.reports': 'Reports',
    'nav.audit': 'Activity Log',
    'nav.administration': 'Users & Access',
    'nav.settings': 'Settings',
    'nav.search': 'Find a page…',
    'topbar.connected': 'Connected',
    'topbar.offline': 'Offline',
    'topbar.checking': 'Connecting…',
    'topbar.palette': 'Quick jump (Ctrl+K)',
    'topbar.signout': 'Sign out',
    'common.refresh': 'Refresh',
    'common.cancel': 'Cancel',
    'common.save': 'Save',
    'common.saving': 'Saving…',
    'common.close': 'Close',
    'common.search': 'Search…',
    'common.retry': 'Try again',
    'common.undo': 'Undo',
    'common.apply': 'Apply',
    'common.clear': 'Clear',
    'common.delete': 'Archive',
    'common.edit': 'Edit',
    'common.actions': 'Actions',
    'palette.placeholder': 'Jump to a workspace or run an action…',
    'palette.empty': 'No matching pages or actions.',
    'settings.language': 'Language',
    'settings.theme': 'Color theme',
    'settings.density': 'Table density',
  },
  sw: {
    'app.title': 'TUMSDA',
    'app.subtitle': 'Usimamizi wa Kanisa',
    'nav.group.Home': 'Mwanzo',
    'nav.group.People': 'Watu',
    'nav.group.Money': 'Fedha',
    'nav.group.Activities': 'Shughuli',
    'nav.group.Resources': 'Rasilimali',
    'nav.group.Insights': 'Ripoti',
    'nav.group.System': 'Mfumo',
    'nav.overview': 'Muhtasari',
    'nav.membership': 'Washiriki',
    'nav.ministries': 'Idara na Vikundi',
    'nav.giving': 'Zaka na Sadaka',
    'nav.finance': 'Akaunti na Leja',
    'nav.expenses': 'Matumizi',
    'nav.attendance': 'Mahudhurio',
    'nav.events': 'Matukio',
    'nav.assets': 'Mali za Kanisa',
    'nav.documents': 'Nyaraka',
    'nav.website': 'Kurasa za Tovuti',
    'nav.reports': 'Ripoti na Takwimu',
    'nav.audit': 'Kumbukumbu za Matumizi',
    'nav.administration': 'Watumiaji na Ruhusa',
    'nav.settings': 'Mipangilio',
    'nav.search': 'Tafuta ukurasa…',
    'topbar.connected': 'Imeunganishwa',
    'topbar.offline': 'Haipatikani',
    'topbar.checking': 'Inaunganisha…',
    'topbar.palette': 'Ruka haraka (Ctrl+K)',
    'topbar.signout': 'Ondoka',
    'common.refresh': 'Onyesha upya',
    'common.cancel': 'Ghairi',
    'common.save': 'Hifadhi',
    'common.saving': 'Inahifadhi…',
    'common.close': 'Funga',
    'common.search': 'Tafuta…',
    'common.retry': 'Jaribu tena',
    'common.undo': 'Rejesha',
    'common.apply': 'Tumia',
    'common.clear': 'Futa',
    'common.delete': 'Hifadhi kumbukumbu',
    'common.edit': 'Hariri',
    'common.actions': 'Vitendo',
    'palette.placeholder': 'Nenda kwenye ukurasa au fanya kitendo…',
    'palette.empty': 'Hakuna kurasa au vitendo vinavyolingana.',
    'settings.language': 'Lugha',
    'settings.theme': 'Mandhari ya rangi',
    'settings.density': 'Mpangilio wa jedwali',
  },
};

interface I18nContextValue {
  language: Language;
  setLanguage: (lang: Language) => void;
  t: (key: string, fallback?: string) => string;
}

const I18nContext = createContext<I18nContextValue>({
  language: 'en',
  setLanguage: () => {},
  t: (key, fallback) => TRANSLATIONS.en[key] ?? fallback ?? key,
});

export function I18nProvider({ children }: { children: ReactNode }) {
  const [language, setLanguageState] = useState<Language>(() =>
    localStorage.getItem(STORAGE_KEY) === 'sw' ? 'sw' : 'en',
  );

  const setLanguage = (next: Language) => {
    setLanguageState(next);
    localStorage.setItem(STORAGE_KEY, next);
  };

  const t = (key: string, fallback?: string) =>
    TRANSLATIONS[language][key] ?? TRANSLATIONS.en[key] ?? fallback ?? key;

  return (
    <I18nContext.Provider value={{ language, setLanguage, t }}>
      {children}
    </I18nContext.Provider>
  );
}

export function useI18n() {
  return useContext(I18nContext);
}
