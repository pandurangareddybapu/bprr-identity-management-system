import { fireEvent, render, screen } from '@testing-library/react';
import { LoginPage } from './AuthPages';

describe('LoginPage', () => {
  it('requires an organisation before continuing and reports unknown tenants', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 404 })));
    render(<LoginPage />);
    const button = screen.getByRole('button', { name: 'Continue' });
    expect(button).toBeDisabled();
    fireEvent.change(screen.getByLabelText(/Organisation/), { target: { value: 'nope' } });
    fireEvent.click(button);
    expect(await screen.findByText('Organisation not found or not active')).toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});
