import { describe, expect, it } from 'vitest';
import { formatCardExpiry, formatCardNumber, maskedCardInput } from './paymentCards';

describe('форма учебной карты', () => {
  it('форматирует номер и срок действия', () => {
    expect(formatCardNumber('1111222233330000')).toBe('1111 2222 3333 0000');
    expect(formatCardExpiry('0830')).toBe('08/30');
  });

  it('принимает произвольные 16 цифр и передаёт только маску и срок действия', () => {
    expect(maskedCardInput({ number: '0000 0000 0000 0123', expiry: '01/00', code: '000' })).toEqual({
      errors: {}, details: { lastFour: '0123', expiry: '01/00' },
    });
  });

  it('отклоняет короткий номер, неверный месяц и короткий код', () => {
    expect(maskedCardInput({ number: '1234', expiry: '13/30', code: '12' })).toEqual({
      errors: {
        number: 'Введите 16 цифр',
        expiry: 'Введите месяц и год в формате ММ/ГГ',
        code: 'Введите 3 цифры',
      },
    });
  });
});
