import { Tabs } from 'expo-router/tabs';
import { useSession } from '../../src/auth/session';

export default function TabsLayout() {
  const tenant = useSession((s) => s.tenant);
  return (
    <Tabs screenOptions={{ headerTitle: tenant?.name ?? 'BPRR Identity', tabBarActiveTintColor: '#0b4f8a' }}>
      <Tabs.Screen name="index" options={{ title: 'Approvals', tabBarLabel: 'Approvals' }} />
      <Tabs.Screen name="reviews" options={{ title: 'Reviews', tabBarLabel: 'Reviews' }} />
      <Tabs.Screen name="access" options={{ title: 'My access', tabBarLabel: 'Access' }} />
      <Tabs.Screen name="account" options={{ title: 'Account', tabBarLabel: 'Account' }} />
    </Tabs>
  );
}
