/**
 * Development-only diagnostics. There is no application endpoint for client logs.
 * Do not collect URLs, navigation state or error payloads in production.
 */
type LogLevel = 'debug' | 'info' | 'warn' | 'error'
type Log = (message: string, data?: unknown) => void
type Logger = Record<LogLevel, Log>

const noop: Log = () => {}
const silent: Logger = { debug: noop, info: noop, warn: noop, error: noop }

export function useLogger(module: string): Logger {
  if (!import.meta.env.DEV) return silent
  const write =
    (level: LogLevel): Log =>
    (message, data) => {
      const label = `[${module}] ${message}`
      if (data === undefined) console[level](label)
      else console[level](label, data)
    }
  return { debug: write('debug'), info: write('info'), warn: write('warn'), error: write('error') }
}
