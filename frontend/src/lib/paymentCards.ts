import type { PaymentCardInput } from '../api/types';

interface CardFields {
  number: string;
  expiry: string;
  code: string;
}

type CardErrors = Partial<Record<keyof CardFields, string>>;

export function formatCardNumber(value: string): string {
  return value.replace(/\D/g, '').slice(0, 16).replace(/(.{4})(?=.)/g, '$1 ');
}

export function formatCardExpiry(value: string): string {
  const digits = value.replace(/\D/g, '').slice(0, 4);
  return digits.length > 2 ? digits.slice(0, 2) + '/' + digits.slice(2) : digits;
}

export function maskedCardInput(fields: CardFields): { errors: CardErrors; details?: PaymentCardInput } {
  const number = fields.number.replace(/ /g, '');
  const errors: CardErrors = {};
  if (!/^[0-9]{16}$/.test(number)) errors.number = 'Введите 16 цифр';
  if (!/^(0[1-9]|1[0-2])\/[0-9]{2}$/.test(fields.expiry)) errors.expiry = 'Введите месяц и год в формате ММ/ГГ';
  if (!/^[0-9]{3}$/.test(fields.code)) errors.code = 'Введите 3 цифры';
  if (Object.keys(errors).length > 0) return { errors };
  return { errors, details: { lastFour: number.slice(-4), expiry: fields.expiry } };
}
