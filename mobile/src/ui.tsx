import { useState, type ReactNode } from 'react';
import {
  ActivityIndicator, Modal, Pressable, RefreshControl, ScrollView, StyleSheet, Text, TextInput, View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

export const colors = { primary: '#0b4f8a', danger: '#c62828', success: '#2e7d32', muted: '#5f6b7a', border: '#dde3ea', bg: '#f5f7fa' };

export function Screen({ children, refreshing, onRefresh }: { children: ReactNode; refreshing?: boolean; onRefresh?: () => void }) {
  return (
    <SafeAreaView style={styles.safe} edges={['left', 'right']}>
      <ScrollView contentContainerStyle={styles.scroll}
        refreshControl={onRefresh ? <RefreshControl refreshing={!!refreshing} onRefresh={onRefresh} /> : undefined}>
        {children}
      </ScrollView>
    </SafeAreaView>
  );
}

export function Card({ children }: { children: ReactNode }) {
  return <View style={styles.card}>{children}</View>;
}

export function Title({ children }: { children: ReactNode }) {
  return <Text style={styles.title} accessibilityRole="header">{children}</Text>;
}

export function Muted({ children }: { children: ReactNode }) {
  return <Text style={styles.muted}>{children}</Text>;
}

export function Button({ label, onPress, kind = 'primary', disabled }: {
  label: string; onPress: () => void; kind?: 'primary' | 'danger' | 'outline'; disabled?: boolean;
}) {
  const bg = kind === 'primary' ? colors.primary : kind === 'danger' ? colors.danger : 'transparent';
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} disabled={disabled} onPress={onPress}
      style={({ pressed }) => [styles.button, { backgroundColor: bg, opacity: disabled ? 0.5 : pressed ? 0.8 : 1 },
        kind === 'outline' && styles.outline]}>
      <Text style={[styles.buttonText, kind === 'outline' && { color: colors.primary }]}>{label}</Text>
    </Pressable>
  );
}

export function Badge({ value }: { value: string }) {
  const color = /ACTIVE|APPROVED|FULFILLED|GRANTED/.test(value) ? colors.success
    : /REJECT|FAIL|HIGH|CRITICAL|LOCKED/.test(value) ? colors.danger : colors.muted;
  return <Text style={[styles.badge, { color, borderColor: color }]}>{value.replaceAll('_', ' ')}</Text>;
}

export function ErrorText({ error }: { error: string | null | undefined }) {
  if (!error) return null;
  return <Text style={styles.error} accessibilityRole="alert">{error}</Text>;
}

export function Loading() {
  return <ActivityIndicator style={{ marginTop: 32 }} accessibilityLabel="Loading" />;
}

export const fmt = (iso?: string | null) => (iso ? new Date(iso).toLocaleString() : '—');

/** Modal asking for a comment; `required` forces a non-empty value (e.g. rejection reasons). */
export function CommentModal({ visible, title, required, confirmLabel, danger, onCancel, onConfirm }: {
  visible: boolean; title: string; required?: boolean; confirmLabel: string; danger?: boolean;
  onCancel: () => void; onConfirm: (comment: string) => Promise<void>;
}) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const close = () => { setText(''); setError(null); onCancel(); };
  return (
    <Modal visible={visible} transparent animationType="slide" onRequestClose={close}>
      <View style={styles.backdrop}>
        <View style={styles.sheet}>
          <Title>{title}</Title>
          <ErrorText error={error} />
          <TextInput style={[styles.input, { minHeight: 80 }]} multiline value={text} onChangeText={setText}
            placeholder={required ? 'Reason (required)' : 'Comment (optional)'} accessibilityLabel="Comment" />
          <View style={styles.row}>
            <Button label="Cancel" kind="outline" onPress={close} />
            <Button label={confirmLabel} kind={danger ? 'danger' : 'primary'} disabled={busy || (required && !text.trim())}
              onPress={async () => {
                setBusy(true);
                setError(null);
                try {
                  await onConfirm(text.trim());
                  setText('');
                } catch (e) {
                  setError(e instanceof Error ? e.message : 'Failed');
                } finally {
                  setBusy(false);
                }
              }} />
          </View>
        </View>
      </View>
    </Modal>
  );
}

export const styles = StyleSheet.create({
  safe: { flex: 1, backgroundColor: colors.bg },
  scroll: { padding: 16, gap: 12 },
  card: { backgroundColor: 'white', borderRadius: 10, borderWidth: 1, borderColor: colors.border, padding: 14, gap: 6 },
  title: { fontSize: 18, fontWeight: '600', color: '#111' },
  muted: { color: colors.muted },
  button: { paddingVertical: 10, paddingHorizontal: 16, borderRadius: 8, alignItems: 'center', minHeight: 44, justifyContent: 'center' },
  outline: { borderWidth: 1, borderColor: colors.primary },
  buttonText: { color: 'white', fontWeight: '600' },
  badge: { alignSelf: 'flex-start', borderWidth: 1, borderRadius: 12, paddingHorizontal: 8, paddingVertical: 2, fontSize: 12 },
  error: { color: colors.danger },
  input: { borderWidth: 1, borderColor: colors.border, borderRadius: 8, padding: 10, backgroundColor: 'white', fontSize: 16 },
  row: { flexDirection: 'row', gap: 8, justifyContent: 'flex-end', flexWrap: 'wrap' },
  backdrop: { flex: 1, justifyContent: 'flex-end', backgroundColor: 'rgba(0,0,0,0.35)' },
  sheet: { backgroundColor: 'white', padding: 20, gap: 12, borderTopLeftRadius: 16, borderTopRightRadius: 16 },
});
