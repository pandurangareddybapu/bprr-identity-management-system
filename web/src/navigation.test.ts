import { NAV, visible } from './navigation';

describe('navigation visibility', () => {
  const can = (granted: string[]) => (...p: string[]) => p.some((x) => granted.includes(x));

  it('shows only self-service and approver items to a user without permissions', () => {
    const items = NAV.filter((n) => visible(n, can([]), false)).map((n) => n.section);
    expect(new Set(items)).toEqual(new Set(['Self-service', 'Approver']));
  });

  it('shows administration items only for matching permissions', () => {
    const items = NAV.filter((n) => visible(n, can(['audit:read']), false)).map((n) => n.path);
    expect(items).toContain('/audit');
    expect(items).not.toContain('/identities');
  });

  it('platform operators see only platform items', () => {
    const items = NAV.filter((n) => visible(n, can(['identity:read']), true)).map((n) => n.path);
    expect(items).toEqual(['/platform']);
  });
});
