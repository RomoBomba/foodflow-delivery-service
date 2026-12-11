import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { mealPlanApi } from '../api/endpoints';
import type { CartBatchItem, MealPlan, UUID } from '../api/types';
import { Alert, describe, ErrorAlert, Field, Loading, Modal } from '../components/ui';
import { countLabel, formatMoney } from '../lib/format';
import { useAsync, useDocumentTitle, useSessionDraft } from '../lib/hooks';
import { useAuth } from '../state/auth';
import { useCart } from '../state/cart';

interface PlanDraft {
  budget: string;
  plan: MealPlan | null;
}

interface KitchenGroup {
  id: UUID;
  name: string;
  days: number[];
  items: CartBatchItem[];
}

function groupByKitchen(plan: MealPlan): KitchenGroup[] {
  const groups = new Map<UUID, KitchenGroup>();
  plan.items.forEach(({ dish }, index) => {
    let group = groups.get(dish.kitchenId);
    if (!group) {
      group = { id: dish.kitchenId, name: dish.kitchenName, days: [], items: [] };
      groups.set(dish.kitchenId, group);
    }
    group.days.push(index + 1);
    const existing = group.items.find((item) => item.dishId === dish.id);
    if (existing) existing.quantity += 1;
    else group.items.push({ dishId: dish.id, quantity: 1, expectedUnitPrice: dish.price });
  });
  return [...groups.values()];
}

export function MealPlanPage() {
  const { user } = useAuth();
  return user && <MealPlanEditor key={user.id} userId={user.id} />;
}

function MealPlanEditor({ userId }: { userId: UUID }) {
  useDocumentTitle('Рацион на три дня');
  const [draft, updateDraft] = useSessionDraft<PlanDraft>(`foodflow.meal-plan.${userId}`, {
    budget: '',
    plan: null,
  });
  const { budget, plan } = draft;
  const { addBatch } = useCart();
  const [building, setBuilding] = useState(false);
  const [day, setDay] = useState<number | null>(null);
  const [addingKitchenId, setAddingKitchenId] = useState<UUID | null>(null);
  const [pendingGroup, setPendingGroup] = useState<KitchenGroup | null>(null);
  const [addedGroup, setAddedGroup] = useState<KitchenGroup | null>(null);
  const [budgetError, setBudgetError] = useState<string | null>(null);
  const [buildError, setBuildError] = useState<unknown>(null);
  const [cartError, setCartError] = useState<unknown>(null);

  async function generate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (building || addingKitchenId) return;
    const value = budget.trim().replace(',', '.');
    const amount = Number(value);
    if (!/^\d{1,11}(\.\d{1,2})?$/.test(value) || amount <= 0) {
      setBudgetError('Введите сумму больше нуля с точностью до двух знаков после запятой.');
      return;
    }
    setBuilding(true);
    setBuildError(null);
    setCartError(null);
    setAddedGroup(null);
    try {
      updateDraft({ budget, plan: await mealPlanApi.generate(amount) });
    } catch (error) {
      setBuildError(error);
    } finally {
      setBuilding(false);
    }
  }

  async function transfer(group: KitchenGroup, confirm = false) {
    if (addingKitchenId) return;
    setPendingGroup(null);
    setAddedGroup(null);
    setCartError(null);
    setAddingKitchenId(group.id);
    try {
      const result = await addBatch(group.items, confirm);
      if (result.status === 'kitchen-mismatch') setPendingGroup(group);
      else setAddedGroup(group);
    } catch (error) {
      setCartError(error);
    } finally {
      setAddingKitchenId(null);
    }
  }

  const busy = building || addingKitchenId !== null;
  const groups = plan ? groupByKitchen(plan) : [];

  return (
    <div className="stack">
      <header className="page-head meal-plan-heading">
        <div>
          <h1>Рацион на три дня</h1>
          <p className="sub">По одной порции на день в пределах общего бюджета.</p>
        </div>
        <Link className="btn sm" to="/preferences">Мои предпочтения</Link>
      </header>

      <form className="panel meal-plan-budget" onSubmit={(event) => void generate(event)}>
        <Field id="meal-plan-budget" label="Бюджет на три дня, ₽" error={budgetError}>
          <input
            {...describe('meal-plan-budget', budgetError)}
            className="input"
            inputMode="decimal"
            maxLength={14}
            placeholder="Например, 1200"
            value={budget}
            disabled={building}
            onChange={(event) => {
              updateDraft({ ...draft, budget: event.target.value });
              setBudgetError(null);
              setBuildError(null);
            }}
          />
        </Field>
        <button type="submit" className="btn primary" disabled={busy}>
          {building ? 'Подбираем…' : 'Подобрать рацион'}
        </button>
      </form>
      <ErrorAlert error={buildError} />

      {plan && (
        <>
          <div className="meal-plan-totals" role="status">
            <span>Бюджет <b>{formatMoney(plan.budget)}</b></span>
            <span>Стоимость <b>{formatMoney(plan.total)}</b></span>
            <span>Остаток <b>{formatMoney(plan.remaining)}</b></span>
          </div>
          <div className="meal-plan-days">
            {plan.items.map(({ dish, score }, index) => (
              <article className="panel meal-plan-day" key={index}>
                <span className="small muted">День {index + 1}</span>
                <h2><Link to={`/dishes/${dish.id}`}>{dish.name}</Link></h2>
                <div className="small muted">{dish.kitchenName} · {dish.kcalPerPortion} ккал</div>
                {score !== null && <div className="small muted">По предпочтениям {score} из 100</div>}
                <div className="row wrap between meal-plan-day-actions">
                  <strong>{formatMoney(dish.price)}</strong>
                  <button
                    className="btn sm"
                    type="button"
                    disabled={busy}
                    aria-label={`Заменить блюдо на день ${index + 1}`}
                    onClick={() => setDay(index + 1)}
                  >
                    Заменить
                  </button>
                </div>
              </article>
            ))}
          </div>

          <section className="panel">
            <h2>Перенос в корзину</h2>
            {groups.length > 1 && <p className="small muted">Блюда разных кухонь оформляются отдельными заказами.</p>}
            {groups.map((group) => (
              <div className="row wrap between meal-plan-kitchen" key={group.id}>
                <div>
                  <strong>{group.name}</strong>
                  <div className="small muted">
                    {group.days.length === 1 ? 'День' : 'Дни'} {group.days.join(', ')} · {countLabel(group.days.length, ['порция', 'порции', 'порций'])}
                  </div>
                </div>
                <button
                  type="button"
                  className="btn primary"
                  disabled={busy}
                  aria-label={`Добавить блюда кухни «${group.name}» в корзину`}
                  onClick={() => void transfer(group)}
                >
                  {addingKitchenId === group.id ? 'Добавляем…' : 'В корзину'}
                </button>
              </div>
            ))}
            {addedGroup && (
              <Alert tone="ok" action={<Link className="btn sm" to="/cart">Открыть корзину</Link>}>
                Блюда кухни «{addedGroup.name}» добавлены.
              </Alert>
            )}
            <ErrorAlert error={cartError} />
          </section>
        </>
      )}

      {plan && day !== null && (
        <ReplacementDialog
          plan={plan}
          day={day}
          onClose={() => setDay(null)}
          onSelect={(next) => {
            updateDraft({ budget, plan: next });
            setAddedGroup(null);
            setCartError(null);
            setDay(null);
          }}
        />
      )}
      {pendingGroup && (
        <Modal
          title="Заменить корзину?"
          onClose={() => setPendingGroup(null)}
          actions={(
            <>
              <button type="button" className="btn" onClick={() => setPendingGroup(null)}>Оставить как есть</button>
              <button type="button" className="btn danger" onClick={() => void transfer(pendingGroup, true)}>
                Очистить и добавить
              </button>
            </>
          )}
        >
          <p>В корзине блюда другой кухни. Чтобы добавить блюда кухни «{pendingGroup.name}», подтвердите очистку корзины.</p>
        </Modal>
      )}
    </div>
  );
}

function ReplacementDialog({ plan, day, onClose, onSelect }: {
  plan: MealPlan;
  day: number;
  onClose: () => void;
  onSelect: (plan: MealPlan) => void;
}) {
  const { data, error, loading, reload } = useAsync(() => mealPlanApi.alternatives(plan, day), [plan, day]);
  return (
    <Modal
      title={`Замена блюда на день ${day}`}
      onClose={onClose}
      actions={<button type="button" className="btn" onClick={onClose}>Закрыть</button>}
    >
      {loading && <Loading label="Ищем варианты…" />}
      <ErrorAlert error={error} onRetry={() => void reload()} />
      {!loading && data?.length === 0 && <p className="small muted">В текущем бюджете нет доступной замены.</p>}
      {!loading && data?.map((option) => {
        const dish = option.items[day - 1]!.dish;
        return (
          <div className="row wrap between meal-plan-option" key={dish.id}>
            <div>
              <strong>{dish.name}</strong>
              <div className="small muted">{dish.kitchenName} · {dish.kcalPerPortion} ккал</div>
              <div className="small">{formatMoney(dish.price)} · рацион {formatMoney(option.total)}</div>
            </div>
            <button type="button" className="btn sm" aria-label={`Выбрать «${dish.name}»`} onClick={() => onSelect(option)}>
              Выбрать
            </button>
          </div>
        );
      })}
    </Modal>
  );
}
