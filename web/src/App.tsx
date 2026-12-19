import { Box, CircularProgress } from '@mui/material';
import { useQuery } from '@tanstack/react-query';
import { Suspense, lazy, useEffect, type ReactNode } from 'react';
import { Navigate, Route, Routes } from 'react-router';
import { get } from './api/client';
import { useAuth, type Me } from './auth/auth';
import { Shell } from './components/Shell';
import { CallbackPage, LoginPage } from './pages/AuthPages';

const ApplicationsPage = lazy(() => import('./pages/ApplicationsPage').then((m) => ({ default: m.ApplicationsPage })));

const ApprovalsPage = lazy(() => import('./pages/ApprovalsPage').then((m) => ({ default: m.ApprovalsPage })));

const AuditPage = lazy(() => import('./pages/AuditPage').then((m) => ({ default: m.AuditPage })));

const DashboardPage = lazy(() => import('./pages/DashboardPage').then((m) => ({ default: m.DashboardPage })));

const GovernancePage = lazy(() => import('./pages/GovernancePage').then((m) => ({ default: m.GovernancePage })));

const IdentitiesPage = lazy(() => import('./pages/IdentitiesPage').then((m) => ({ default: m.IdentitiesPage })));

const IdentityDetailPage = lazy(() => import('./pages/IdentitiesPage').then((m) => ({ default: m.IdentityDetailPage })));

const MyAccessPage = lazy(() => import('./pages/MyAccessPage').then((m) => ({ default: m.MyAccessPage })));

const PlatformPage = lazy(() => import('./pages/PlatformPage').then((m) => ({ default: m.PlatformPage })));

const ProfilePage = lazy(() => import('./pages/ProfilePage').then((m) => ({ default: m.ProfilePage })));

const ProvisioningPage = lazy(() => import('./pages/ProvisioningPage').then((m) => ({ default: m.ProvisioningPage })));

const ReportsPage = lazy(() => import('./pages/ReportsPage').then((m) => ({ default: m.ReportsPage })));

const ReviewsPage = lazy(() => import('./pages/ReviewsPage').then((m) => ({ default: m.ReviewsPage })));

const RiskPage = lazy(() => import('./pages/RiskPage').then((m) => ({ default: m.RiskPage })));

const RolesPage = lazy(() => import('./pages/RolesPage').then((m) => ({ default: m.RolesPage })));

const SecurityPage = lazy(() => import('./pages/SecurityPage').then((m) => ({ default: m.SecurityPage })));

const TenantPage = lazy(() => import('./pages/TenantPage').then((m) => ({ default: m.TenantPage })));

function Loading() {
  return (
    <Box sx={{ display: 'flex', justifyContent: 'center', mt: 10 }}>
      <CircularProgress aria-label="Loading" />
    </Box>
  );
}

/** Loads the caller's identity and server-computed permissions once signed in. */
function Authenticated({ children }: { children: ReactNode }) {
  const { config, setProfile } = useAuth();
  const operator = config?.slug === 'platform';
  const profile = useQuery({
    queryKey: ['profile', config?.slug],
    queryFn: async () => {
      if (operator) return { me: null, permissions: [] as string[] };
      const [me, access] = await Promise.all([get<Me>('/me'), get<{ permissions: string[] }>('/me/access')]);
      return { me, permissions: access.permissions };
    },
  });
  useEffect(() => {
    if (profile.data) setProfile(profile.data.me, profile.data.permissions, operator);
  }, [profile.data, operator, setProfile]);
  if (profile.isLoading || !profile.data) return <Loading />;
  return <>{children}</>;
}

export function App() {
  const { ready, user, restore } = useAuth();
  useEffect(() => {
    void restore();
  }, [restore]);
  if (!ready) return <Loading />;
  return (
    <Routes>
      <Route path="/auth/callback" element={<CallbackPage />} />
      {!user ? (
        <Route path="*" element={<LoginPage />} />
      ) : (
        <Route
          path="*"
          element={
            <Authenticated>
              <Shell>
                <Suspense fallback={<Loading />}>
                <Routes>
                  <Route path="/" element={<DashboardPage />} />
                  <Route path="/profile" element={<ProfilePage />} />
                  <Route path="/my-access" element={<MyAccessPage />} />
                  <Route path="/security" element={<SecurityPage />} />
                  <Route path="/approvals" element={<ApprovalsPage />} />
                  <Route path="/reviews" element={<ReviewsPage />} />
                  <Route path="/identities" element={<IdentitiesPage />} />
                  <Route path="/identities/:id" element={<IdentityDetailPage />} />
                  <Route path="/roles" element={<RolesPage />} />
                  <Route path="/applications" element={<ApplicationsPage />} />
                  <Route path="/applications/:id" element={<ApplicationsPage />} />
                  <Route path="/governance" element={<GovernancePage />} />
                  <Route path="/provisioning" element={<ProvisioningPage />} />
                  <Route path="/security-ops" element={<RiskPage />} />
                  <Route path="/audit" element={<AuditPage />} />
                  <Route path="/reports" element={<ReportsPage />} />
                  <Route path="/tenant" element={<TenantPage />} />
                  <Route path="/platform" element={<PlatformPage />} />
                  <Route path="*" element={<Navigate to="/" replace />} />
                </Routes>
                </Suspense>
              </Shell>
            </Authenticated>
          }
        />
      )}
    </Routes>
  );
}
