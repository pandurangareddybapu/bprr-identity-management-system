import MenuIcon from '@mui/icons-material/Menu';
import NotificationsIcon from '@mui/icons-material/Notifications';
import {
  AppBar, Badge, Box, Button, Divider, Drawer, IconButton, List, ListItemButton, ListItemText, ListSubheader,
  Menu, MenuItem, Toolbar, Typography, useMediaQuery, useTheme,
} from '@mui/material';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { Link, useLocation } from 'react-router';
import { get, post, type Page } from '../api/client';
import { useAuth } from '../auth/auth';
import { NAV, visible } from '../navigation';
import { fmt } from './common';

const WIDTH = 260;

interface InApp {
  id: string;
  body: string;
  link?: string;
  createdAt: string;
  readAt?: string;
}

export function Shell({ children }: { children: ReactNode }) {
  const theme = useTheme();
  const desktop = useMediaQuery(theme.breakpoints.up('md'));
  const [open, setOpen] = useState(false);
  const { config, me, can, platformOperator, logout } = useAuth();
  const location = useLocation();
  const items = NAV.filter((n) => visible(n, can, platformOperator));
  const sections = [...new Set(items.map((i) => i.section))];

  const drawer = (
    <nav aria-label="Main">
      <Toolbar />
      {sections.map((s) => (
        <List key={s} subheader={<ListSubheader>{s}</ListSubheader>} dense>
          {items.filter((i) => i.section === s).map((i) => (
            <ListItemButton
              key={i.path}
              component={Link}
              to={i.path}
              selected={i.path === '/' ? location.pathname === '/' : location.pathname.startsWith(i.path)}
              onClick={() => setOpen(false)}
            >
              <ListItemText primary={i.label} />
            </ListItemButton>
          ))}
        </List>
      ))}
    </nav>
  );

  return (
    <Box sx={{ display: 'flex' }}>
      <AppBar position="fixed" sx={{ zIndex: (t) => t.zIndex.drawer + 1 }}>
        <Toolbar>
          {!desktop && (
            <IconButton color="inherit" edge="start" aria-label="Open navigation" onClick={() => setOpen(true)}>
              <MenuIcon />
            </IconButton>
          )}
          <Typography variant="h6" sx={{ flexGrow: 1 }} noWrap>
            BPRR Identity · {config?.name}
          </Typography>
          {!platformOperator && <NotificationBell />}
          <UserMenu name={me?.displayName ?? 'Platform operator'} onLogout={logout} accountUrl={`${config?.issuer}/account`} />
        </Toolbar>
      </AppBar>
      <Drawer
        variant={desktop ? 'permanent' : 'temporary'}
        open={desktop || open}
        onClose={() => setOpen(false)}
        sx={{ width: WIDTH, flexShrink: 0, '& .MuiDrawer-paper': { width: WIDTH, boxSizing: 'border-box' } }}
      >
        {drawer}
      </Drawer>
      <Box component="main" sx={{ flexGrow: 1, p: { xs: 2, md: 3 }, minWidth: 0 }}>
        <Toolbar />
        {children}
      </Box>
    </Box>
  );
}

function UserMenu({ name, onLogout, accountUrl }: { name: string; onLogout: () => void; accountUrl: string }) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  return (
    <>
      <Button color="inherit" onClick={(e) => setAnchor(e.currentTarget)} aria-haspopup="menu">{name}</Button>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)}>
        <MenuItem component="a" href={accountUrl} target="_blank" rel="noopener noreferrer">
          Password, MFA &amp; passkeys
        </MenuItem>
        <Divider />
        <MenuItem onClick={onLogout}>Sign out</MenuItem>
      </Menu>
    </>
  );
}

function NotificationBell() {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const qc = useQueryClient();
  const unread = useQuery({ queryKey: ['unread'], queryFn: () => get<{ unread: number }>('/me/notifications/unread-count'), refetchInterval: 60_000 });
  const list = useQuery({ queryKey: ['notifications'], queryFn: () => get<Page<InApp>>('/me/notifications'), enabled: !!anchor });
  return (
    <>
      <IconButton color="inherit" aria-label="Notifications" onClick={(e) => setAnchor(e.currentTarget)}>
        <Badge badgeContent={unread.data?.unread ?? 0} color="error"><NotificationsIcon /></Badge>
      </IconButton>
      <Menu anchorEl={anchor} open={!!anchor} onClose={() => setAnchor(null)} slotProps={{ paper: { sx: { maxWidth: 420 } } }}>
        {list.data?.items.length === 0 && <MenuItem disabled>No notifications</MenuItem>}
        {list.data?.items.map((n) => (
          <MenuItem
            key={n.id}
            sx={{ whiteSpace: 'normal', fontWeight: n.readAt ? 400 : 600 }}
            onClick={async () => {
              await post(`/me/notifications/${n.id}/read`);
              await qc.invalidateQueries({ queryKey: ['unread'] });
              await qc.invalidateQueries({ queryKey: ['notifications'] });
            }}
          >
            <ListItemText primary={n.body} secondary={fmt(n.createdAt)} />
          </MenuItem>
        ))}
      </Menu>
    </>
  );
}
