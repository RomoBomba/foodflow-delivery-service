import { describe, expect, it } from 'vitest';
import { deliveryProgress, positionAlongRoute } from './deliveryProgress';

const start = '2026-12-11T20:00:00Z';
const timestamp = Date.parse(start);
const route = [{ x: 0, y: 0 }, { x: 80, y: 0 }, { x: 80, y: 20 }];

describe('delivery progress', () => {
  it('uses the saved start time even when the page is opened later', () => {
    expect(deliveryProgress(start, 50, timestamp + 25_100)).toEqual({ progress: 0.502, secondsLeft: 25 });
  });

  it('clamps the progress before dispatch and after arrival', () => {
    expect(deliveryProgress(start, 50, timestamp - 1)).toEqual({ progress: 0, secondsLeft: 50 });
    expect(deliveryProgress(start, 50, timestamp + 90_000)).toEqual({ progress: 1, secondsLeft: 0 });
  });

  it('moves along the route in proportion to segment length', () => {
    expect(positionAlongRoute(route, 0)).toEqual({ x: 0, y: 0 });
    expect(positionAlongRoute(route, 0.5)).toEqual({ x: 50, y: 0 });
    expect(positionAlongRoute(route, 0.9)).toEqual({ x: 80, y: 10 });
    expect(positionAlongRoute(route, 1)).toEqual({ x: 80, y: 20 });
  });
});
