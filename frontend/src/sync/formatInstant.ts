export interface FormatInstantOptions {
  /** Time style of the local form; the System Status page uses medium for task details. */
  timeStyle?: 'short' | 'medium'
  /** What an unparsable value shows: the original text (default) or a dash. */
  unparsable?: 'original' | 'dash'
  /** Locale and zone are only injected by tests; production uses the browser defaults. */
  locale?: string
  timeZone?: string
}

/** Formats a transport timestamp as local date and time; null or empty shows a dash. */
export function formatInstant(value: string | null | undefined, options: FormatInstantOptions = {}): string {
  if (value === null || value === undefined || value === '') return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return options.unparsable === 'dash' ? '—' : value
  return new Intl.DateTimeFormat(options.locale, {
    dateStyle: 'medium',
    timeStyle: options.timeStyle ?? 'medium',
    ...(options.timeZone ? { timeZone: options.timeZone } : {})
  }).format(date)
}
