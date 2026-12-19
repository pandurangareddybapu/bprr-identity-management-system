import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { z } from 'zod';
import { FormDialog } from './FormDialog';

describe('FormDialog', () => {
  it('validates with the schema before submitting and passes parsed values', async () => {
    const onSubmit = vi.fn().mockResolvedValue(undefined);
    render(
      <FormDialog
        open
        title="Test"
        schema={z.object({ name: z.string().min(3, 'Too short'), days: z.coerce.number().int().min(1) })}
        defaults={{ name: '', days: 1 }}
        fields={[{ name: 'name', label: 'Name' }, { name: 'days', label: 'Days', type: 'number' }]}
        onClose={() => undefined}
        onSubmit={onSubmit}
      />,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Too short')).toBeInTheDocument();
    expect(onSubmit).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Alice' } });
    fireEvent.change(screen.getByLabelText('Days'), { target: { value: '5' } });
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() => expect(onSubmit).toHaveBeenCalledWith({ name: 'Alice', days: 5 }));
  });

  it('shows server errors without closing', async () => {
    const onClose = vi.fn();
    render(
      <FormDialog open title="Test" schema={z.object({ name: z.string() })} defaults={{ name: 'x' }}
        fields={[{ name: 'name', label: 'Name' }]} onClose={onClose}
        onSubmit={() => Promise.reject(new Error('Username is already in use'))} />,
    );
    fireEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Username is already in use')).toBeInTheDocument();
    expect(onClose).not.toHaveBeenCalled();
  });
});
