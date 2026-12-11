import { useEffect, useId, useState, type FormEvent } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { errorText, isApiError } from '../api/client';
import { ordersApi, paymentCardsApi } from '../api/endpoints';
import type { User } from '../api/types';
import { AddPaymentCardDialog } from '../components/PaymentCardDialogs';
import { useToast } from '../components/toast';
import { describe, ErrorAlert, Field, Loading, OrderStatusBadge } from '../components/ui';
import { formatDateTime, formatMoney, shortOrderNumber } from '../lib/format';
import { useAsync, useDocumentTitle } from '../lib/hooks';
import { validateAddress, validatePhone, type FieldErrors } from '../lib/validation';
import { useAuth } from '../state/auth';
import { useOrderRefresh } from '../state/orderUpdates';

function ProfileForm({ user }: { user: User }) {
  const id = useId();
  const { updateProfile } = useAuth();
  const toast = useToast();
  const [firstName, setFirstName] = useState(user.firstName ?? '');
  const [lastName, setLastName] = useState(user.lastName ?? '');
  const [saving, setSaving] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  const save = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (saving) return;

    setSaving(true);
    setFailure(null);
    try {
      const updated = await updateProfile(firstName, lastName);
      setFirstName(updated.firstName ?? '');
      setLastName(updated.lastName ?? '');
      toast('Профиль сохранён');
    } catch (error) {
      setFailure(error);
    } finally {
      setSaving(false);
    }
  };

  return (
    <section className="panel" aria-labelledby="account-details">
      <h2 id="account-details">Профиль</h2>
      <dl className="kv">
        <dt>Email</dt><dd className="account-email">{user.email}</dd>
      </dl>
      <form className="mt-12" aria-describedby={id + '-hint'} onSubmit={(event) => void save(event)}>
        <p className="small muted" id={id + '-hint'}>Имя и фамилия необязательны.</p>
        <div className="two mt-8">
          <Field id={id + '-first-name'} label="Имя">
            <input id={id + '-first-name'} className="input" autoComplete="given-name" maxLength={80}
              value={firstName} disabled={saving} onChange={(event) => setFirstName(event.target.value)} />
          </Field>
          <Field id={id + '-last-name'} label="Фамилия">
            <input id={id + '-last-name'} className="input" autoComplete="family-name" maxLength={80}
              value={lastName} disabled={saving} onChange={(event) => setLastName(event.target.value)} />
          </Field>
        </div>
        <ErrorAlert error={failure} />
        <button type="submit" className="btn primary sm" disabled={saving}>
          {saving ? 'Сохраняем…' : 'Сохранить профиль'}
        </button>
      </form>
    </section>
  );
}

function DeliveryProfileForm({ user }: { user: User }) {
  const { updateDelivery } = useAuth();
  const toast = useToast();
  const { hash } = useLocation();
  const [deliveryAddress, setDeliveryAddress] = useState(user.deliveryAddress ?? '');
  const [phone, setPhone] = useState(user.phone ?? '');
  const [errors, setErrors] = useState<FieldErrors>({});
  const [failure, setFailure] = useState<unknown>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (hash === '#delivery-contacts') document.getElementById('delivery-contacts')?.scrollIntoView();
  }, [hash]);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (saving) return;
    const nextErrors: FieldErrors = {};
    const addressError = deliveryAddress.trim() ? validateAddress(deliveryAddress) : null;
    const phoneError = phone.trim() ? validatePhone(phone) : null;
    if (addressError) nextErrors.deliveryAddress = addressError;
    if (phoneError) nextErrors.phone = phoneError;
    setErrors(nextErrors);
    setFailure(null);
    if (addressError || phoneError) return;

    setSaving(true);
    try {
      const updated = await updateDelivery(deliveryAddress, phone);
      setDeliveryAddress(updated.deliveryAddress ?? '');
      setPhone(updated.phone ?? '');
      toast('Данные доставки сохранены');
    } catch (error) {
      if (isApiError(error) && Object.keys(error.fields).length > 0) setErrors(error.fields);
      else setFailure(error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="panel" aria-labelledby="delivery-contacts">
      <h2 id="delivery-contacts">Адрес и телефон доставки</h2>
      <p className="small muted">Сохранённые данные подставятся в корзине. Оба поля можно оставить пустыми.</p>
      <form className="mt-12" noValidate onSubmit={(event) => void save(event)}>
        <Field id="profile-delivery-address" label="Адрес доставки" error={errors.deliveryAddress}>
          <textarea {...describe('profile-delivery-address', errors.deliveryAddress)} className="input"
            autoComplete="street-address" rows={2} maxLength={500}
            value={deliveryAddress} disabled={saving} onChange={(event) => setDeliveryAddress(event.target.value)} />
        </Field>
        <Field id="profile-delivery-phone" label="Телефон" error={errors.phone}>
          <input {...describe('profile-delivery-phone', errors.phone)} className="input"
            type="tel" autoComplete="tel" maxLength={25}
            value={phone} disabled={saving} onChange={(event) => setPhone(event.target.value)} />
        </Field>
        <ErrorAlert error={failure} />
        <button type="submit" className="btn primary sm" disabled={saving}>
          {saving ? 'Сохраняем…' : 'Сохранить данные доставки'}
        </button>
      </form>
    </section>
  );
}

export function AccountPage() {
  useDocumentTitle('Личный кабинет');
  const { user, logout } = useAuth();
  const toast = useToast();
  const cards = useAsync(paymentCardsApi.list, [user?.id]);
  const orders = useAsync(ordersApi.list, [user?.id]);
  useOrderRefresh(orders.reload);
  const [addingCard, setAddingCard] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);

  const onLogout = async () => {
    setLoggingOut(true);
    try {
      await logout();
    } catch (error) {
      toast(errorText(error), 'danger');
    } finally {
      setLoggingOut(false);
    }
  };

  return (
    <>
      <div className="page-head">
        <h1>Личный кабинет</h1>
      </div>
      <div className="grid-2 account-layout">
        <div className="stack">
          {user && <ProfileForm key={user.id} user={user} />}
          {user && <DeliveryProfileForm key={user.id} user={user} />}
          <section className="panel" aria-labelledby="account-preferences">
            <h2 id="account-preferences">Предпочтения</h2>
            <p className="small muted">Любимые категории, состав блюд и калорийность для персонального подбора.</p>
            <Link to="/preferences" className="btn sm mt-12">Настроить предпочтения</Link>
          </section>
          <section className="panel" aria-labelledby="account-cards">
            <div className="row between wrap">
              <h2 id="account-cards">Мои карты</h2>
              <button type="button" className="btn sm" onClick={() => setAddingCard(true)} disabled={cards.loading}>
                Добавить карту
              </button>
            </div>
            <p className="small muted">Сохранённые реквизиты можно выбрать при учебной оплате заказа.</p>
            {cards.loading && !cards.data && <Loading label="Загружаем карты…" />}
            <ErrorAlert error={cards.error} onRetry={cards.reload} />
            {cards.data?.length === 0 && <p className="small muted mt-12">Сохранённых карт пока нет.</p>}
            {cards.data && cards.data.length > 0 && (
              <ul className="account-list">
                {cards.data.map((card) => (
                  <li className="row between" key={card.id}>
                    <b>•••• {card.lastFour}</b><span className="small muted">{card.expiry}</span>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>
        <section className="panel" aria-labelledby="account-orders">
          <div className="row between wrap">
            <h2 id="account-orders">Недавние заказы</h2>
            <Link to="/orders" className="btn ghost sm">Все заказы</Link>
          </div>
          {orders.loading && !orders.data && <Loading label="Загружаем заказы…" />}
          <ErrorAlert error={orders.error} onRetry={orders.reload} />
          {orders.data?.length === 0 && <p className="small muted">У вас пока нет заказов.</p>}
          {orders.data && orders.data.length > 0 && (
            <ul className="account-list">
              {orders.data.slice(0, 3).map((order) => (
                <li key={order.id}>
                  <Link className="account-order" to={'/orders/' + order.id}>
                    <span>
                      <b>Заказ № {shortOrderNumber(order.orderNumber)}</b>
                      <span className="small muted">{formatDateTime(order.createdAt)} · {formatMoney(order.totalPrice)}</span>
                    </span>
                    <OrderStatusBadge status={order.status} />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
      <div className="mt-16">
        <button type="button" className="btn" onClick={onLogout} disabled={loggingOut}>
          {loggingOut ? 'Выходим…' : 'Выйти'}
        </button>
      </div>
      {addingCard && (
        <AddPaymentCardDialog onClose={() => setAddingCard(false)} onSaved={(card) => {
          cards.setData((list) => [card, ...(list ?? []).filter((item) => item.id !== card.id)]);
          setAddingCard(false);
        }} />
      )}
    </>
  );
}
