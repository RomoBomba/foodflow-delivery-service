import { useId, useState } from 'react';
import { errorText } from '../../api/client';
import { adminApi } from '../../api/endpoints';
import type { Kitchen, KitchenApproval, KitchenStatus } from '../../api/types';
import { useToast } from '../../components/toast';
import { Empty, ErrorAlert, Field, KitchenStatusBadge, Loading, ReasonModal } from '../../components/ui';
import { KITCHEN_STATUS_LABEL, formatDateTime } from '../../lib/format';
import { useAsync, useDocumentTitle } from '../../lib/hooks';
import { useAuth } from '../../state/auth';

const TABS: KitchenStatus[] = ['PENDING', 'APPROVED', 'REJECTED', 'BLOCKED'];
const TAB_LABEL: Record<KitchenStatus, string> = { PENDING: 'На проверке', APPROVED: 'Одобрены', REJECTED: 'Отклонены', BLOCKED: 'Заблокированы' };

export function AdminKitchensPage() {
  useDocumentTitle('Модерация кухонь');
  const { user } = useAuth();
  const [tab, setTab] = useState<KitchenStatus>('PENDING');
  const kitchens = useAsync(() => adminApi.kitchens(tab), [tab]);
  const [action, setAction] = useState<{ kind: 'reject' | 'block'; kitchen: Kitchen } | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const toast = useToast();

  const approve = async (kitchen: Kitchen, checklist: KitchenApproval) => {
    setBusy(kitchen.id);
    try {
      await adminApi.approve(kitchen.id, checklist);
      toast(`«${kitchen.name}» одобрена. Владелец получит кабинет кухни после повторного входа.`, 'ok');
    } catch (error) {
      toast(errorText(error), 'danger');
    } finally {
      setBusy(null);
      void kitchens.reload();
    }
  };

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Кухни</h1>
          <p className="sub">Проверьте данные кухни перед одобрением. При отказе или блокировке укажите причину.</p>
        </div>
      </div>
      <div className="tabs" role="tablist" aria-label="Статус кухни">
        {TABS.map((status) => (
          <button key={status} type="button" role="tab" aria-selected={tab === status} onClick={() => setTab(status)}>
            {TAB_LABEL[status]}
          </button>
        ))}
      </div>
      <ErrorAlert error={kitchens.error} onRetry={kitchens.reload} />
      {kitchens.loading && !kitchens.data && <Loading />}
      {kitchens.data && kitchens.data.length === 0 && <Empty title={`Нет кухонь со статусом «${KITCHEN_STATUS_LABEL[tab]}»`} />}
      <div className="grid-2" role="tabpanel">
        {kitchens.data?.map((kitchen) => (
          <article className="panel" key={kitchen.id} aria-labelledby={`k-${kitchen.id}`}>
            <div className="row between top wrap">
              <h2 id={`k-${kitchen.id}`} style={{ fontSize: 17 }}>{kitchen.name}</h2>
              <KitchenStatusBadge status={kitchen.status} />
            </div>
            <dl className="kv mt-12" style={{ gridTemplateColumns: '110px minmax(0, 1fr)' }}>
              <dt>Описание</dt><dd style={{ whiteSpace: 'pre-line' }}>{kitchen.description}</dd>
              <dt>Контакты</dt><dd>{kitchen.contacts}</dd>
              <dt>Адрес кухни</dt><dd>{kitchen.pickupAddress ?? 'Адрес не указан'}</dd>
              <dt>Район</dt><dd>{kitchen.deliveryArea}</dd>
              <dt>Подана</dt><dd>{formatDateTime(kitchen.createdAt)}</dd>
              {kitchen.verifiedAt && (
                <><dt>Проверена</dt><dd>{formatDateTime(kitchen.verifiedAt)}{kitchen.verifiedBy === user?.id ? ' · вами' : ''}</dd></>
              )}
              {kitchen.verifiedBy && kitchen.verifiedBy !== user?.id && (
                <><dt>Проверил</dt><dd className="admin-verifier">{kitchen.verifiedBy}</dd></>
              )}
              {kitchen.moderationReason && (<><dt>Причина</dt><dd>{kitchen.moderationReason}</dd></>)}
              {kitchen.status === 'APPROVED' && (<><dt>Приём</dt><dd>{kitchen.acceptingOrders ? 'открыт' : 'закрыт'}</dd></>)}
            </dl>
            <div className="row wrap mt-16">
              {kitchen.status === 'PENDING' && (
                <ApprovalChecklist kitchen={kitchen} busy={busy === kitchen.id}
                  onApprove={(checklist) => void approve(kitchen, checklist)}
                  onReject={() => setAction({ kind: 'reject', kitchen })} />
              )}
              {kitchen.status === 'APPROVED' && (
                <>
                  <button type="button" className="btn danger sm" onClick={() => setAction({ kind: 'block', kitchen })}>Заблокировать…</button>
                  <span className="tiny muted">Созданные заказы кухня сможет завершить</span>
                </>
              )}
            </div>
          </article>
        ))}
      </div>

      {action && (
        <ReasonModal
          title={action.kind === 'reject' ? `Отклонить заявку «${action.kitchen.name}»?` : `Заблокировать «${action.kitchen.name}»?`}
          description={
            action.kind === 'reject'
              ? 'Заявитель увидит причину отказа.'
              : 'Блокировка запрещает новые заказы; созданные заказы кухня сможет завершить, история сохраняется.'
          }
          confirmLabel={action.kind === 'reject' ? 'Отклонить заявку' : 'Заблокировать'}
          onClose={() => setAction(null)}
          onConfirm={async (reason) => {
            if (action.kind === 'reject') await adminApi.reject(action.kitchen.id, reason);
            else await adminApi.block(action.kitchen.id, reason);
            toast(action.kind === 'reject' ? 'Заявка отклонена' : 'Кухня заблокирована', 'ok');
            setAction(null);
            void kitchens.reload();
          }}
        />
      )}
    </>
  );
}

const CHECKS = [
  ['kitchenDetailsVerified', 'Сведения и адрес кухни сверены'],
  ['contactsVerified', 'Контакт для связи проверен'],
  ['deliveryAreaVerified', 'Район доставки подтверждён'],
] as const;

function ApprovalChecklist({ kitchen, busy, onApprove, onReject }: {
  kitchen: Kitchen;
  busy: boolean;
  onApprove: (checklist: KitchenApproval) => void;
  onReject: () => void;
}) {
  const addressId = useId();
  const [checks, setChecks] = useState<KitchenApproval>({
    kitchenDetailsVerified: false, contactsVerified: false, deliveryAreaVerified: false,
  });
  const [legacyAddress, setLegacyAddress] = useState('');
  const canApprove = CHECKS.every(([key]) => checks[key]) && Boolean(kitchen.pickupAddress || legacyAddress.trim());

  return (
    <form className="kitchen-verification" onSubmit={(event) => {
      event.preventDefault();
      if (canApprove && !busy) onApprove({ ...checks, legacyPickupAddress: legacyAddress.trim() || undefined });
    }}>
      <fieldset disabled={busy}>
        <legend>Проверка заявки</legend>
        {!kitchen.pickupAddress && (
          <Field id={addressId} label="Проверенный адрес кухни">
            <input id={addressId} className="input" maxLength={240} value={legacyAddress}
              onChange={(event) => setLegacyAddress(event.target.value)} />
          </Field>
        )}
        {CHECKS.map(([key, label]) => (
          <label className="check" key={key}>
            <input type="checkbox" checked={checks[key]}
              onChange={(event) => setChecks((previous) => ({ ...previous, [key]: event.target.checked }))} />
            {label}
          </label>
        ))}
      </fieldset>
      <div className="row wrap mt-12">
        <button type="submit" className="btn primary sm" disabled={busy || !canApprove}>Одобрить</button>
        <button type="button" className="btn danger sm" disabled={busy} onClick={onReject}>Отклонить…</button>
      </div>
    </form>
  );
}
