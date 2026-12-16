import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

interface InspectorContextValue {
  transactionId: string | null;
  open: (transactionId: string) => void;
  close: () => void;
  /** Bumped whenever something (e.g. the simulator) changes data the open views may show. */
  dataVersion: number;
  notifyDataChanged: () => void;
}

const InspectorContext = createContext<InspectorContextValue | null>(null);

export function InspectorProvider({ children }: { children: ReactNode }) {
  const [transactionId, setTransactionId] = useState<string | null>(null);
  const [dataVersion, setDataVersion] = useState(0);
  const open = useCallback((id: string) => setTransactionId(id), []);
  const close = useCallback(() => setTransactionId(null), []);
  const notifyDataChanged = useCallback(() => setDataVersion((v) => v + 1), []);
  const value = useMemo(
    () => ({ transactionId, open, close, dataVersion, notifyDataChanged }),
    [transactionId, open, close, dataVersion, notifyDataChanged],
  );
  return <InspectorContext.Provider value={value}>{children}</InspectorContext.Provider>;
}

export function useInspector(): InspectorContextValue {
  const ctx = useContext(InspectorContext);
  if (!ctx) throw new Error('useInspector must be used inside <InspectorProvider>');
  return ctx;
}
