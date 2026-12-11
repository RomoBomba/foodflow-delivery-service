import { useId, useState, type FormEvent } from 'react';
import { paymentCardsApi } from '../api/endpoints';
import type { PaymentCard } from '../api/types';
import { formatMoney } from '../lib/format';
import { useAsync } from '../lib/hooks';
import { formatCardExpiry, formatCardNumber, maskedCardInput } from '../lib/paymentCards';
import { describe, ErrorAlert, Field, Loading, Modal } from './ui';

type CardFields = Parameters<typeof maskedCardInput>[0];
const EMPTY_CARD: CardFields = { number: '', expiry: '', code: '' };

export function AddPaymentCardDialog({ onClose, onSaved, amount }: {
  onClose: () => void;
  onSaved: (card: PaymentCard) => void;
  amount?: number;
}) {
  const id = useId();
  const [fields, setFields] = useState(EMPTY_CARD);
  const [errors, setErrors] = useState<ReturnType<typeof maskedCardInput>['errors']>({});
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<unknown>(null);

  const update = (field: keyof CardFields, value: string) => {
    setFields((previous) => ({ ...previous, [field]: value }));
    setErrors((previous) => ({ ...previous, [field]: undefined }));
  };

  const save = async (event: FormEvent) => {
    event.preventDefault();
    if (busy) return;

    const result = maskedCardInput(fields);
    setErrors(result.errors);
    if (!result.details) return;

    setFields(EMPTY_CARD);
    setBusy(true);
    setFailure(null);
    try {
      onSaved(await paymentCardsApi.save(result.details));
    } catch (error) {
      setFailure(error);
    } finally {
      setBusy(false);
    }
  };

  const numberId = id + '-number';
  const expiryId = id + '-expiry';
  const codeId = id + '-code';
  return (
    <Modal title="Добавить карту" onClose={() => { if (!busy) onClose(); }}>
      <p className="small muted">Учебный режим. Введите вымышленные реквизиты. Сохраняются только последние четыре цифры и срок действия.</p>
      {amount !== undefined && <p className="small mt-8">Карта сохранится в личном кабинете для следующих заказов.</p>}
      <form className="mt-12" noValidate autoComplete="off" onSubmit={(event) => void save(event)}>
        <Field id={numberId} label="Номер карты" error={errors.number}>
          <input className="input" type="text" inputMode="numeric" autoComplete="off" placeholder="0000 0000 0000 0000"
            {...describe(numberId, errors.number)} value={fields.number} disabled={busy}
            onChange={(event) => update('number', formatCardNumber(event.target.value))} />
        </Field>
        <div className="two">
          <Field id={expiryId} label="Срок действия" error={errors.expiry}>
            <input className="input" type="text" inputMode="numeric" autoComplete="off" placeholder="ММ/ГГ"
              {...describe(expiryId, errors.expiry)} value={fields.expiry} disabled={busy}
              onChange={(event) => update('expiry', formatCardExpiry(event.target.value))} />
          </Field>
          <Field id={codeId} label="Код из 3 цифр" error={errors.code}>
            <input className="input" type="password" inputMode="numeric" autoComplete="off" maxLength={3}
              {...describe(codeId, errors.code)} value={fields.code} disabled={busy}
              onChange={(event) => update('code', event.target.value.replace(/\D/g, '').slice(0, 3))} />
          </Field>
        </div>
        <ErrorAlert error={failure} />
        <div className="actions">
          <button type="button" className="btn" onClick={onClose} disabled={busy}>Отмена</button>
          <button type="submit" className="btn primary" disabled={busy}>
            {busy ? 'Сохраняем…' : amount === undefined ? 'Сохранить карту' : 'Оплатить ' + formatMoney(amount)}
          </button>
        </div>
      </form>
    </Modal>
  );
}

export function CheckoutPaymentDialog({ amount, onClose, onPay }: {
  amount: number;
  onClose: () => void;
  onPay: (card: PaymentCard) => void;
}) {
  const cards = useAsync(paymentCardsApi.list, []);
  const [selectedId, setSelectedId] = useState<string>();
  const [adding, setAdding] = useState(false);
  const list = cards.data ?? [];
  const selected = list.find((card) => card.id === selectedId) ?? list[0];

  if (cards.data && (adding || !selected)) {
    return <AddPaymentCardDialog amount={amount} onSaved={onPay} onClose={selected ? () => setAdding(false) : onClose} />;
  }

  return (
    <Modal title="Оплата заказа" onClose={onClose} actions={
      <>
        <button type="button" className="btn" onClick={onClose}>Отмена</button>
        <button type="button" className="btn primary" disabled={!selected} onClick={() => { if (selected) onPay(selected); }}>
          Оплатить {formatMoney(amount)}
        </button>
      </>
    }>
      <p className="small muted">Учебный режим. Оплата проводится без списания денег.</p>
      {cards.loading && !cards.data && <Loading label="Загружаем карты…" />}
      <ErrorAlert error={cards.error} onRetry={cards.reload} />
      {selected && (
        <>
          <fieldset className="payment-method mt-12">
            <legend>Выберите карту</legend>
            {list.map((card) => (
              <label className="pay" key={card.id}>
                <input type="radio" name="checkout-card" checked={card.id === selected.id}
                  onChange={() => setSelectedId(card.id)} />
                <b>•••• {card.lastFour}</b>
                <span className="small muted">{card.expiry}</span>
              </label>
            ))}
          </fieldset>
          <button type="button" className="btn sm mt-12" onClick={() => setAdding(true)}>Добавить карту</button>
        </>
      )}
    </Modal>
  );
}
