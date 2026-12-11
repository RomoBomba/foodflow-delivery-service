import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { resetCsrf } from './client';
import { cartApi, kitchenApi, mealPlanApi, ordersApi, preferencesApi } from './endpoints';
import type { MealPlan } from './types';

const bodies: unknown[] = [];
beforeEach(() => {
  resetCsrf();
  bodies.length = 0;
  vi.stubGlobal('fetch', async (url: string, init: RequestInit = {}) => {
    if (url === '/api/auth/csrf') return Response.json({ token: 'token', headerName: 'X-CSRF-TOKEN' });
    bodies.push(JSON.parse(init.body as string));
    return Response.json({ id: 'order-1', version: 8 });
  });
});
afterEach(() => vi.unstubAllGlobals());

it('передаёт бюджет и порядок блюд при подборе и замене', async () => {
  const plan = {
    budget: 1200.5,
    slots: [{ item: { dish: { id: 'dish-1' } } }, { item: null }, { item: { dish: { id: 'dish-2' } } }],
  } as MealPlan;
  await mealPlanApi.generate(plan.budget);
  await mealPlanApi.alternatives(plan, 2);
  expect(bodies).toEqual([
    { budget: 1200.5 },
    { budget: 1200.5, slot: 2, dishIds: ['dish-1', null, 'dish-2'] },
  ]);
});

it('передаёт количество порций, цену и подтверждение для одной операции корзины', async () => {
  const items = [{ dishId: 'dish-1', quantity: 2, expectedUnitPrice: 300.5 }];
  await cartApi.addBatch(items);
  await cartApi.addBatch(items, true);
  expect(bodies).toEqual([
    { items, confirmReplaceKitchen: false },
    { items, confirmReplaceKitchen: true },
  ]);
});

it('передаёт прочитанную версию при отмене клиентом', async () => {
  await ordersApi.cancel('order-1', 7);
  expect(bodies).toEqual([{ expectedVersion: 7 }]);
});

it('передаёт DELIVERING и версию при смене статуса кухней', async () => {
  await kitchenApi.changeStatus('order-1', 'DELIVERING', 7, null);
  expect(bodies).toEqual([{ status: 'DELIVERING', expectedVersion: 7, reason: null }]);
});

it('запрашивает историю рекомендаций в текущей сессии без передачи ID клиента', async () => {
  const suggested = [{ dish: { id: 'dish-1' }, score: null, reason: 'ORDERED_BEFORE' }];
  const fetch = vi.fn().mockResolvedValue(Response.json(suggested));
  vi.stubGlobal('fetch', fetch);

  await expect(preferencesApi.orderHistory()).resolves.toEqual(suggested);
  expect(fetch).toHaveBeenCalledOnce();
  expect(fetch).toHaveBeenCalledWith('/api/recommendations/order-history',
    expect.objectContaining({ method: 'GET', credentials: 'same-origin' }));
});

it('запрашивает баллы для текущих блюд, а не только первых 100 рекомендаций', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json({ content: [] }));
  vi.stubGlobal('fetch', fetch);
  await preferencesApi.recommendations(0, 20, ['dish-101', 'dish-102']);
  const url = new URL(fetch.mock.calls[0]![0] as string, 'http://localhost');
  expect(url.pathname).toBe('/api/recommendations');
  expect(url.searchParams.get('dishIds')).toBe('dish-101,dish-102');
  expect(url.searchParams.get('size')).toBe('20');
});
