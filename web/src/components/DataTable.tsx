import { Box, Paper, Table, TableBody, TableCell, TableContainer, TableHead, TablePagination, TableRow, Typography } from '@mui/material';
import type { ReactNode } from 'react';

export interface Column<T> {
  key: string;
  header: string;
  render: (row: T) => ReactNode;
  width?: number | string;
}

interface Props<T> {
  rows: T[] | undefined;
  columns: Column<T>[];
  rowKey: (row: T) => string;
  loading?: boolean;
  empty?: string;
  onRowClick?: (row: T) => void;
  page?: { page: number; size: number; total: number; onChange: (page: number) => void };
}

/** Accessible table with optional server-side pagination. */
export function DataTable<T>({ rows, columns, rowKey, loading, empty, onRowClick, page }: Props<T>) {
  return (
    <Paper variant="outlined">
      <TableContainer>
        <Table size="small">
          <TableHead>
            <TableRow>
              {columns.map((c) => (
                <TableCell key={c.key} sx={{ fontWeight: 600, width: c.width }}>
                  {c.header}
                </TableCell>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {rows?.map((r) => (
              <TableRow
                key={rowKey(r)}
                hover={!!onRowClick}
                onClick={onRowClick ? () => onRowClick(r) : undefined}
                onKeyDown={onRowClick ? (e) => e.key === 'Enter' && onRowClick(r) : undefined}
                tabIndex={onRowClick ? 0 : undefined}
                sx={{ cursor: onRowClick ? 'pointer' : undefined }}
              >
                {columns.map((c) => (
                  <TableCell key={c.key}>{c.render(r)}</TableCell>
                ))}
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
      {!loading && (!rows || rows.length === 0) && (
        <Box sx={{ p: 3 }}>
          <Typography color="text.secondary">{empty ?? 'Nothing to show.'}</Typography>
        </Box>
      )}
      {loading && (
        <Box sx={{ p: 3 }}>
          <Typography color="text.secondary">Loading…</Typography>
        </Box>
      )}
      {page && (
        <TablePagination
          component="div"
          count={page.total}
          page={page.page}
          rowsPerPage={page.size}
          rowsPerPageOptions={[page.size]}
          onPageChange={(_, p) => page.onChange(p)}
        />
      )}
    </Paper>
  );
}
