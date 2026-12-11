import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { notificationsApi } from '../api/endpoints';
import type { NotificationChannels, NotificationKind } from '../api/types';
import { useToast } from '../components/toast';
import { ErrorAlert, Loading } from '../components/ui';
import { formatDateTime, formatMoney, shortOrderNumber } from '../lib/format';
import { useAsync, useDocumentTitle } from '../lib/hooks';
import { useAuth } from '../state/auth';
import { useOrderRefresh, useOrderUpdates } from '../state/orderUpdates';

const NOTIFICATION_LABEL: Record<NotificationKind, string> = {
  NEW_ORDER: 'Новый заказ',
  ACCEPTED: 'Кухня приняла заказ',
  DELIVERING: 'Заказ передан в доставку',
  COMPLETED: 'Заказ выполнен',
  CUSTOMER_CANCELLED: 'Клиент отменил заказ',
  KITCHEN_CANCELLED: 'Кухня отклонила заказ',
};

const ALL_NOTIFICATIONS = 'all';

const CHANNELS: { key: keyof NotificationChannels; label: string }[] = [
  { key: 'email', label: 'Email' },
  { key: 'sms', label: 'SMS' },
  { key: 'push', label: 'Push' },
];

export function NotificationsPage() {
  useDocumentTitle('Уведомления');
  const { user } = useAuth();
  const { invalidate, unreadCount } = useOrderUpdates();
  const toast = useToast();
  const [page, setPage] = useState(0);
  const feed = useAsync(() => notificationsApi.feed(page), [user?.id, page]);
  const [reading, setReading] = useState<string | null>(null);
  const [failure, setFailure] = useState<unknown>(null);
  useOrderRefresh(feed.reload);

  const markRead = async (id: string) => {
    if (reading !== null) return;
    const all = id === ALL_NOTIFICATIONS;
    setReading(id);
    setFailure(null);
    try {
      if (all) {
        await notificationsApi.markAllRead();
        toast('Все уведомления отмечены прочитанными');
      } else {
        await notificationsApi.markRead(id);
      }
      invalidate();
    } catch (error) {
      setFailure(error);
    } finally {
      setReading(null);
    }
  };

  return (
    <>
      <div className="page-head"><h1>Уведомления</h1></div>
      <div className="with-aside aside-360">
        <section className="panel" aria-labelledby="notification-journal">
          <div className="row between wrap notification-journal-head">
            <h2 id="notification-journal">Журнал событий</h2>
            <button type="button" className="btn sm" disabled={unreadCount === 0 || reading !== null}
              onClick={() => void markRead(ALL_NOTIFICATIONS)}>
              {reading === ALL_NOTIFICATIONS ? 'Отмечаем…' : 'Отметить все прочитанными'}
            </button>
          </div>
          {feed.loading && !feed.data && <Loading label="Загружаем уведомления…" />}
          <ErrorAlert error={feed.error} onRetry={feed.reload} />
          <ErrorAlert error={failure} />
          {feed.data?.items.length === 0 && <p className="small muted">На этой странице пока нет уведомлений.</p>}
          {feed.data && feed.data.items.length > 0 && (
            <ul className="notification-list">
              {feed.data.items.map((entry) => {
                const channels = CHANNELS.filter(({ key }) => entry.simulatedChannels[key]);
                const href = user?.role === 'KITCHEN' ? '/kitchen#order-' + entry.orderId : '/orders/' + entry.orderId;
                const label = entry.kind === 'CUSTOMER_CANCELLED' && user?.role === 'CLIENT'
                  ? 'Заказ отменён'
                  : NOTIFICATION_LABEL[entry.kind];
                return (
                  <li className="notification-item" key={entry.id}>
                    <div className="row between wrap">
                      <div>
                        <Link className="strong" to={href}>{label}</Link>
                        <div className="small muted">Заказ № {shortOrderNumber(entry.orderId)} · {formatDateTime(entry.createdAt)}</div>
                      </div>
                      {entry.readAt === null && (
                        <button type="button" className="btn sm" disabled={reading !== null}
                          onClick={() => void markRead(entry.id)}>
                          {reading === entry.id ? 'Отмечаем…' : 'Отметить прочитанным'}
                        </button>
                      )}
                    </div>
                    {entry.refundedAmount !== null && (
                      <p className="small mt-8">Тестовый возврат · {formatMoney(entry.refundedAmount)}</p>
                    )}
                    {channels.length > 0 && (
                      <p className="small muted mt-8">Тестовая отправка · {channels.map(({ label }) => label).join(', ')}</p>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
          {(page > 0 || feed.data?.hasNext) && (
            <nav className="row wrap mt-16" aria-label="Страницы уведомлений">
              <button type="button" className="btn sm" disabled={page === 0 || feed.loading} onClick={() => setPage(page - 1)}>Назад</button>
              <span className="small muted">Страница {page + 1}</span>
              <button type="button" className="btn sm" disabled={!feed.data?.hasNext || feed.loading} onClick={() => setPage(page + 1)}>Далее</button>
            </nav>
          )}
        </section>
        <NotificationSettings key={user?.id} />
      </div>
    </>
  );
}

function NotificationSettings() {
  const settings = useAsync(notificationsApi.settings, []);
  const [draft, setDraft] = useState<NotificationChannels | null>(null);
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);
  const toast = useToast();
  const channels = draft ?? settings.data;

  const save = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!channels || saving) return;
    setSaving(true);
    setFailure(null);
    try {
      settings.setData(await notificationsApi.saveSettings(channels));
      setDraft(null);
      toast('Каналы сохранены');
    } catch (error) {
      setFailure(error);
    } finally {
      setSaving(false);
    }
  };

  return (
    <section className="panel" aria-labelledby="notification-settings">
      <h2 id="notification-settings">Каналы уведомлений</h2>
      <p className="small muted">Уведомления в FoodFlow включены всегда. Выбранные тестовые каналы появятся в журнале у новых событий.</p>
      {settings.loading && <Loading label="Загружаем настройки…" />}
      <ErrorAlert error={settings.error} onRetry={settings.reload} />
      {channels && (
        <form className="mt-12" onSubmit={(event) => void save(event)}>
          {CHANNELS.map(({ key, label }) => (
            <label className="check" key={key}>
              <input type="checkbox" checked={channels[key]} disabled={saving}
                onChange={(event) => setDraft({ ...channels, [key]: event.target.checked })} />
              {label}
            </label>
          ))}
          <ErrorAlert error={failure} />
          <button type="submit" className="btn primary sm mt-12" disabled={!draft || saving}>
            {saving ? 'Сохраняем…' : 'Сохранить каналы'}
          </button>
        </form>
      )}
    </section>
  );
}
