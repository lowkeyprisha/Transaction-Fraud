import { useCallback, useEffect, useRef, useState } from 'react';

export interface PollingState<T> {
  data: T | undefined;
  error: unknown;
  loading: boolean;
  /** True while a request is in flight after the first successful load (charts keep their frame). */
  refreshing: boolean;
  refresh: () => void;
  lastUpdated: number | null;
}

/**
 * Fetches immediately, then every `intervalMs` (0 disables the interval). Requests never overlap; a request
 * started for stale `deps` is aborted. Polling pauses while the tab is hidden. After the first successful
 * load, later fetches (including ones caused by new `deps`) keep the previous data and set `refreshing`, so
 * views hold their frame instead of flashing a skeleton.
 */
export function usePolling<T>(
  fetcher: (signal: AbortSignal) => Promise<T>,
  intervalMs: number,
  deps: ReadonlyArray<unknown> = [],
): PollingState<T> {
  const [data, setData] = useState<T | undefined>(undefined);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [lastUpdated, setLastUpdated] = useState<number | null>(null);
  const [tick, setTick] = useState(0);
  const fetcherRef = useRef(fetcher);
  fetcherRef.current = fetcher;
  const hasData = useRef(false);

  const refresh = useCallback(() => setTick((t) => t + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    let timer: number | undefined;
    let cancelled = false;

    const run = async () => {
      if (cancelled) return;
      if (document.hidden && hasData.current) {
        schedule();
        return;
      }
      if (hasData.current) setRefreshing(true);
      try {
        const result = await fetcherRef.current(controller.signal);
        if (cancelled) return;
        hasData.current = true;
        setData(result);
        setError(null);
        setLastUpdated(Date.now());
      } catch (e) {
        if (cancelled || (e instanceof DOMException && e.name === 'AbortError')) return;
        setError(e);
      } finally {
        if (!cancelled) {
          setLoading(false);
          setRefreshing(false);
          schedule();
        }
      }
    };

    const schedule = () => {
      if (intervalMs > 0 && !cancelled) timer = window.setTimeout(run, intervalMs);
    };

    void run();
    return () => {
      cancelled = true;
      controller.abort();
      if (timer) window.clearTimeout(timer);
    };
  }, [intervalMs, tick, ...deps]); // eslint-disable-line react-hooks/exhaustive-deps

  return { data, error, loading, refreshing, refresh, lastUpdated };
}
