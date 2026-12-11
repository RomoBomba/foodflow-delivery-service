import { describe, expect, it } from 'vitest';
import { countLabel, formatMoney, formatRating, plural, shortOrderNumber } from './format';

describe('format', () => {
  it('склоняет существительные', () => {
    expect(plural(1, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзыв');
    expect(plural(3, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзыва');
    expect(plural(5, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзывов');
    expect(plural(11, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзывов');
    expect(plural(21, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзыв');
    expect(plural(112, ['отзыв', 'отзыва', 'отзывов'])).toBe('отзывов');
  });

  it('выводит среднюю оценку с одним знаком (FR-20: 5, 4, 3 → 4,0)', () => {
    expect(formatRating(4)).toBe('4,0');
    expect(formatRating(4.666)).toBe('4,7');
  });

  it('форматирует рубли без лишних копеек', () => {
    const plain = (value: number) => formatMoney(value).replace(/\s/g, ' ');
    expect(plain(320)).toBe('320 ₽');
    expect(plain(250.5)).toBe('250,5 ₽');
    expect(plain(1170)).toBe('1 170 ₽');
  });

  it('сокращает UUID заказа', () => {
    expect(shortOrderNumber('7f3c9a12-4e6b-4d1a-9c55-2b8e0f61a3d4')).toBe('…61a3d4');
  });

  it('склоняет существительные на граничных значениях (2/22, 0, 12–14, 100)', () => {
    expect(plural(2, ['блюдо', 'блюда', 'блюд'])).toBe('блюда');
    expect(plural(22, ['блюдо', 'блюда', 'блюд'])).toBe('блюда');
    expect(plural(0, ['блюдо', 'блюда', 'блюд'])).toBe('блюд');
    expect(plural(100, ['блюдо', 'блюда', 'блюд'])).toBe('блюд');
    expect(plural(12, ['блюдо', 'блюда', 'блюд'])).toBe('блюд');
    expect(plural(14, ['блюдо', 'блюда', 'блюд'])).toBe('блюд');
  });

  it('собирает «число + форма слова» через countLabel', () => {
    expect(countLabel(1, ['блюдо', 'блюда', 'блюд'])).toBe('1 блюдо');
    expect(countLabel(3, ['блюдо', 'блюда', 'блюд'])).toBe('3 блюда');
    expect(countLabel(11, ['блюдо', 'блюда', 'блюд'])).toBe('11 блюд');
  });

  it('сокращает номер заказа только когда он длиннее 6 символов', () => {
    expect(shortOrderNumber('abc123')).toBe('abc123');
    expect(shortOrderNumber('1234567')).toBe('…234567');
    expect(shortOrderNumber('ab-cd-ef-gh')).toBe('…cdefgh');
  });
});
