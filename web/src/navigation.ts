/** Navigation is derived from the same permission catalog the API enforces; it is a convenience, not security. */
export interface NavItem {
  path: string;
  label: string;
  section: 'Self-service' | 'Approver' | 'Administration' | 'Platform';
  anyOf?: string[];
  operator?: boolean;
}

export const NAV: NavItem[] = [
  { path: '/', label: 'Dashboard', section: 'Self-service' },
  { path: '/profile', label: 'My profile & privacy', section: 'Self-service' },
  { path: '/my-access', label: 'My access', section: 'Self-service' },
  { path: '/security', label: 'Sessions, devices & keys', section: 'Self-service' },
  { path: '/approvals', label: 'Approvals', section: 'Approver' },
  { path: '/reviews', label: 'Access reviews', section: 'Approver' },
  { path: '/identities', label: 'Identities', section: 'Administration', anyOf: ['identity:read'] },
  { path: '/roles', label: 'Roles & policies', section: 'Administration', anyOf: ['role:read'] },
  { path: '/applications', label: 'Applications', section: 'Administration', anyOf: ['application:read'] },
  { path: '/governance', label: 'Governance', section: 'Administration', anyOf: ['governance:read', 'review:manage'] },
  { path: '/provisioning', label: 'Provisioning', section: 'Administration', anyOf: ['provisioning:manage'] },
  { path: '/security-ops', label: 'Risk & alerts', section: 'Administration', anyOf: ['risk:manage'] },
  { path: '/audit', label: 'Audit log', section: 'Administration', anyOf: ['audit:read'] },
  { path: '/reports', label: 'Reports', section: 'Administration', anyOf: ['report:read'] },
  { path: '/tenant', label: 'Tenant settings', section: 'Administration', anyOf: ['tenant:admin'] },
  { path: '/platform', label: 'Tenants', section: 'Platform', operator: true },
];

export function visible(item: NavItem, can: (...p: string[]) => boolean, operator: boolean): boolean {
  if (operator) return !!item.operator;
  if (item.operator) return false;
  return !item.anyOf || can(...item.anyOf);
}
