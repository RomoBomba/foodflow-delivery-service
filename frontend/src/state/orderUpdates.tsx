import { createContext, useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { notificationsApi } from '../api/endpoints';
import { useAsync, usePolling } from '../lib/hooks';
import { useAuth } from './auth';

const POLL_INTERVAL_MS = 15_000;

interface OrderUpdates {
  connected: boolean;
  revision: number;
  unreadCount: number;
  invalidate: () => void;
}

const OrderUpdatesContext = createContext<OrderUpdates | null>(null);

export function OrderUpdatesProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  const userId = user?.role === 'CLIENT' || user?.role === 'KITCHEN' ? user.id : null;
  const [connectedUser, setConnectedUser] = useState<string | null>(null);
  const [revision, setRevision] = useState(0);
  const invalidate = useCallback(() => setRevision((value) => value + 1), []);
  const connected = userId !== null && connectedUser === userId;
  const unread = useAsync(async () => {
    if (!userId) return 0;
    return (await notificationsApi.unread()).count;
  }, [userId]);

  useRevision(revision, unread.reload);
  usePolling(unread.reload, POLL_INTERVAL_MS, userId !== null && !connected);

  useEffect(() => {
    if (!userId) return;

    const url = new URL('/api/order-events', window.location.href);
    url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
    let socket: WebSocket | undefined;
    let retry: number | undefined;
    let watchdog: number | undefined;
    let delay = 1000;
    let disposed = false;

    const retryLater = () => {
      retry = window.setTimeout(connect, delay);
      delay = Math.min(delay * 2, POLL_INTERVAL_MS);
    };

    function connect() {
      if (disposed) return;
      let next: WebSocket;
      try {
        next = new WebSocket(url);
      } catch {
        retryLater();
        return;
      }
      socket = next;
      const watch = () => {
        window.clearTimeout(watchdog);
        watchdog = window.setTimeout(() => next.close(), 45_000);
      };
      watch();
      next.onopen = () => {
        if (disposed) return;
        delay = 1000;
        setConnectedUser(userId);
        invalidate();
        watch();
      };
      next.onmessage = ({ data }) => {
        if (disposed) return;
        watch();
        if (data === 'changed') invalidate();
      };
      next.onerror = () => next.close();
      next.onclose = () => {
        window.clearTimeout(watchdog);
        if (disposed) return;
        setConnectedUser(null);
        invalidate();
        retryLater();
      };
    }

    connect();
    return () => {
      disposed = true;
      window.clearTimeout(retry);
      window.clearTimeout(watchdog);
      socket?.close();
      setConnectedUser(null);
    };
  }, [userId, invalidate]);

  return (
    <OrderUpdatesContext.Provider value={{ connected, revision, unreadCount: userId ? unread.data ?? 0 : 0, invalidate }}>
      {children}
    </OrderUpdatesContext.Provider>
  );
}

function useRevision(revision: number, reload: () => void) {
  const previous = useRef(revision);
  useEffect(() => {
    if (revision === previous.current) return;
    previous.current = revision;
    reload();
  }, [revision, reload]);
}

export function useOrderUpdates() {
  const updates = useContext(OrderUpdatesContext);
  if (!updates) throw new Error('useOrderUpdates вне OrderUpdatesProvider');
  return updates;
}

export function useOrderRefresh(reload: () => void) {
  const { revision, connected } = useOrderUpdates();
  useRevision(revision, reload);
  usePolling(reload, POLL_INTERVAL_MS, !connected);
}
