import dayjs from 'dayjs';
import 'dayjs/locale/pt-br';
import { nextRunLabel } from './statusMeta';

describe('nextRunLabel', () => {
  const now = dayjs('2026-12-17T23:18:00');
  beforeAll(() => dayjs.locale('pt-br'));
  afterAll(() => dayjs.locale('en'));

  it('diz o dia, o horário e quanto falta', () => {
    expect(nextRunLabel('2026-12-17T23:50:00', now)).toBe('hoje às 23:50 · em 32 minutos');
    expect(nextRunLabel('2026-12-18T08:00:00', now)).toBe('amanhã às 08:00 · em 9 horas');
    expect(nextRunLabel('2026-12-19T08:00:00', now)).toBe('19/12 às 08:00 · em um dia');
    expect(nextRunLabel('2026-12-17T23:00:00', now)).toBe('hoje às 23:00 · em instantes');
  });
});
