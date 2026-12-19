import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, waitFor } from '@testing-library/react-native';
import type { ReactNode } from 'react';
import { SafeAreaProvider } from 'react-native-safe-area-context';

jest.mock('../src/api', () => {
  const actual = jest.requireActual('../src/api');
  return { ...actual, api: { get: jest.fn(), post: jest.fn(), put: jest.fn(), del: jest.fn() } };
});
jest.mock('../src/auth/biometrics', () => ({ confirmPresence: jest.fn() }));

import Approvals from '../app/(tabs)/index';
import { api } from '../src/api';
import { confirmPresence } from '../src/auth/biometrics';

const task = { id: 't1', title: 'Access request: Finance Reader for Bob', subjectType: 'ACCESS_REQUEST',
  stage: 'Manager approval', dueAt: new Date(Date.now() + 3_600_000).toISOString() };

async function wrap(ui: ReactNode) {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return await render(<SafeAreaProvider initialMetrics={{ frame: { x: 0, y: 0, width: 390, height: 844 },
    insets: { top: 0, left: 0, right: 0, bottom: 0 } }}><QueryClientProvider client={qc}>{ui}</QueryClientProvider></SafeAreaProvider>);
}

describe('Approvals screen', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    (api.get as jest.Mock).mockResolvedValue({ items: [task], totalItems: 1 });
    (api.post as jest.Mock).mockResolvedValue(undefined);
  });

  it('approves only after local biometric confirmation', async () => {
    (confirmPresence as jest.Mock).mockResolvedValue(true);
    await wrap(<Approvals />);
    await fireEvent.press(await screen.findByLabelText('Approve'));
    await fireEvent.press(screen.getAllByLabelText('Approve').at(-1)!);
    await waitFor(() => expect(api.post).toHaveBeenCalledWith('/approvals/tasks/t1/decision', { approve: true, comment: '' }));
    expect(confirmPresence).toHaveBeenCalledWith('Confirm approval');
  });

  it('does not send the approval when biometric confirmation fails', async () => {
    (confirmPresence as jest.Mock).mockResolvedValue(false);
    await wrap(<Approvals />);
    await fireEvent.press(await screen.findByLabelText('Approve'));
    await fireEvent.press(screen.getAllByLabelText('Approve').at(-1)!);
    expect(await screen.findByText('Approval was not confirmed')).toBeTruthy();
    expect(api.post).not.toHaveBeenCalled();
  });

  it('requires a reason to reject', async () => {
    await wrap(<Approvals />);
    await fireEvent.press(await screen.findByLabelText('Reject'));
    const reject = screen.getAllByLabelText('Reject').at(-1)!;
    expect(reject.props.accessibilityState?.disabled).toBe(true);
    await fireEvent.changeText(screen.getByLabelText('Comment'), 'Not needed for this role');
    await fireEvent.press(screen.getAllByLabelText('Reject').at(-1)!);
    await waitFor(() => expect(api.post).toHaveBeenCalledWith('/approvals/tasks/t1/decision',
      { approve: false, comment: 'Not needed for this role' }));
    expect(confirmPresence).not.toHaveBeenCalled();
  });
});
