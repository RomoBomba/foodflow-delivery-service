import { useEffect, useRef, useState } from 'react';
import type { DemoDelivery, DeliveryPoint } from '../api/types';
import { deliveryProgress, positionAlongRoute } from '../lib/deliveryProgress';

const WIDTH = 640;
const HEIGHT = 370;

function drawLine(context: CanvasRenderingContext2D, points: readonly DeliveryPoint[], color: string, width: number) {
  context.beginPath();
  points.forEach(({ x, y }, index) => index === 0 ? context.moveTo(x, y) : context.lineTo(x, y));
  context.strokeStyle = color;
  context.lineWidth = width;
  context.stroke();
}

function drawDot(context: CanvasRenderingContext2D, point: DeliveryPoint, radius: number, color: string) {
  context.beginPath();
  context.arc(point.x, point.y, radius, 0, Math.PI * 2);
  context.fillStyle = color;
  context.fill();
}

function drawDistrict(context: CanvasRenderingContext2D, route: readonly DeliveryPoint[], courier: DeliveryPoint) {
  context.fillStyle = '#edf1e9';
  context.fillRect(0, 0, WIDTH, HEIGHT);
  context.fillStyle = '#dae9d7';
  context.fillRect(193, 237, 119, 56);
  context.fillRect(359, 141, 156, 56);

  context.fillStyle = '#dce4da';
  for (const y of [26, 91, 156, 252, 335]) {
    for (const x of [30, 82, 198, 250, 374, 429, 574]) {
      if ((y === 156 && (x === 374 || x === 429)) || (y === 252 && (x === 198 || x === 250))) continue;
      context.fillRect(x, y, 34, 17);
    }
  }

  context.lineCap = 'round';
  context.lineJoin = 'round';
  for (const x of [170, 336, 540]) drawLine(context, [{ x, y: 0 }, { x, y: HEIGHT }], '#fffdf8', 23);
  for (const y of [72, 122, 218, 312]) drawLine(context, [{ x: 0, y }, { x: WIDTH, y }], '#fffdf8', 23);

  drawLine(context, route, '#ffffff', 12);
  drawLine(context, route, '#16704c', 7);
  const start = route[0]!;
  const end = route[route.length - 1]!;
  drawDot(context, start, 8, '#172e23');
  drawDot(context, end, 8, '#172e23');

  context.font = '600 26px sans-serif';
  context.fillStyle = '#1d3528';
  context.fillText('Кухня', start.x - 34, start.y - 19);
  context.fillText('Получатель', end.x - 70, end.y - 20);

  drawDot(context, courier, 14, '#ffffff');
  drawDot(context, courier, 10, '#165b9d');
}

export function DeliveryMap({ delivery, completed }: { delivery: DemoDelivery; completed: boolean }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const [now, setNow] = useState(Date.now);
  const { startedAt, durationSeconds, route } = delivery;
  const { progress, secondsLeft } = deliveryProgress(startedAt, durationSeconds, now);

  useEffect(() => {
    if (completed) return;
    const end = Date.parse(startedAt) + durationSeconds * 1000;
    setNow(Date.now());
    if (Date.now() >= end) return;
    const timer = window.setInterval(() => {
      const current = Date.now();
      setNow(current);
      if (current >= end) window.clearInterval(timer);
    }, 250);
    return () => window.clearInterval(timer);
  }, [startedAt, durationSeconds, completed]);

  useEffect(() => {
    const context = canvas.current?.getContext('2d');
    if (context && route.length >= 2) {
      drawDistrict(context, route, positionAlongRoute(route, completed ? 1 : progress));
    }
  }, [route, completed, progress]);

  return (
    <div className="delivery-tracking">
      <div className="row between wrap">
        <h3>Учебная доставка</h3>
        <span className="small muted">Курьер {delivery.courierName}</span>
      </div>
      {route.length >= 2 && (
        <canvas ref={canvas} width={WIDTH} height={HEIGHT} className="delivery-map" role="img"
          aria-label="Учебная карта от кухни к получателю. Синий маркер показывает положение курьера." />
      )}
      <div className="row between wrap small mt-8">
        <strong role="status">{completed ? 'Заказ вручён' : secondsLeft === 0 ? 'Курьер прибыл' : 'Курьер в пути'}</strong>
        {!completed && secondsLeft > 0 && <span className="muted">До прибытия ≈ {secondsLeft} с</span>}
      </div>
    </div>
  );
}
