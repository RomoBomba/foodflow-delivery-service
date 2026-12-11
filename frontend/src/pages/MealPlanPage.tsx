import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { mealPlanApi } from '../api/endpoints';
import type { CartBatchItem, Meal, MealPlan, UUID } from '../api/types';
import { Alert, describe, DishPhoto, ErrorAlert, Field, Loading, Modal } from '../components/ui';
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
  plan.slots.forEach(({ day, item }) => {
    if (!item) return;
    const { dish } = item;
    let group = groups.get(dish.kitchenId);
    if (!group) {
      group = { id: dish.kitchenId, name: dish.kitchenName, days: [], items: [] };
      groups.set(dish.kitchenId, group);
    }
    if (!group.days.includes(day)) group.days.push(day);
    const existing = group.items.find((item) => item.dishId === dish.id);
    if (existing) existing.quantity += 1;
    else group.items.push({ dishId: dish.id, quantity: 1, expectedUnitPrice: dish.price });
  });
  return [...groups.values()];
}

const MEAL_LABELS: Record<Meal, string> = { BREAKFAST: 'Завтрак', LUNCH: 'Обед', DINNER: 'Ужин' };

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
  const { budget } = draft;
  const plan = draft.plan?.slots ? draft.plan : null;
  const { addBatch } = useCart();
  const [building, setBuilding] = useState(false);
  const [slotIndex, setSlotIndex] = useState<number | null>(null);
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
          <p className="sub">Завтрак, обед и ужин на каждый день. Подберём максимум блюд в рамках бюджета.</p>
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
            placeholder="Например, 3000"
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
            <span>Приёмов пищи <b>{plan.slots.filter(({ item }) => item !== null).length} из {plan.slots.length}</b></span>
          </div>
          <div className="meal-plan-days">
            {[1, 2, 3].map((day) => (
              <article className="panel meal-plan-day" key={day}>
                <h2>День {day}</h2>
                {plan.slots.map(({ day: slotDay, meal, item }, index) => {
                  if (slotDay !== day) return null;
                  const label = MEAL_LABELS[meal];
                  return (
                    <section className="meal-plan-slot" key={meal} aria-label={`День ${day} · ${label}`}>
                      <h3>{label}</h3>
                      {item ? (
                        <div className="meal-plan-slot-dish">
                          <DishPhoto url={item.dish.photoUrl} name={item.dish.name} className="meal-plan-photo" />
                          <div>
                            <Link to={`/dishes/${item.dish.id}`}>{item.dish.name}</Link>
                            <div className="small muted">{item.dish.kitchenName} · {item.dish.kcalPerPortion} ккал</div>
                            <strong>{formatMoney(item.dish.price)}</strong>
                          </div>
                        </div>
                      ) : <p className="small muted">Нет подходящего блюда</p>}
                      <button
                        className="btn sm"
                        type="button"
                        disabled={busy}
                        aria-label={`${item ? 'Заменить' : 'Подобрать'} блюдо · День ${day} · ${label}`}
                        onClick={() => setSlotIndex(index)}
                      >
                        {item ? 'Заменить' : 'Подобрать'}
                      </button>
                    </section>
                  );
                })}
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
                    {group.days.length === 1 ? 'День' : 'Дни'} {group.days.join(', ')} ·{' '}
                    {countLabel(group.items.reduce((sum, item) => sum + item.quantity, 0), ['порция', 'порции', 'порций'])}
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

      {plan && slotIndex !== null && (
        <ReplacementDialog
          plan={plan}
          slotIndex={slotIndex}
          onClose={() => setSlotIndex(null)}
          onSelect={(next) => {
            updateDraft({ budget, plan: next });
            setAddedGroup(null);
            setCartError(null);
            setSlotIndex(null);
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

function ReplacementDialog({ plan, slotIndex, onClose, onSelect }: {
  plan: MealPlan;
  slotIndex: number;
  onClose: () => void;
  onSelect: (plan: MealPlan) => void;
}) {
  const slot = plan.slots[slotIndex]!;
  const { data, error, loading, reload } = useAsync(() => mealPlanApi.alternatives(plan, slotIndex + 1), [plan, slotIndex]);
  return (
    <Modal
      title={`День ${slot.day} · ${MEAL_LABELS[slot.meal]}`}
      onClose={onClose}
      actions={<button type="button" className="btn" onClick={onClose}>Закрыть</button>}
    >
      {loading && <Loading label="Ищем варианты…" />}
      <ErrorAlert error={error} onRetry={() => void reload()} />
      {!loading && data?.length === 0 && <p className="small muted">В оставшемся бюджете нет подходящего варианта.</p>}
      {!loading && data?.map((option) => {
        const dish = option.slots[slotIndex]?.item?.dish;
        if (!dish) return null;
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
