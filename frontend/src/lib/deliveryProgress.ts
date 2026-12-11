import type { DeliveryPoint } from '../api/types';

export function deliveryProgress(startedAt: string, durationSeconds: number, now: number) {
  const elapsed = Math.max(0, (now - Date.parse(startedAt)) / 1000);
  return {
    progress: Math.min(1, elapsed / durationSeconds),
    secondsLeft: Math.max(0, Math.ceil(durationSeconds - elapsed)),
  };
}

export function positionAlongRoute(route: readonly DeliveryPoint[], progress: number): DeliveryPoint {
  const segments = route.slice(1).map((end, index) => {
    const start = route[index]!;
    return { start, end, length: Math.hypot(end.x - start.x, end.y - start.y) };
  });
  let remaining = segments.reduce((total, segment) => total + segment.length, 0) * Math.max(0, Math.min(1, progress));
  for (const { start, end, length } of segments) {
    if (length === 0) continue;
    if (remaining <= length) {
      const fraction = remaining / length;
      return { x: start.x + (end.x - start.x) * fraction, y: start.y + (end.y - start.y) * fraction };
    }
    remaining -= length;
  }
  return route[route.length - 1]!;
}
