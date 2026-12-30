import { createBrowserRouter } from 'react-router-dom';
import { AppLayout } from '@/layouts/AppLayout';
import { AuthLayout } from '@/layouts/AuthLayout';
import { RequireAuth } from '@/features/auth/components/SessionGate';
import { LoginPage } from '@/features/auth/pages/LoginPage';
import { RegisterPage } from '@/features/auth/pages/RegisterPage';
import { ForgotPasswordPage } from '@/features/auth/pages/ForgotPasswordPage';
import { ResetPasswordPage } from '@/features/auth/pages/ResetPasswordPage';
import { OverviewPage } from '@/features/overview/OverviewPage';
import { WhatsAppPage } from '@/features/whatsapp/WhatsAppPage';
import { SettingsPage } from '@/features/settings/SettingsPage';
import { GroupsPage } from '@/features/groups/GroupsPage';
import { OffersPage } from '@/features/offers/OffersPage';
import { CouponsPage } from '@/features/offers/CouponsPage';
import { CampaignsPage } from '@/features/campaigns/CampaignsPage';
import { SchedulesPage } from '@/features/campaigns/SchedulesPage';
import { HistoryPage } from '@/features/campaigns/HistoryPage';
import { GroupLinksPage } from '@/features/grouplinks/GroupLinksPage';
import { LazyReportsPage } from '@/features/reports/LazyReportsPage';
import { PendingModulePage } from '@/pages/PendingModulePage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { NAV_ITEMS } from '@/shared/config/navigation';

/** Páginas já implementadas; os demais itens do menu exibem "ainda não disponível". */
const IMPLEMENTED: Record<string, React.ReactNode> = {
  whatsapp: <WhatsAppPage />,
  groups: <GroupsPage />,
  links: <GroupLinksPage />,
  offers: <OffersPage />,
  coupons: <CouponsPage />,
  campaigns: <CampaignsPage />,
  schedules: <SchedulesPage />,
  history: <HistoryPage />,
  reports: <LazyReportsPage />,
  settings: <SettingsPage />,
};

export const router = createBrowserRouter([
  {
    element: <AuthLayout />,
    children: [
      { path: '/entrar', element: <LoginPage /> },
      { path: '/cadastro', element: <RegisterPage /> },
      { path: '/esqueci-senha', element: <ForgotPasswordPage /> },
      { path: '/redefinir-senha', element: <ResetPasswordPage /> },
    ],
  },
  {
    path: '/',
    element: (
      <RequireAuth>
        <AppLayout />
      </RequireAuth>
    ),
    children: [
      { index: true, element: <OverviewPage /> },
      ...NAV_ITEMS.filter((item) => item.path !== '/').map((item) => ({
        path: item.path.slice(1),
        element: IMPLEMENTED[item.key] ?? <PendingModulePage item={item} />,
      })),
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]);
