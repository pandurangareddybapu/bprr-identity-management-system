import { zodResolver } from '@hookform/resolvers/zod';
import {
  Button, Checkbox, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, MenuItem, Stack, TextField,
} from '@mui/material';
import { useState } from 'react';
import { Controller, useForm, type DefaultValues, type FieldValues, type Path } from 'react-hook-form';
import type { z } from 'zod';
import { ErrorAlert } from './common';

export interface Field<T> {
  name: Path<T>;
  label: string;
  type?: 'text' | 'email' | 'number' | 'select' | 'checkbox' | 'textarea' | 'datetime' | 'date' | 'password';
  options?: { value: string; label: string }[];
  helper?: string;
}

/** Schema-validated form dialog (react-hook-form + zod); server-side validation errors are shown per field. */
export function FormDialog<S extends z.ZodType<FieldValues, FieldValues>>(props: {
  open: boolean;
  title: string;
  schema: S;
  fields: Field<z.input<S>>[];
  defaults: DefaultValues<z.input<S>>;
  submitLabel?: string;
  onClose: () => void;
  onSubmit: (values: z.output<S>) => Promise<unknown>;
}) {
  type In = z.input<S>;
  type Out = z.output<S>;
  const [error, setError] = useState<unknown>(null);
  const { control, handleSubmit, reset, formState } = useForm<In, unknown, Out>({
    resolver: zodResolver(props.schema as never) as never,
    defaultValues: props.defaults,
  });
  const close = () => {
    reset(props.defaults);
    setError(null);
    props.onClose();
  };
  return (
    <Dialog open={props.open} onClose={close} fullWidth maxWidth="sm">
      <form
        noValidate
        onSubmit={handleSubmit(async (v: Out) => {
          setError(null);
          try {
            await props.onSubmit(v);
            close();
          } catch (e) {
            setError(e);
          }
        })}
      >
        <DialogTitle>{props.title}</DialogTitle>
        <DialogContent>
          <ErrorAlert error={error} />
          <Stack sx={{ gap: 2, mt: 1 }}>
            {props.fields.map((f) => (
              <Controller
                key={f.name}
                name={f.name}
                control={control}
                render={({ field, fieldState }) =>
                  f.type === 'checkbox' ? (
                    <FormControlLabel
                      control={<Checkbox checked={!!field.value} onChange={(e) => field.onChange(e.target.checked)} />}
                      label={f.label}
                    />
                  ) : (
                    <TextField
                      {...field}
                      value={field.value ?? ''}
                      label={f.label}
                      select={f.type === 'select'}
                      multiline={f.type === 'textarea'}
                      minRows={f.type === 'textarea' ? 3 : undefined}
                      type={f.type === 'number' ? 'number' : f.type === 'datetime' ? 'datetime-local'
                        : f.type === 'date' ? 'date' : f.type === 'password' ? 'password' : f.type === 'email' ? 'email' : 'text'}
                      slotProps={{ inputLabel: f.type === 'datetime' || f.type === 'date' ? { shrink: true } : undefined }}
                      error={!!fieldState.error}
                      helperText={fieldState.error?.message ?? f.helper}
                      fullWidth
                    >
                      {f.options?.map((o) => (
                        <MenuItem key={o.value} value={o.value}>{o.label}</MenuItem>
                      ))}
                    </TextField>
                  )
                }
              />
            ))}
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={close}>Cancel</Button>
          <Button type="submit" variant="contained" disabled={formState.isSubmitting}>
            {props.submitLabel ?? 'Save'}
          </Button>
        </DialogActions>
      </form>
    </Dialog>
  );
}
